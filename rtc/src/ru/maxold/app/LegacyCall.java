package ru.maxold.app;

import android.app.AlertDialog;
import android.media.*;
import android.os.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static ru.maxold.app.MaxPacket.map;

/** One audio-only call on pre-Jelly Bean or ARMv6. No libwebrtc classes here. */
public final class LegacyCall extends CallSignal {
    private final TextView label;
    private String summary="",details="";
    private boolean expanded;
    private final AudioManager audio;
    private final boolean oldSpeaker;
    private final int oldMode;
    private volatile boolean muted,connected,serverMode;
    private volatile int generation;
    private JSONObject serverOffer;
    private boolean accepted;
    private volatile boolean requestedServer;
    private final BlockingQueue<JSONObject> events=new ArrayBlockingQueue<>(96);
    private final Set<String> sent=new HashSet<>();
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private VoicePeer local,loop;
    private AudioRecord mic;
    private AudioTrack output;
    private static final int RATE=16000;

    public static void start(MainActivity ui,long id,boolean video){
        if(!video)launch(ui,id,null);
    }
    public static void ring(MainActivity ui,String session,String vcp,long caller,String name,boolean video,boolean silent)throws Exception{
        Incoming call=new Incoming(ui,session,vcp,caller,name,video);
        if(call.video)throw new IllegalArgumentException();
        call.show(silent);
    }
    public static void testIncoming(MainActivity ui){
        if(active==null&&Incoming.pending==null)new Incoming(ui).show(true);
    }
    static void launch(MainActivity ui,long id,Incoming incoming){
        if(active!=null||ui.isFinishing()||!ui.foreground)return;
        LegacyCall call=new LegacyCall(ui,id);
        active=call;call.incoming=incoming;VoicePlay.stop();
        call.main.postDelayed(()->{if(!call.ended&&!call.connected&&!call.serverMode)call.fail("Нет ответа");},id==0?20000:55000);
        if(id==0)call.runAudio(null);
        else call.guard(call::beginSignal);
    }
    private LegacyCall(MainActivity ui,long id){
        super(ui,id,false);
        audio=(AudioManager)ui.getSystemService("audio");
        oldSpeaker=audio.isSpeakerphoneOn();oldMode=audio.getMode();
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,10,12);
        label=Skin.text(ui,"Подготовка аудиоканала…",15,Skin.INK);box.addView(label);
        if(id!=0){
            Button diagnostic=Skin.button(ui,"Статистика связи",Skin.GLASS,0,13);
            diagnostic.setOnClickListener(v->{
                expanded=!expanded;
                diagnostic.setText(expanded?"Скрыть статистику":"Статистика связи");
                renderStatus();
            });
            box.addView(diagnostic);
            Button mute=Skin.button(ui,"Выключить микрофон",Skin.GLASS,0,14);
            mute.setOnClickListener(v->{
                muted=!muted;mute.setText(muted?"Включить микрофон":"Выключить микрофон");
                if(connected)guard(()->media("change-media-settings"));
            });box.addView(mute);
            Button speaker=Skin.button(ui,"Громкая связь",Skin.GLASS,0,14);
            speaker.setOnClickListener(v->{
                audio.setSpeakerphoneOn(!audio.isSpeakerphoneOn());
                speaker.setText(audio.isSpeakerphoneOn()?"Телефон":"Громкая связь");
            });box.addView(speaker);
        }
        AlertDialog dialog=Skin.dialog(ui).setTitle(id==0?"Проверка аудио":"Аудиозвонок MAX")
                .setView(box).setNegativeButton("Закрыть",null).create();
        dialog.setOnDismissListener(d->end());
        ui.stopMedia=()->{end();dialog.dismiss();};
        dialog.show();
    }
    private void renderStatus(){
        label.setText(expanded&&details.length()>0?summary+"\n"+details:summary);
    }
    void status(String msg){summary=msg;renderStatus();}
    boolean microphone(){return !muted;}
    void peerReady(JSONObject ice)throws Exception{
        if(incoming!=null)acceptOnce();
        status(incoming==null?"Вызов…":"Принимаю звонок…");
        runAudio(ice);
    }
    void peerData(JSONObject payload){
        if(serverMode)return;
        if(!events.offer(payload))fail("Слишком много данных звонка");
    }
    private void acceptOnce()throws Exception{
        if(!accepted){media("accept-call");accepted=true;}
    }
    void topologyChanged(JSONObject ice)throws Exception{
        if(serverMode)return;
        serverMode=true;
        details="";
        generation++;
        connected=false;
        events.clear();
        status("Подключаюсь к серверу звонков…");
        main.postDelayed(()->{if(!ended&&serverOffer==null)fail("Сервер MAX не прислал параметры звонка");},20000);
        acceptOnce();
        send("allocate-consumer",new JSONObject().put("capabilities",new JSONObject(map(
                "maxH264Decoders",10,"producerNotificationDataChannelVersion",7,"producerCommandDataChannelVersion",2,
                "audioMix",true,"consumerUpdate",true,"onDemandTracks",true,"singleSession",true,
                "unifiedPlan",true,
                "red",true,"videoTracksCount",10,"csrcAccessible",true))));
    }
    void producerUpdated(JSONObject msg)throws Exception{
        if(!serverMode)topologyChanged(iceParams);
        if(serverOffer!=null&&String.valueOf(serverOffer.opt("description")).equals(String.valueOf(msg.opt("description")))&&String.valueOf(serverOffer.opt("sessionId")).equals(String.valueOf(msg.opt("sessionId"))))return;
        generation++;
        connected=false;
        serverOffer=msg;
        status("Согласование аудио с сервером…");
        runAudio(iceParams);
        final int epoch=generation;
        main.postDelayed(()->{if(!ended&&!connected&&epoch==generation)fail("Сервер MAX не ответил на запрос аудиосвязи");},45000);
    }
    private int reallocations;
    private void switchToServer(int epoch)throws Exception{
        if(epoch!=generation||serverMode||ended||requestedServer)return;
        requestedServer=true;
        status("Нет прямой связи. Запрашиваю сервер MAX…");
        send("switch-topology",new JSONObject(map("topology","SERVER","force",false)));
        main.postDelayed(()->{
            if(!ended&&epoch==generation&&!serverMode&&!connected)
                fail("Не удалось подключиться напрямую или через сервер MAX");
        },15000);
    }
    private void retryServer(int epoch)throws Exception{
        if(epoch!=generation||ended||connected||reallocations>=2)return;
        reallocations++;
        status("Повторное подключение к серверу MAX…");
        send("request-realloc",new JSONObject());
    }
    private void acceptProducer(JSONObject offer,int epoch)throws Exception{
        Object d=offer.opt("description");
        String remoteSdp=d instanceof JSONObject?((JSONObject)d).optString("sdp",((JSONObject)d).optString("description")):String.valueOf(d);
        local.configureServer(remoteSdp);
        local.gather();
        later(()->{if(epoch==generation)status("Выбираю маршрут для звонка…");});
        long until=SystemClock.elapsedRealtime()+3500;
        while(!ended&&epoch==generation&&SystemClock.elapsedRealtime()<until){
            String ice=local.local();
            if(ice.contains("a=end-of-candidates")||ice.contains(" typ relay"))break;
            Thread.sleep(100);
        }
        if(ended||epoch!=generation)return;
        String answer=local.serverAnswer();
        JSONArray ssrcs=new JSONArray();
        Set<String> seen=new LinkedHashSet<>();
        for(String line:remoteSdp.split("\r?\n")){
            if(line.startsWith("a=ssrc:")){
                String id=line.substring(7).split(" ")[0];
                if(id.matches("[0-9]{1,10}")&&seen.add(id))ssrcs.put(id);
            }
        }
        JSONObject payload=new JSONObject().put("description",answer);
        producerReply="pending";
        if(ssrcs.length()>0)payload.put("ssrcs",ssrcs);
        if(offer.has("sessionId"))payload.put("sessionId",offer.get("sessionId"));
        later(()->{if(epoch!=generation)return;status("Ожидаю аудиоканал MAX…");send("accept-producer",payload);media("change-media-settings");});
        main.postDelayed(()->guard(()->retryServer(epoch)),12000);
    }
    private void transmit(JSONObject data){
        later(()->{
            if(!serverMode)send("transmit-data",new JSONObject(map("participantId",peer,"participantType",type,
                "deviceIdx",device,"data",data,"capabilities",CAPS)));
        });
    }
    private int updates;
    private void updatePeer(JSONObject desc,int epoch)throws Exception{
        String sdp=desc.optString("sdp","");
        boolean offer="offer".equals(desc.optString("type"));
        if(!offer&&!"answer".equals(desc.optString("type")))return;
        updates++;
        if(!local.sameTransport(sdp)||sdp.contains("a=inactive")||sdp.contains("a=recvonly")||sdp.contains("a=sendonly")){
            // libjuice cannot replace credentials on a live agent. Negotiate a new
            // server session instead of using stale keys with a different endpoint.
            later(()->switchToServer(epoch));
            return;
        }
        for(String line:sdp.split("\\r?\\n"))
            if(line.startsWith("a=candidate:"))local.add(line.substring(2));
        if(offer)describe(false);
    }
    private void describe(boolean offer)throws Exception{
        String sdp=local.description(offer);
        for(String line:sdp.split("\r\n"))if(line.startsWith("a=candidate:"))sent.add(line);
        transmit(new JSONObject().put("sdp",new JSONObject(map("type",offer?"offer":"answer","sdp",sdp))));
        if(offer)later(this::acceptOnce);
    }
    private void candidates()throws Exception{
        for(String line:local.local().split("\r\n")){
            if(!line.startsWith("a=candidate:")||!sent.add(line))continue;
            transmit(new JSONObject().put("candidate",new JSONObject(map("candidate",line.substring(2),
                    "sdpMid",local.mid(),"sdpMLineIndex",0))));
        }
    }
    private static final class Server {
        String host="",user="",pass="";
        int port=3478;
        Server(JSONObject ice,String kind)throws Exception{
            JSONObject group=ice==null?null:ice.optJSONObject(kind);
            if(group==null)return;
            user=group.optString("username","");pass=group.optString("credential","");
            JSONArray urls=group.optJSONArray("urls");
            if(urls==null)urls=new JSONArray().put(group.optString("urls",""));
            for(int i=0;i<urls.length();i++){
                String url=urls.optString(i);
                if(!url.startsWith(kind+":")||url.contains("transport=tcp"))continue;
                java.net.URI uri=new java.net.URI(kind+"://"+url.substring(kind.length()+1).replaceFirst("^//",""));
                if(uri.getHost()==null)continue;
                host=uri.getHost();if(uri.getPort()>0)port=uri.getPort();break;
            }
        }
    }
    private void runAudio(JSONObject ice){
        final int epoch=generation;
        final JSONObject offer=serverOffer;
        worker.execute(()->{
            try{
                if(ended||epoch!=generation)return;
                sent.clear();
                Server stun=new Server(ice,"stun"),turn=new Server(ice,"turn");
                local=new VoicePeer(stun.host,stun.port,turn.host,turn.port,turn.user,turn.pass);
                if(callee==0){
                    local.gather();
                    loop=new VoicePeer("",0,"",0,"","");
                    loop.configure(local.description(true),true);loop.gather();
                    local.configure(loop.description(false),false);
                }else if(offer!=null){
                    acceptProducer(offer,epoch);
                }else if(incoming==null){
                    local.gather();describe(true);
                }
                List<String> waiting=new ArrayList<>();
                long next=0,nextStatus=0;
                short[] discard=null;
                while(!ended&&epoch==generation){
                    JSONObject event;
                    while((event=events.poll())!=null){
                        JSONObject desc=event.optJSONObject("sdp"),candidate=event.optJSONObject("candidate");
                        if(desc!=null&&!local.configured){
                            boolean remoteOffer=incoming!=null;
                            if(!(remoteOffer?"offer":"answer").equals(desc.optString("type")))continue;
                            local.configure(desc.getString("sdp"),remoteOffer);
                            if(remoteOffer){local.gather();describe(false);}
                            for(String item:waiting)local.add(item);
                            waiting.clear();
                        }else if(desc!=null)updatePeer(desc,epoch);
                        if(candidate!=null){
                            String line=candidate.optString("candidate","");
                            if(local.configured)local.add(line);else if(waiting.size()<48)waiting.add(line);
                        }
                    }
                    if(offer==null&&callee!=0&&(incoming==null||local.configured)&&SystemClock.elapsedRealtime()>=next){
                        candidates();next=SystemClock.elapsedRealtime()+250;
                    }
                    if(offer!=null&&SystemClock.elapsedRealtime()>=nextStatus){
                        final String stats=local.stats()+" "+local.direction+" answer="+producerReply;
                        later(()->{if(epoch==generation){details="SFU "+stats;renderStatus();}});
                        nextStatus=SystemClock.elapsedRealtime()+2000;
                    }
                    boolean ready;
                    try{ready=local.pump();}
                    catch(IllegalStateException failure){
                        if(offer==null){
                            if(callee==0)throw failure;
                            final String stats=local.stats();
                            later(()->{
                                if(epoch!=generation)return;
                                details="ICE/DTLS "+stats;
                                switchToServer(epoch);
                            });
                            return;
                        }
                        later(()->{
                            if(epoch!=generation)return;
                            if(reallocations>=2)fail("Нет соединения с сервером MAX");
                            else retryServer(epoch);
                        });
                        return;
                    }
                    if(loop!=null)ready=loop.pump()&&ready;
                    if(ready){
                        if(offer==null&&callee!=0&&incoming==null&&!peerAccepted){
                            // ICE and DTLS may finish while the other device is ringing.
                            // Keep the handshake alive without opening the microphone.
                            if(discard==null)discard=new short[1920];
                            local.read(discard);
                            Thread.sleep(80);
                            continue;
                        }
                        stream(epoch);return;
                    }
                    Thread.sleep(12);
                }
            }catch(Throwable e){
                later(()->{if(epoch!=generation)return;fail(e instanceof IllegalArgumentException||e instanceof IllegalStateException?
                    "Звонок: "+e.getMessage():"Аудиоканал недоступен · "+e.getClass().getSimpleName());});
            }finally{
                if(mic!=null){try{mic.stop();}catch(Exception ignored){}mic.release();}
                if(output!=null){try{output.stop();}catch(Exception ignored){}output.release();}
                if(local!=null)local.close();if(loop!=null)loop.close();
                local=null;loop=null;mic=null;output=null;
            }
        });
    }
    private void stream(int epoch)throws Exception{
        if(ended||epoch!=generation)return;
        int format=AudioFormat.ENCODING_PCM_16BIT;
        int in=AudioFormat.CHANNEL_IN_MONO,out=AudioFormat.CHANNEL_OUT_MONO;
        mic=new AudioRecord(MediaRecorder.AudioSource.MIC,RATE,in,format,Math.max(3200,AudioRecord.getMinBufferSize(RATE,in,format)));
        if(mic.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("Нет микрофона");
        if(loop==null){
            audio.setMode(android.os.Build.VERSION.SDK_INT>=11?3:AudioManager.MODE_IN_CALL);
            output=new AudioTrack(AudioManager.STREAM_VOICE_CALL,RATE,out,format,
                    Math.max(2560,AudioTrack.getMinBufferSize(RATE,out,format)),AudioTrack.MODE_STREAM);
            output.play();
        }
        if(ended||epoch!=generation)return;
        mic.startRecording();
        if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("Микрофон занят");
        final boolean testing=loop!=null;
        later(()->{
            if(epoch!=generation)return;
            connected=true;
            status(testing?"Проверка микрофона и Opus…":"Ожидаю звук собеседника…");
            if(!testing&&!serverMode)media("change-media-settings");
        });
        short[] frame=new short[320],decoded=new short[1920];
        int received=0,returned=0,micPeak=0,remotePeak=0;
        long nextCandidates=0;
        long last=SystemClock.elapsedRealtime(), nextStats=last+2000;
        while(!ended&&epoch==generation){
            if(!testing&&!serverMode){
                // Trickle ICE and renegotiation continue after DTLS completes.
                JSONObject event;
                while((event=events.poll())!=null){
                    JSONObject desc=event.optJSONObject("sdp"),candidate=event.optJSONObject("candidate");
                    if(desc!=null)updatePeer(desc,epoch);
                    if(candidate!=null)local.add(candidate.optString("candidate",""));
                }
                long now=SystemClock.elapsedRealtime();
                if(now>=nextCandidates){
                    candidates();
                    nextCandidates=local.local().contains("a=end-of-candidates")?Long.MAX_VALUE:now+1000;
                }
            }
            for(int n=0;n<frame.length;){
                int got=mic.read(frame,n,frame.length-n);
                if(got<=0)throw new IllegalStateException("Ошибка микрофона");
                n+=got;
            }
            if(ended||epoch!=generation)return;
            if(muted)Arrays.fill(frame,(short)0);
            for(int i=0;i<frame.length;i+=8)micPeak=Math.max(micPeak,Math.abs((int)frame[i]));
            local.write(frame);
            if(loop!=null){
                int count=loop.read(decoded);
                if(count==320){returned++;System.arraycopy(decoded,0,frame,0,count);loop.write(frame);}
            }
            int n=local.read(decoded);
            if(n<0)throw new IllegalStateException("Соединение прервано");
            if(n>0){
                received++;last=SystemClock.elapsedRealtime();
                for(int i=0;i<n;i+=8)remotePeak=Math.max(remotePeak,Math.abs((int)decoded[i]));
                if(output!=null&&output.write(decoded,0,n)<0)throw new IllegalStateException("Ошибка динамика");
            }
            if(loop!=null&&received>=50){
                final int a=returned,b=received;
                later(()->{status("Звук работает · туда "+a+", обратно "+b+" пакетов");end();});return;
            }
            if(loop==null&&!serverMode&&(peerAccepted||incoming!=null)&&!requestedServer&&SystemClock.elapsedRealtime()-last>12000){
                later(()->switchToServer(epoch));
            }
            if(loop==null&&SystemClock.elapsedRealtime()>=nextStats){
                final String stats=local.stats()+" SDP="+updates+" MIC="+micPeak+" RX="+remotePeak;
                micPeak=remotePeak=0;
                final boolean receiving=received>0&&SystemClock.elapsedRealtime()-last<3000;
                later(()->{
                    if(epoch!=generation)return;
                    details="RTP: "+stats;
                    status(receiving?"Разговор · "+(serverMode?"через сервер":"напрямую"):"Нет входящего звука…");
                });
                nextStats=SystemClock.elapsedRealtime()+2000;
            }
            if(SystemClock.elapsedRealtime()-last>(testing?6000:30000))throw new IllegalStateException("Не поступают аудиопакеты");
        }
    }
    void end(){
        if(ended)return;
        ended=true;ui.stopMedia=null;main.removeCallbacksAndMessages(null);closeSignal();
        if(callee!=0){audio.setMode(oldMode);if(audio.isSpeakerphoneOn()!=oldSpeaker)audio.setSpeakerphoneOn(oldSpeaker);}
    }
}
