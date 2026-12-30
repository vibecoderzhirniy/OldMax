#include <sys/time.h>
/* OldMax audio-only peer. All JNI calls for a peer are serialized by VoicePeer.
 * The ICE thread only queues bounded datagrams, it never touches Java or TLS. */
#include <jni.h>
#include <pthread.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <stdlib.h>
#include <android/log.h>
#include <juice.h>
#include "stun.h"
#include "timestamp.h"
#include <sys/socket.h>
#include <netdb.h>
#include <netinet/tcp.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <opus.h>
#include <srtp.h>
#include <mbedtls/ssl.h>
#include <mbedtls/ssl_cookie.h>
#include <mbedtls/entropy.h>
#include <mbedtls/ctr_drbg.h>
#include <mbedtls/sha256.h>
#include <mbedtls/timing.h>
#include <mbedtls/platform_util.h>
#include <psa/crypto.h>

#define FN(f) Java_ru_maxold_app_VoicePeer_##f
#define SELF Peer *p=(Peer *)(intptr_t)handle
#define LOGERR(n) __android_log_print(ANDROID_LOG_ERROR,"OldVoice","line %d, status %d",__LINE__,(int)(n))
#define TRY(x) do {int err=(x);if(err){LOGERR(err);goto fail;}}while(0)
typedef struct {int n;unsigned char data[1600];} Packet;
typedef struct {
    juice_agent_t *ice;
    pthread_mutex_t lock;
    Packet queue[32], dtls[16];
    unsigned head,tail, dtls_head,dtls_tail;
    mbedtls_ssl_context ssl;
    mbedtls_ssl_config config;
    mbedtls_ctr_drbg_context rng;
    mbedtls_entropy_context entropy;
    mbedtls_pk_context key;
    mbedtls_x509_crt cert;
    mbedtls_timing_delay_context timer;
    mbedtls_ssl_cookie_ctx cookie;
    char local[96],expected[96];
    int client,ready,pt,rx_pt,exported,ext_mid;
    char mid[17];
    int tcp_fd,tcp_state,use_tcp,tcp_error,transport_selected;
    unsigned tcp_have,tcp_need,tcp_checks,tcp_responses;
    unsigned char tcp_buffer[4096],tcp_transaction[12];
    char local_ufrag[64],local_pwd[128],remote_ufrag[256],remote_pwd[256];
    char tcp_local[64];
    uint64_t tcp_tie;
    int64_t tcp_next,tcp_success;
    addr_record_t tcp_remote;
    unsigned sent_count, received_count, rejected_count, decoded_count, wire_count, other_count, octets;
    unsigned char material[60];
    uint32_t ssrc,ts;
    uint16_t seq;
    srtp_t in,out;
    OpusEncoder *enc;
    OpusDecoder *dec;
} Peer;

static pthread_mutex_t diagnostic_lock=PTHREAD_MUTEX_INITIALIZER;
static unsigned checks, responses, invalid, errors, relay_checks;
static void ice_log(juice_log_level_t level,const char *message){
    pthread_mutex_lock(&diagnostic_lock);
    if(strstr(message,"Sending STUN Binding request"))++checks;
    if(strstr(message,"Received STUN Binding success response"))++responses;
    if(strstr(message,"integrity check failed")||strstr(message,"ufrag check failed")||strstr(message,"Missing integrity"))++invalid;
    if(strstr(message,"Binding error response")||strstr(message,"Candidate pair check failed"))++errors;
    if(strstr(message,"Sending STUN message via relay"))++relay_checks;
    pthread_mutex_unlock(&diagnostic_lock);
}
static void receive(juice_agent_t *agent,const char *buf,size_t len,void *arg){
    Peer *p=arg;
    if(agent&&p->use_tcp)return;
    if(!len || len>sizeof(p->queue[0].data))return;
    pthread_mutex_lock(&p->lock);
    if(p->ready)++p->wire_count;
    unsigned char first=(unsigned char)buf[0];
    if(first>=20&&first<=63){
        if(p->dtls_tail-p->dtls_head<16){
            Packet *q=&p->dtls[p->dtls_tail++%16];
            q->n=len;memcpy(q->data,buf,len);
        }
    }else if(p->tail-p->head<32){
        Packet *q=&p->queue[p->tail++%32];
        q->n=len;memcpy(q->data,buf,len);
    }
    pthread_mutex_unlock(&p->lock);
}
static int read_media(void *arg,unsigned char *buf,size_t size){
    Peer *p=arg;
    int n=MBEDTLS_ERR_SSL_WANT_READ;
    pthread_mutex_lock(&p->lock);
    if(p->head!=p->tail){
        Packet *q=&p->queue[p->head++%32];
        if(q->n<=size){n=q->n;memcpy(buf,q->data,n);}
    }
    pthread_mutex_unlock(&p->lock);
    return n;
}
static int read_packet(void *arg,unsigned char *buf,size_t size){
    Peer *p=arg;
    int n=MBEDTLS_ERR_SSL_WANT_READ;
    pthread_mutex_lock(&p->lock);
    if(p->dtls_head!=p->dtls_tail){
        Packet *q=&p->dtls[p->dtls_head++%16];
        if(q->n<=size){n=q->n;memcpy(buf,q->data,n);}
    }
    pthread_mutex_unlock(&p->lock);
    return n;
}
static int tcp_write(Peer *p,const unsigned char *data,size_t size){
    if(p->tcp_fd<0||size>4094)return -1;
    unsigned char frame[4096];frame[0]=size>>8;frame[1]=size;memcpy(frame+2,data,size);
    size_t off=0,total=size+2;
    while(off<total){
        ssize_t n=send(p->tcp_fd,frame+off,total-off,MSG_NOSIGNAL);
        if(n>0){off+=n;continue;}
        if(n<0&&errno==EINTR)continue;
        if(n<0&&(errno==EAGAIN||errno==EWOULDBLOCK)){
            fd_set wr;FD_ZERO(&wr);FD_SET(p->tcp_fd,&wr);
            struct timeval timeout={0,150000};
            if(select(p->tcp_fd+1,NULL,&wr,NULL,&timeout)>0)continue;
        }
        p->tcp_error=errno?errno:EIO;return -1;
    }
    return 0;
}
static int transport_write(Peer *p,const unsigned char *data,size_t size){
    if(p->use_tcp)return tcp_write(p,data,size);
    return juice_send(p->ice,(const char*)data,size);
}
static int tcp_binding(Peer *p,int nominate){
    stun_message_t msg={0};
    msg.msg_class=STUN_CLASS_REQUEST;msg.msg_method=STUN_METHOD_BINDING;
    if(mbedtls_ctr_drbg_random(&p->rng,p->tcp_transaction,12))return -1;
    memcpy(msg.transaction_id,p->tcp_transaction,12);
    snprintf(msg.credentials.username,sizeof(msg.credentials.username),"%s:%s",p->remote_ufrag,p->local_ufrag);
    msg.has_ice_controlling=true;msg.ice_controlling=p->tcp_tie;
    msg.priority=1862270975;msg.use_candidate=nominate;
    unsigned char out[1024];int size=stun_write(out,sizeof(out),&msg,p->remote_pwd);
    if(size<=0||tcp_write(p,out,size))return -1;
    ++p->tcp_checks;p->tcp_next=current_timestamp()+1500;return 0;
}
static int tcp_stun(Peer *p,unsigned char *data,size_t size){
    stun_message_t msg;
    if(stun_read(data,size,&msg)<0||msg.msg_method!=STUN_METHOD_BINDING)return 0;
    if(msg.msg_class==STUN_CLASS_RESP_SUCCESS&&memcmp(msg.transaction_id,p->tcp_transaction,12)==0){
        if(!msg.has_integrity||!stun_check_integrity(data,size,&msg,p->remote_pwd)){p->tcp_error=EPERM;return -1;}
        ++p->tcp_responses;p->tcp_success=current_timestamp();
        if(p->tcp_state==2){p->tcp_state=3;return tcp_binding(p,1);}
        if(p->tcp_state==3)p->tcp_state=4;
        p->tcp_next=current_timestamp()+5000;return 0;
    }
    if(msg.msg_class==STUN_CLASS_RESP_ERROR&&memcmp(msg.transaction_id,p->tcp_transaction,12)==0){
        p->tcp_error=msg.error_code;return -1;
    }
    if(msg.msg_class==STUN_CLASS_REQUEST){
        char expected[384];snprintf(expected,sizeof(expected),"%s:%s",p->local_ufrag,p->remote_ufrag);
        if(strcmp(expected,msg.credentials.username)||!msg.has_integrity||!stun_check_integrity(data,size,&msg,p->local_pwd))return 0;
        stun_message_t reply={0};reply.msg_class=STUN_CLASS_RESP_SUCCESS;reply.msg_method=STUN_METHOD_BINDING;
        memcpy(reply.transaction_id,msg.transaction_id,12);reply.mapped=p->tcp_remote;
        unsigned char out[1024];int n=stun_write(out,sizeof(out),&reply,p->local_pwd);
        if(n>0)return tcp_write(p,out,n);
    }
    return 0;
}
static void tcp_close(Peer *p){
    if(p->tcp_fd>=0)close(p->tcp_fd);
    p->tcp_fd=-1;p->tcp_state=-1;
}
static int tcp_tick(Peer *p){
    if(p->tcp_fd<0)return 0;
    int64_t now=current_timestamp();
    if(p->tcp_state==1){
        fd_set wr;FD_ZERO(&wr);FD_SET(p->tcp_fd,&wr);struct timeval timeout={0,0};
        int r=select(p->tcp_fd+1,NULL,&wr,NULL,&timeout);
        if(r<=0){if(now>p->tcp_next){p->tcp_error=ETIMEDOUT;tcp_close(p);}return 0;}
        socklen_t len=sizeof(p->tcp_error);
        if(getsockopt(p->tcp_fd,SOL_SOCKET,SO_ERROR,&p->tcp_error,&len)||p->tcp_error){tcp_close(p);return 0;}
        p->tcp_state=2;if(tcp_binding(p,0)){tcp_close(p);return 0;}
    }
    for(int count=0;count<16;count++){
        unsigned need=p->tcp_need?p->tcp_need:2;
        ssize_t n=recv(p->tcp_fd,p->tcp_buffer+p->tcp_have,need-p->tcp_have,0);
        if(n<0&&(errno==EAGAIN||errno==EWOULDBLOCK))break;
        if(n<0&&errno==EINTR)continue;
        if(n<=0){p->tcp_error=n==0?ECONNRESET:errno;tcp_close(p);return 0;}
        p->tcp_have+=n;
        if(p->tcp_have!=need)continue;
        if(!p->tcp_need){
            p->tcp_need=(p->tcp_buffer[0]<<8)|p->tcp_buffer[1];p->tcp_have=0;
            if(p->tcp_need>sizeof(p->tcp_buffer)){p->tcp_error=EMSGSIZE;tcp_close(p);return 0;}
            continue;
        }
        unsigned char *data=p->tcp_buffer;unsigned size=p->tcp_need;
        p->tcp_have=p->tcp_need=0;
        if(size>=20&&data[0]<4&&data[4]==0x21&&data[5]==0x12&&data[6]==0xa4&&data[7]==0x42){
            if(tcp_stun(p,data,size)){tcp_close(p);return 0;}
        }else if(p->use_tcp)receive(NULL,(const char*)data,size,p);
    }
    if(p->tcp_state>=2&&now>=p->tcp_next){
        if(p->tcp_state<4&&p->tcp_checks>=8){p->tcp_error=ETIMEDOUT;tcp_close(p);return 0;}
        if(p->tcp_state==4&&now-p->tcp_success>30000){p->tcp_error=ETIMEDOUT;tcp_close(p);return 0;}
        if(tcp_binding(p,p->tcp_state>=3)){tcp_close(p);return 0;}
    }
    return p->tcp_state==4;
}
JNIEXPORT jstring JNICALL FN(enableTcp)(JNIEnv *e,jclass c,jlong handle,jstring host,jint port,jstring ufrag,jstring password){
    SELF;const char *h=(*e)->GetStringUTFChars(e,host,NULL);
    const char *u=(*e)->GetStringUTFChars(e,ufrag,NULL),*w=(*e)->GetStringUTFChars(e,password,NULL);
    if(!h||!u||!w)goto done;
    if(strlen(u)>=sizeof(p->remote_ufrag)||strlen(w)>=sizeof(p->remote_pwd))goto done;
    strcpy(p->remote_ufrag,u);strcpy(p->remote_pwd,w);
    char service[8];snprintf(service,sizeof(service),"%d",port);
    if(addr_resolve(h,service,SOCK_STREAM,&p->tcp_remote,1)<=0)goto done;
    p->tcp_fd=socket(p->tcp_remote.addr.ss_family,SOCK_STREAM,IPPROTO_TCP);
    if(p->tcp_fd<0)goto done;
    int one=1;setsockopt(p->tcp_fd,IPPROTO_TCP,TCP_NODELAY,&one,sizeof(one));
    int flags=fcntl(p->tcp_fd,F_GETFL,0);
    if(flags<0||fcntl(p->tcp_fd,F_SETFL,flags|O_NONBLOCK)<0){tcp_close(p);goto done;}
    if(connect(p->tcp_fd,(struct sockaddr*)&p->tcp_remote.addr,p->tcp_remote.len)<0&&errno!=EINPROGRESS){p->tcp_error=errno;tcp_close(p);goto done;}
    if(mbedtls_ctr_drbg_random(&p->rng,(unsigned char*)&p->tcp_tie,sizeof(p->tcp_tie))){tcp_close(p);goto done;}
    p->tcp_state=1;p->tcp_next=current_timestamp()+8000;
    struct sockaddr_storage local;socklen_t len=sizeof(local);
    if(!getsockname(p->tcp_fd,(struct sockaddr*)&local,&len))
        getnameinfo((struct sockaddr*)&local,len,p->tcp_local,sizeof(p->tcp_local),NULL,0,NI_NUMERICHOST);
done:
    if(h)(*e)->ReleaseStringUTFChars(e,host,h);
    if(u)(*e)->ReleaseStringUTFChars(e,ufrag,u);
    if(w)(*e)->ReleaseStringUTFChars(e,password,w);
    return p->tcp_fd>=0&&p->tcp_local[0]?(*e)->NewStringUTF(e,p->tcp_local):NULL;
}
static int write_packet(void *arg,const unsigned char *buf,size_t size){
    Peer *p=arg;
    return transport_write(p,buf,size)==0?(int)size:MBEDTLS_ERR_SSL_INTERNAL_ERROR;
}
static int fingerprint(const mbedtls_x509_crt *crt,char *out){
    unsigned char hash[32];
    if(!crt||mbedtls_sha256(crt->raw.p,crt->raw.len,hash,0))return -1;
    for(int i=0;i<32;i++)sprintf(out+i*3,"%02X%s",hash[i],i==31?"":":");
    return 0;
}
// WebRTC identifies an ephemeral certificate by the SHA-256 pin in the remote SDP.
static int pin(void *arg,mbedtls_x509_crt *crt,int depth,uint32_t *flags){
    Peer *p=arg;char got[96];
    if(depth!=0 || fingerprint(crt,got) || strcmp(p->expected,got))return MBEDTLS_ERR_X509_CERT_VERIFY_FAILED;
    *flags=0;return 0;
}
static int identity(Peer *p){
    mbedtls_x509write_cert crt;mbedtls_x509write_crt_init(&crt);
    unsigned char der[1024],serial[16];
    TRY(mbedtls_ctr_drbg_seed(&p->rng,mbedtls_entropy_func,&p->entropy,NULL,0));
    TRY(mbedtls_ctr_drbg_random(&p->rng,serial,sizeof(serial)));
    serial[0]=(serial[0]&63)|1;
    TRY(mbedtls_pk_setup(&p->key,mbedtls_pk_info_from_type(MBEDTLS_PK_ECKEY)));
    TRY(mbedtls_ecp_gen_key(MBEDTLS_ECP_DP_SECP256R1,mbedtls_pk_ec(p->key),mbedtls_ctr_drbg_random,&p->rng));
    mbedtls_x509write_crt_set_subject_key(&crt,&p->key);
    mbedtls_x509write_crt_set_issuer_key(&crt,&p->key);
    mbedtls_x509write_crt_set_md_alg(&crt,MBEDTLS_MD_SHA256);
    TRY(mbedtls_x509write_crt_set_subject_name(&crt,"CN=OldMax"));
    TRY(mbedtls_x509write_crt_set_issuer_name(&crt,"CN=OldMax"));
    TRY(mbedtls_x509write_crt_set_serial_raw(&crt,serial,sizeof(serial)));
    TRY(mbedtls_x509write_crt_set_validity(&crt,"20200101000000","20371231235959"));
    int n=mbedtls_x509write_crt_der(&crt,der,sizeof(der),mbedtls_ctr_drbg_random,&p->rng);
    if(n<=0)goto fail;
    TRY(mbedtls_x509_crt_parse_der(&p->cert,der+sizeof(der)-n,n));
    TRY(fingerprint(&p->cert,p->local));
    mbedtls_x509write_crt_free(&crt);return 0;
fail:
    mbedtls_x509write_crt_free(&crt);return -1;
}
static void dispose(Peer *p){
    if(p->tcp_fd>=0)close(p->tcp_fd);
    if(p->ice)juice_destroy(p->ice);
    if(p->in)srtp_dealloc(p->in);
    if(p->out)srtp_dealloc(p->out);
    if(p->enc)opus_encoder_destroy(p->enc);
    if(p->dec)opus_decoder_destroy(p->dec);
    mbedtls_ssl_free(&p->ssl);mbedtls_ssl_config_free(&p->config);
    mbedtls_ssl_cookie_free(&p->cookie);mbedtls_x509_crt_free(&p->cert);
    mbedtls_pk_free(&p->key);mbedtls_ctr_drbg_free(&p->rng);mbedtls_entropy_free(&p->entropy);
    pthread_mutex_destroy(&p->lock);
    mbedtls_platform_zeroize(p,sizeof(*p));free(p);
}
JNIEXPORT void JNICALL FN(close)(JNIEnv *e,jclass c,jlong handle){SELF;if(p)dispose(p);}
JNIEXPORT jlong JNICALL FN(create)(JNIEnv *e,jclass c,jstring stun,jint sport,jstring turn,jint port,jstring user,jstring password){
    static int loaded;
    if(!loaded){
        juice_set_log_handler(ice_log);juice_set_log_level(JUICE_LOG_LEVEL_DEBUG);
        if(psa_crypto_init()!=PSA_SUCCESS||srtp_init()!=srtp_err_status_ok)return 0;
        loaded=1;
    }
    pthread_mutex_lock(&diagnostic_lock);checks=responses=invalid=errors=relay_checks=0;pthread_mutex_unlock(&diagnostic_lock);
    Peer *p=calloc(1,sizeof(Peer));if(!p)return 0;
    p->tcp_fd=-1;
    pthread_mutex_init(&p->lock,NULL);
    mbedtls_ssl_init(&p->ssl);mbedtls_ssl_config_init(&p->config);mbedtls_pk_init(&p->key);
    mbedtls_x509_crt_init(&p->cert);mbedtls_ssl_cookie_init(&p->cookie);
    mbedtls_entropy_init(&p->entropy);mbedtls_ctr_drbg_init(&p->rng);
    TRY(identity(p));
    juice_config_t config={0};config.user_ptr=p;config.cb_recv=receive;
    juice_turn_server_t relay={0};
    jstring args[]={stun,turn,user,password};const char *v[4]={0};
    int i=0;
    for(;i<4;i++)if(!(v[i]=(*e)->GetStringUTFChars(e,args[i],NULL)))break;
    if(i==4){
        if(*v[0]){config.stun_server_host=v[0];config.stun_server_port=sport;}
        if(*v[1]){
            relay.host=v[1];relay.port=port;relay.username=v[2];relay.password=v[3];
            config.turn_servers=&relay;config.turn_servers_count=1;
        }
        p->ice=juice_create(&config);
    }
    for(int j=0;j<i;j++)(*e)->ReleaseStringUTFChars(e,args[j],v[j]);
    if(!p->ice)goto fail;
    unsigned char bytes[30];char credentials[49];
    TRY(mbedtls_ctr_drbg_random(&p->rng,bytes,sizeof(bytes)));
    for(int j=0;j<24;j++)sprintf(credentials+2*j,"%02x",bytes[j]);
    credentials[12]=0;
    snprintf(p->local_ufrag,sizeof(p->local_ufrag),"%s",credentials);
    snprintf(p->local_pwd,sizeof(p->local_pwd),"%s",credentials+13);
    TRY(juice_set_local_ice_attributes(p->ice,credentials,credentials+13));
    memcpy(&p->seq,bytes+24,2);memcpy(&p->ts,bytes+26,4);
    TRY(mbedtls_ctr_drbg_random(&p->rng,(unsigned char*)&p->ssrc,4));
    p->ssrc|=1;
    p->enc=opus_encoder_create(16000,1,OPUS_APPLICATION_VOIP,NULL);
    p->dec=opus_decoder_create(16000,1,NULL);
    if(!p->enc||!p->dec)goto fail;
    TRY(opus_encoder_ctl(p->enc,OPUS_SET_BITRATE(20000)));
    TRY(opus_encoder_ctl(p->enc,OPUS_SET_COMPLEXITY(2)));
    return (jlong)(intptr_t)p;
fail:
    dispose(p);return 0;
}
JNIEXPORT jint JNICALL FN(gather)(JNIEnv *e,jclass c,jlong handle){SELF;return juice_gather_candidates(p->ice);}
JNIEXPORT jstring JNICALL FN(local)(JNIEnv *e,jclass c,jlong handle){
    SELF;char s[4608];
    int n=snprintf(s,sizeof(s),"a=fingerprint:sha-256 %s\r\na=ssrc:%u cname:oldmax\r\na=ssrc:%u msid:stream audio\r\n",p->local,p->ssrc,p->ssrc);
    if(juice_get_local_description(p->ice,s+n,sizeof(s)-n))return NULL;
    return (*e)->NewStringUTF(e,s);
}
JNIEXPORT jint JNICALL FN(candidate)(JNIEnv *e,jclass c,jlong handle,jstring candidate){
    SELF;const char *s=(*e)->GetStringUTFChars(e,candidate,NULL);if(!s)return -1;
    int r=juice_add_remote_candidate(p->ice,s);(*e)->ReleaseStringUTFChars(e,candidate,s);return r;
}
static void export_srtp(void *arg,mbedtls_ssl_key_export_type type,const unsigned char *secret,
        size_t length,const unsigned char client[32],const unsigned char server[32],mbedtls_tls_prf_types prf){
    Peer *p=arg;
    if(type!=MBEDTLS_SSL_KEY_EXPORT_TLS12_MASTER_SECRET)return;
    unsigned char randoms[64];
    memcpy(randoms,client,32);memcpy(randoms+32,server,32);
    p->exported=mbedtls_ssl_tls_prf(prf,secret,length,"EXTRACTOR-dtls_srtp",
        randoms,sizeof(randoms),p->material,sizeof(p->material))==0;
}
static int reset(Peer *p){
    mbedtls_ssl_set_export_keys_cb(&p->ssl,export_srtp,p);
    mbedtls_ssl_set_bio(&p->ssl,p,write_packet,read_packet,NULL);
    mbedtls_ssl_set_timer_cb(&p->ssl,&p->timer,mbedtls_timing_set_delay,mbedtls_timing_get_delay);
    mbedtls_ssl_set_mtu(&p->ssl,1200);
    if(!p->client)return mbedtls_ssl_set_client_transport_id(&p->ssl,(unsigned char*)p->expected,95);
    return 0;
}
JNIEXPORT jint JNICALL FN(remote)(JNIEnv *e,jclass c,jlong handle,jstring description,jstring fp,jboolean client,jint pt){
    SELF;
    const char *s=(*e)->GetStringUTFChars(e,description,NULL);if(!s)return -1;
    int status=juice_set_remote_description(p->ice,s);(*e)->ReleaseStringUTFChars(e,description,s);
    TRY(status);
    s=(*e)->GetStringUTFChars(e,fp,NULL);if(!s)return -1;
    int len=snprintf(p->expected,96,"%s",s);(*e)->ReleaseStringUTFChars(e,fp,s);
    if(len!=95)return -1;
    p->client=client;p->pt=pt;p->rx_pt=pt;
    TRY(mbedtls_ssl_config_defaults(&p->config,client?MBEDTLS_SSL_IS_CLIENT:MBEDTLS_SSL_IS_SERVER,MBEDTLS_SSL_TRANSPORT_DATAGRAM,MBEDTLS_SSL_PRESET_DEFAULT));
    mbedtls_ssl_conf_rng(&p->config,mbedtls_ctr_drbg_random,&p->rng);
    mbedtls_ssl_conf_authmode(&p->config,MBEDTLS_SSL_VERIFY_REQUIRED);
    mbedtls_ssl_conf_ca_chain(&p->config,&p->cert,NULL);
    mbedtls_ssl_conf_verify(&p->config,pin,p);
    TRY(mbedtls_ssl_conf_own_cert(&p->config,&p->cert,&p->key));
    static const mbedtls_ssl_srtp_profile profiles[]={MBEDTLS_TLS_SRTP_AES128_CM_HMAC_SHA1_80,MBEDTLS_TLS_SRTP_UNSET};
    TRY(mbedtls_ssl_conf_dtls_srtp_protection_profiles(&p->config,profiles));
    if(!client){
        TRY(mbedtls_ssl_cookie_setup(&p->cookie,mbedtls_ctr_drbg_random,&p->rng));
        mbedtls_ssl_conf_dtls_cookies(&p->config,mbedtls_ssl_cookie_write,mbedtls_ssl_cookie_check,&p->cookie);
    }
    TRY(mbedtls_ssl_setup(&p->ssl,&p->config));
    // Identity is the authenticated SDP fingerprint, never a DNS name.
    if(client)TRY(mbedtls_ssl_set_hostname(&p->ssl,"OldMax"));
    TRY(reset(p));return 0;
fail:return -1;
}
static int start_media(Peer *p){
    unsigned char *keys=p->material,key[30]={0};
    char actual[96];
    mbedtls_dtls_srtp_info info;
    mbedtls_ssl_get_dtls_srtp_negotiation_result(&p->ssl,&info);
    if(info.MBEDTLS_PRIVATE(chosen_dtls_srtp_profile)!=MBEDTLS_TLS_SRTP_AES128_CM_HMAC_SHA1_80)return -1;
    if(fingerprint(mbedtls_ssl_get_peer_cert(&p->ssl),actual)||strcmp(actual,p->expected))return -1;
    if(!p->exported)return -1;
    for(int i=0;i<2;i++){
        int tx=i==0?p->client:!p->client;
        srtp_policy_t policy={0};
        srtp_crypto_policy_set_rtp_default(&policy.rtp);
        srtp_crypto_policy_set_rtcp_default(&policy.rtcp);
        policy.ssrc.type=tx?ssrc_specific:ssrc_any_inbound;
        policy.ssrc.value=tx?p->ssrc:0;
        memcpy(key,keys+16*i,16);memcpy(key+16,keys+32+14*i,14);
        policy.key=key;
        TRY(srtp_create(tx?&p->out:&p->in,&policy));
    }
    p->ready=1;
fail:
    mbedtls_platform_zeroize(keys,sizeof(p->material));mbedtls_platform_zeroize(key,sizeof(key));return p->ready?1:-1;
}
JNIEXPORT jint JNICALL FN(step)(JNIEnv *e,jclass c,jlong handle){
    SELF;int state=juice_get_state(p->ice);
    if(!p->transport_selected){
        int tcp=tcp_tick(p);
        if(tcp){p->use_tcp=1;p->transport_selected=1;}
        else if(state==JUICE_STATE_COMPLETED){p->transport_selected=1;tcp_close(p);}
        else if(state==JUICE_STATE_FAILED&&p->tcp_fd<0)return -1;
        else return 0;
    }
    if(p->use_tcp){if(!tcp_tick(p))return -1;}
    else if(state==JUICE_STATE_FAILED)return -1;
    if(p->ready)return 1;
    int r=mbedtls_ssl_handshake(&p->ssl);
    if(!r)return start_media(p);
    if(r==MBEDTLS_ERR_SSL_HELLO_VERIFY_REQUIRED){
        TRY(mbedtls_ssl_session_reset(&p->ssl));TRY(reset(p));return 0;
    }
    if(r==MBEDTLS_ERR_SSL_WANT_READ||r==MBEDTLS_ERR_SSL_WANT_WRITE)return 0;
    LOGERR(r);
fail:return -1;
}
static void put32(unsigned char *p,uint32_t v){
    p[0]=v>>24;p[1]=v>>16;p[2]=v>>8;p[3]=v;
}
static void sender_report(Peer *p){
    unsigned char report[64+SRTP_MAX_TRAILER_LEN] __attribute__((aligned(4)))={0};
    struct timeval now;gettimeofday(&now,NULL);
    report[0]=0x80;report[1]=200;report[3]=6;
    put32(report+4,p->ssrc);put32(report+8,(uint32_t)now.tv_sec+2208988800U);
    put32(report+12,(uint32_t)(((uint64_t)now.tv_usec<<32)/1000000));
    put32(report+16,p->ts);put32(report+20,p->sent_count);put32(report+24,p->octets);
    report[28]=0x81;report[29]=202;report[31]=4;
    put32(report+32,p->ssrc);report[36]=1;report[37]=6;memcpy(report+38,"oldmax",6);
    int size=48;
    if(srtp_protect_rtcp(p->out,report,&size)==srtp_err_status_ok)
        transport_write(p,report,size);
}
JNIEXPORT void JNICALL FN(setMid)(JNIEnv *e,jclass c,jlong handle,jint ext,jstring mid){
    SELF;const char *v=(*e)->GetStringUTFChars(e,mid,NULL);
    if(v){if(ext>0&&ext<=14&&strlen(v)<=16){p->ext_mid=ext;strcpy(p->mid,v);}
        (*e)->ReleaseStringUTFChars(e,mid,v);}
}
JNIEXPORT void JNICALL FN(setReceivePayload)(JNIEnv *e,jclass c,jlong handle,jint pt){
    SELF;if(pt>=96&&pt<=127)p->rx_pt=pt;
}
JNIEXPORT jint JNICALL FN(send)(JNIEnv *e,jclass c,jlong handle,jshortArray pcm){
    SELF;short samples[320];
    if(!p->ready||(*e)->GetArrayLength(e,pcm)!=320)return -1;
    (*e)->GetShortArrayRegion(e,pcm,0,320,samples);
    unsigned char packet[1200+SRTP_MAX_TRAILER_LEN] __attribute__((aligned(4)));
    packet[0]=128;packet[1]=p->pt|(p->sent_count==0?0x80:0);packet[2]=p->seq>>8;packet[3]=p->seq++;
    for(int j=0;j<4;j++){packet[4+j]=p->ts>>(24-j*8);packet[8+j]=p->ssrc>>(24-j*8);}
    p->ts+=960;
    int header=12;
    if(p->ext_mid){
        int length=strlen(p->mid),words=(length+4)/4;
        packet[0]|=16;packet[12]=0xbe;packet[13]=0xde;packet[14]=0;packet[15]=words;
        memset(packet+16,0,words*4);
        packet[16]=(p->ext_mid<<4)|(length-1);memcpy(packet+17,p->mid,length);
        header=16+words*4;
    }
    int n=opus_encode(p->enc,samples,320,packet+header,1200-header);
    if(n<=0)return -1;
    p->octets+=n;
    n+=header;
    if(srtp_protect(p->out,packet,&n)!=srtp_err_status_ok)return -1;
    int result=transport_write(p,packet,n);
    if (++p->sent_count % 100 == 1) __android_log_print(ANDROID_LOG_INFO,"OldVoice","RTP sent=%u received=%u rejected=%u decoded=%u",p->sent_count,p->received_count,p->rejected_count,p->decoded_count);
    if(p->sent_count%100==1)sender_report(p);
    return result;
}
static const char *route_kind(const char *candidate){
    if(strstr(candidate," typ relay"))return "relay";
    if(strstr(candidate," typ srflx"))return "srflx";
    if(strstr(candidate," typ prflx"))return "prflx";
    if(strstr(candidate," typ host"))return "host";
    return "?";
}
JNIEXPORT jstring JNICALL FN(stats)(JNIEnv *e,jclass c,jlong handle){
    SELF;char buffer[256];unsigned sent,recv,bad,err,relay;
    char source[JUICE_MAX_CANDIDATE_SDP_STRING_LEN]={0},dest[JUICE_MAX_CANDIDATE_SDP_STRING_LEN]={0};
    juice_get_selected_candidates(p->ice,source,sizeof(source),dest,sizeof(dest));
    pthread_mutex_lock(&diagnostic_lock);
    sent=checks;recv=responses;bad=invalid;err=errors;relay=relay_checks;
    pthread_mutex_unlock(&diagnostic_lock);
    int state=juice_get_state(p->ice);
    pthread_mutex_lock(&p->lock);
    snprintf(buffer,sizeof(buffer),"%u/%u/%u/%u wire=%u other=%u ICE=%d %s>%s STUN=%u/%u bad=%u err=%u relay=%u TCP=%d:%u/%u:%d",p->sent_count,p->received_count,p->rejected_count,p->decoded_count,p->wire_count,p->other_count,state,p->use_tcp?"tcp":route_kind(source),p->use_tcp?"tcp":route_kind(dest),sent,recv,bad,err,relay,p->tcp_state,p->tcp_checks,p->tcp_responses,p->tcp_error);
    pthread_mutex_unlock(&p->lock);
    return (*e)->NewStringUTF(e,buffer);
}
JNIEXPORT jint JNICALL FN(read)(JNIEnv *e,jclass c,jlong handle,jshortArray pcm){
    SELF;Packet pkt;
    if(!p->ready||(*e)->GetArrayLength(e,pcm)<1920)return -1;
    unsigned char *b=pkt.data;
    // Feed retransmitted DTLS handshakes to TLS even after media starts.
    // The final server flight may need to be sent again.
    if(p->use_tcp&&!tcp_tick(p))return -1;
    int tls=mbedtls_ssl_read(&p->ssl,b,sizeof(pkt.data));
    if(tls<0&&tls!=MBEDTLS_ERR_SSL_WANT_READ&&tls!=MBEDTLS_ERR_SSL_WANT_WRITE)
        LOGERR(tls);
    for(int k=0;k<8;k++){
        int n=read_media(p,b,sizeof(pkt.data));
        if(n<0)return 0;
        if(n<22||b[0]>>6!=2||(b[1]&127)!=p->rx_pt){++p->other_count;continue;}
        ++p->received_count;
        srtp_err_status_t result=srtp_unprotect(p->in,b,&n);
        if(result!=srtp_err_status_ok||n<12){
            if(++p->rejected_count%100==1) LOGERR(result);
            continue;
        }
        int offset=12+(b[0]&15)*4;
        if(b[0]&16){
            if(offset+4>n)continue;
            offset+=4+4*(b[offset+2]*256+b[offset+3]);
        }
        if(b[0]&32)n-=b[n-1];
        if(n<=offset)continue;
        short samples[1920];
        int count=opus_decode(p->dec,b+offset,n-offset,samples,1920,0);
        if(count>0){++p->decoded_count;(*e)->SetShortArrayRegion(e,pcm,0,count,samples);return count;}
    }
    return 0;
}

#include <mbedtls/oid.h>
static int parse_cert(JNIEnv *env,mbedtls_x509_crt *chain,jbyteArray bytes){
    if(!bytes)return -1;
    jsize n=(*env)->GetArrayLength(env,bytes);
    if(n<=0||n>65536)return -1;
    jbyte *buf=(*env)->GetByteArrayElements(env,bytes,NULL);
    if(!buf)return -1;
    int r=mbedtls_x509_crt_parse_der(chain,(const unsigned char*)buf,n);
    (*env)->ReleaseByteArrayElements(env,bytes,buf,JNI_ABORT);
    return r;
}
// Gingerbread's system X.509 provider lacks some EC algorithms used by the media CDN.
// Validate the actual server chain, hostname, dates and TLS server purpose against bundled CAs.
JNIEXPORT jboolean JNICALL Java_ru_maxold_app_LegacyTrust_verify(JNIEnv *env,jclass cls,
        jstring host,jobjectArray certificates,jbyteArray ecc,jbyteArray rsa){
    int n=(*env)->GetArrayLength(env,certificates);
    if(n<1||n>8)return JNI_FALSE;
    mbedtls_x509_crt roots,chain;
    mbedtls_x509_crt_init(&roots);mbedtls_x509_crt_init(&chain);
    int ok=0;
    if(parse_cert(env,&roots,ecc)||parse_cert(env,&roots,rsa))goto done;
    for(int i=0;i<n;i++){
        jbyteArray der=(*env)->GetObjectArrayElement(env,certificates,i);
        if(parse_cert(env,&chain,der))goto done;
        (*env)->DeleteLocalRef(env,der);
    }
    const char *name=(*env)->GetStringUTFChars(env,host,NULL);
    if(!name)goto done;
    uint32_t flags=0;
    ok=chain.subject_alt_names.buf.p!=NULL && !chain.MBEDTLS_PRIVATE(ca_istrue) &&
        mbedtls_x509_crt_verify(&chain,&roots,NULL,name,&flags,NULL,NULL)==0 && !flags &&
        mbedtls_x509_crt_check_key_usage(&chain,MBEDTLS_X509_KU_DIGITAL_SIGNATURE)==0 &&
        mbedtls_x509_crt_check_extended_key_usage(&chain,MBEDTLS_OID_SERVER_AUTH,MBEDTLS_OID_SIZE(MBEDTLS_OID_SERVER_AUTH))==0;
    (*env)->ReleaseStringUTFChars(env,host,name);
done:
    mbedtls_x509_crt_free(&chain);mbedtls_x509_crt_free(&roots);
    return ok?JNI_TRUE:JNI_FALSE;
}
