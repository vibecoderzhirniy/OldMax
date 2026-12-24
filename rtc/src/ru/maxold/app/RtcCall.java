package ru.maxold.app;

import android.app.*;
import android.media.AudioManager;
import android.os.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import org.webrtc.*;
import okhttp3.*;
import static ru.maxold.app.MaxPacket.map;

public final class RtcCall implements okhttp3.internal.ws.CallSocket.Listener {
    static RtcCall live;
    static PeerConnectionFactory factory;
    static EglBase egl;
    final MainActivity ui;
    final long callee;
    final boolean video;
    final Handler main=new Handler(Looper.getMainLooper());
    final AudioManager audio;
    final int oldMode;
    final boolean oldSpeaker;
    final TextView state;
    final AlertDialog dialog;
    final LinearLayout body;
    AudioSource source;
    AudioTrack mic;
    CameraVideoCapturer camera;
    VideoSource videoSource;
    VideoTrack camTrack;
    SurfaceTextureHelper helper;
    SurfaceViewRenderer remote,preview;
    volatile boolean ended;
    okhttp3.internal.ws.CallSocket socket;
    volatile MaxTls tls;
    Side a,b;
    long self,peer;
    int device,sequence;
    String type="USER";
    boolean connected;
    long left=-1,right=-1;
    long videoPackets;
    static final String CAPS="3c02f";

    public static void start(MainActivity ui,long id,boolean video){
        if(live!=null)return;
        RtcCall call=new RtcCall(ui,id,video);
        live=call;
        call.dialog.show();
        call.main.post(()->call.guard(call::begin));
    }
    RtcCall(MainActivity ui,long id,boolean video){
        this.ui=ui;callee=id;this.video=video;
        audio=(AudioManager)ui.getSystemService("audio");
        oldMode=audio.getMode();oldSpeaker=audio.isSpeakerphoneOn();
        body=new LinearLayout(ui);body.setOrientation(1);body.setBackgroundColor(Skin.BG);Skin.pad(body,8,12);
        state=Skin.text(ui,"Подготовка…",16,Skin.INK);body.addView(state);
        Button mute=Skin.button(ui,"Выключить микрофон",Skin.GLASS,0,14);
        mute.setOnClickListener(v->{if(mic!=null){mic.setEnabled(!mic.enabled());mute.setText(mic.enabled()?"Выключить микрофон":"Включить микрофон");if(connected && callee!=0)guard(()->media("change-media-settings"));}});
        Button speaker=Skin.button(ui,"Громкая связь",Skin.GLASS,0,14);
        speaker.setOnClickListener(v->{audio.setSpeakerphoneOn(!audio.isSpeakerphoneOn());speaker.setText(audio.isSpeakerphoneOn()?"Телефон":"Громкая связь");});
        if(id!=0){body.addView(mute);body.addView(speaker);}
        dialog=Skin.dialog(ui).setTitle(id==0?"Проверка WebRTC":video?"Видеозвонок":"Аудиозвонок")
            .setView(body).setNegativeButton("Завершить",null).create();
        ui.stopMedia=()->{end();dialog.dismiss();};
        dialog.setOnDismissListener(d->end());
    }
    interface Work{void run() throws Exception;}
    void guard(Work w){
        if(ended)return;
        try{w.run();}catch(Throwable e){fail("Ошибка "+e.getClass().getSimpleName());}
    }
    void later(Work w){main.post(()->guard(w));}
    void status(String msg){state.setText(msg);android.util.Log.i("OldMaxRTC",msg);}
    void fail(String msg){if(ended)return;status(msg);end();}
    void begin()throws Exception{
        if(factory==null){
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ui.getApplicationContext()).createInitializationOptions());
            egl=EglBase.create();
            // Exynos MediaCodec can crash in nativeOnEncodedFrame during Camera1 switches.
            factory=PeerConnectionFactory.builder().setVideoEncoderFactory(new SoftwareVideoEncoderFactory())
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())).createPeerConnectionFactory();
        }
        audio.setMode(AudioManager.MODE_IN_COMMUNICATION);audio.setSpeakerphoneOn(video);
        source=factory.createAudioSource(new MediaConstraints());
        mic=factory.createAudioTrack("audio",source);
        if(video){
            Camera1Enumerator cameras=new Camera1Enumerator(false);
            String[] names=cameras.getDeviceNames();
            if(names.length==0){fail("Камера недоступна");return;}
            String selected=names[0];
            for(String name:names)if(cameras.isFrontFacing(name)){selected=name;break;}
            camera=cameras.createCapturer(selected,null);
            if(camera==null){fail("Камера недоступна");return;}
            boolean front=cameras.isFrontFacing(selected);
            videoSource=factory.createVideoSource(false);
            helper=SurfaceTextureHelper.create("OldMaxCamera",egl.getEglBaseContext());
            camera.initialize(helper,ui.getApplicationContext(),videoSource.getCapturerObserver());
            camera.startCapture(320,240,15);
            camTrack=factory.createVideoTrack("video",videoSource);
            remote=new SurfaceViewRenderer(ui);remote.init(egl.getEglBaseContext(),null);
            FrameLayout stage=new FrameLayout(ui);
            stage.setBackgroundColor(0xff111111);
            stage.addView(remote,new FrameLayout.LayoutParams(-1,-1));
            preview=new SurfaceViewRenderer(ui);
            preview.setZOrderMediaOverlay(true);
            preview.init(egl.getEglBaseContext(),new RendererCommon.RendererEvents(){
                public void onFirstFrameRendered(){android.util.Log.i("OldMaxRTC","Предпросмотр запущен");}
                public void onFrameResolutionChanged(int w,int h,int rotation){}
            });
            preview.setMirror(front);
            preview.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
            int height=Math.max(96,Math.min(210,(int)(ui.getResources().getDisplayMetrics().heightPixels/
                ui.getResources().getDisplayMetrics().density)-314));
            int small=Math.min(96,height/2);
            FrameLayout.LayoutParams tile=new FrameLayout.LayoutParams(Skin.dp(ui,small*3/4),Skin.dp(ui,small),
                android.view.Gravity.TOP|android.view.Gravity.RIGHT);
            tile.topMargin=tile.rightMargin=Skin.dp(ui,6);
            stage.addView(preview,tile);
            body.addView(stage,0,new LinearLayout.LayoutParams(-1,Skin.dp(ui,height)));
            camTrack.addSink(preview);
            if(names.length>1){
                Button flip=Skin.button(ui,front?"На заднюю камеру":"На фронтальную камеру",Skin.GLASS,0,14);
                body.addView(flip,1);
                flip.setOnClickListener(v->guard(()->{
                    flip.setEnabled(false);
                    camera.switchCamera(new CameraVideoCapturer.CameraSwitchHandler(){
                        public void onCameraSwitchDone(boolean nowFront){
                            later(()->{
                                preview.setMirror(nowFront);
                                flip.setText(nowFront?"На заднюю камеру":"На фронтальную камеру");
                                flip.setEnabled(true);
                                android.util.Log.i("OldMaxRTC",nowFront?"Фронтальная камера":"Задняя камера");
                            });
                        }
                        public void onCameraSwitchError(String error){
                            later(()->{
                                flip.setEnabled(true);
                                Toast.makeText(ui,"Не удалось переключить камеру",Toast.LENGTH_SHORT).show();
                            });
                        }
                    });
                }));
                preview.setOnClickListener(v->{if(flip.isEnabled())flip.performClick();});
            }
        }
        main.postDelayed(()->{if(!ended&&!connected)fail("Нет соединения");},callee==0?15000:50000);
        if(callee==0){
            status(video?"Проверка видео…":"Проверка аудиоканала…");
            a=new Side(null,true);b=new Side(null,true);
            a.other=b;b.other=a;a.offer();return;
        }
        status("Подключаюсь к MAX…");
        new Thread(()->{
            try{
                String params=new JSONObject(map("platform","ANDROID","sdkVersion","0.2.1.3","clientAppKey","CGPGAGLGDIHBABABA",
                    "deviceId",ui.getPreferences(0).getString("deviceId",""),"protocolVersion",5,"onlyAdminCanRecord",false,
                    "isWaitForAdminEnabled",false,"hexCapability",CAPS)).toString();
                MaxPacket client=ui.client();
                if(ended)return;
                Map<?,?> reply=client.request(78,map("conversationId",UUID.randomUUID().toString(),"calleeIds",Collections.singletonList(callee),"internalParams",params,"isVideo",video));
                JSONObject data=new JSONObject(String.valueOf(reply.get("internalCallerParams")));
                later(()->{
                    self=data.getJSONObject("id").getLong("internal");
                    String endpoint=data.getString("endpoint");
                    if(!endpoint.startsWith("wss://"))throw new IllegalArgumentException();
                    HttpUrl.Builder url=HttpUrl.parse("https://"+endpoint.substring(6)).newBuilder();
                    url.setQueryParameter("version","5").setQueryParameter("capabilities",CAPS).setQueryParameter("device","Android/"+Build.MODEL)
                        .setQueryParameter("platform","ANDROID").setQueryParameter("clientType","ONE_ME").setQueryParameter("appVersion","sdk-0.2.1.3")
                        .setQueryParameter("osVersion",String.valueOf(Build.VERSION.SDK_INT)).setQueryParameter("tgt","start");
                    socket=new okhttp3.internal.ws.CallSocket(this);
                    HttpUrl target=url.build();
                    new Thread(()->{
                        try{
                            tls=new MaxTls(ui,target.host(),target.port(),true,true);
                            if(ended){release();return;}
                            socket.run(target,tls.in(),tls.out());
                        }catch(Exception e){failure(e.getClass().getSimpleName());}
                    },"OldMaxWS").start();
                });
            }catch(Exception e){later(()->fail(e instanceof MaxPacket.MaxError?e.getMessage():"Не удалось начать звонок"));}
        }).start();
    }
    void send(String cmd,JSONObject obj)throws Exception{
        if(!socket.send(obj.put("command",cmd).put("sequence",++sequence).toString()))throw new java.io.IOException();
    }
    void media(String cmd)throws Exception{
        send(cmd,new JSONObject().put("mediaSettings",new JSONObject(map("isAudioEnabled",mic.enabled(),"isVideoEnabled",video,"isScreenSharingEnabled",false,"isAnimojiEnabled",false))));
    }
    public void message(String text){
        later(()->{
            if(text.trim().startsWith("{"))receive(new JSONObject(text));
        });
    }
    public void failure(String error){later(()->fail("Сигнализация: "+error));}
    public void release(){MaxTls current=tls;if(current!=null)current.close();}
    void receive(JSONObject msg)throws Exception{
        String event=msg.optString("notification");
        if("connection".equals(event)&&a==null){
            JSONObject conv=msg.getJSONObject("conversation");
            if("SERVER".equals(conv.optString("topology"))){fail("Для звонка нужен серверный режим SFU");return;}
            JSONArray people=conv.getJSONArray("participants");
            for(int i=0;i<people.length();i++){
                JSONObject p=people.getJSONObject(i);
                if(p.getLong("id")==self)continue;
                peer=p.getLong("id");
                if(p.optJSONArray("responderTypes")!=null)type=p.getJSONArray("responderTypes").optString(0,"USER");
                if(p.optJSONArray("responderDeviceIdxs")!=null)device=p.getJSONArray("responderDeviceIdxs").optInt(0);
                break;
            }
            if(peer==0){fail("Участник недоступен");return;}
            a=new Side(msg.optJSONObject("conversationParams"),true);
            status("Вызов…");a.offer();
        }else if("transmitted-data".equals(event)&&a!=null){
            JSONObject payload=msg.optJSONObject("data");
            if(payload!=null)a.receive(payload);
        }
        else if("hungup".equals(event)||"closed-conversation".equals(event))fail("Вызов завершён");
        else if(msg.has("error")&&!msg.isNull("error"))fail("MAX отклонил команду звонка");
    }
    abstract class Sdp implements SdpObserver{
        public void onCreateFailure(String s){later(()->fail("Ошибка SDP"));}
        public void onSetFailure(String s){onCreateFailure(s);}
        public void onCreateSuccess(SessionDescription d){}
        public void onSetSuccess(){}
    }
    final class Side implements PeerConnection.Observer{
        final PeerConnection pc;
        final List<IceCandidate> waiting=new ArrayList<>();
        boolean ready;
        Side other;
        Side(JSONObject ice,boolean send)throws Exception{
            List<PeerConnection.IceServer> servers=new ArrayList<>();
            for(String kind:new String[]{"turn","stun"}){
                JSONObject group=ice==null?null:ice.optJSONObject(kind);
                if(group==null)continue;
                JSONArray urls=group.optJSONArray("urls");
                if(urls==null)urls=new JSONArray().put(group.optString("urls"));
                for(int i=0;i<urls.length();i++)servers.add(PeerConnection.IceServer.builder(urls.getString(i))
                    .setUsername(group.optString("username")).setPassword(group.optString("credential")).createIceServer());
            }
            PeerConnection.RTCConfiguration config=new PeerConnection.RTCConfiguration(servers);
            config.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
            config.bundlePolicy=PeerConnection.BundlePolicy.MAXBUNDLE;
            pc=factory.createPeerConnection(config,this);
            if(pc==null)throw new IllegalStateException();
            if(send){
                pc.addTrack(mic,Collections.singletonList("stream"));
                if(camTrack!=null && (callee!=0 || a==null))pc.addTrack(camTrack,Collections.singletonList("stream"));
            }
        }
        void transmit(JSONObject data)throws Exception{
            if(other!=null)other.receive(data);
            else send("transmit-data",new JSONObject(map("participantId",peer,"participantType",type,"deviceIdx",device,"data",data,"capabilities",CAPS)));
        }
        void offer(){pc.createOffer(local(),new MediaConstraints());}
        Sdp local(){return new Sdp(){
            public void onCreateSuccess(SessionDescription desc){later(()->pc.setLocalDescription(new Sdp(){
                public void onSetSuccess(){later(()->{
                    transmit(new JSONObject().put("sdp",new JSONObject(map("type",desc.type.canonicalForm(),"sdp",desc.description))));
                    if(callee!=0)media("accept-call");
                });}
            },desc));}
        };}
        void receive(JSONObject data)throws Exception{
            JSONObject d=data.optJSONObject("sdp"),c=data.optJSONObject("candidate");
            if(d!=null && d.opt("sdp") instanceof String){
                String kind=d.optString("type");
                if(!"offer".equals(kind)&&!"answer".equals(kind))return;
                if("answer".equals(kind)&&pc.signalingState()!=PeerConnection.SignalingState.HAVE_LOCAL_OFFER)return;
                SessionDescription desc=new SessionDescription(SessionDescription.Type.fromCanonicalForm(d.getString("type")),d.getString("sdp"));
                pc.setRemoteDescription(new Sdp(){
                    public void onSetSuccess(){later(()->{
                        ready=true;
                        for(IceCandidate i:waiting)pc.addIceCandidate(i);
                        waiting.clear();
                        if(desc.type==SessionDescription.Type.OFFER)pc.createAnswer(local(),new MediaConstraints());
                    });}
                },desc);
            }
            if(c!=null && c.opt("candidate") instanceof String && c.optString("candidate").length()>0){
                IceCandidate candidate=new IceCandidate(c.optString("sdpMid","0"),c.optInt("sdpMLineIndex"),c.getString("candidate"));
                if(ready)pc.addIceCandidate(candidate);else waiting.add(candidate);
            }
        }
        public void onIceCandidate(IceCandidate c){later(()->transmit(new JSONObject().put("candidate",new JSONObject(map("candidate",c.sdp,"sdpMid",c.sdpMid,"sdpMLineIndex",c.sdpMLineIndex)))));}
        public void onIceConnectionChange(PeerConnection.IceConnectionState s){later(()->{
            if(s==PeerConnection.IceConnectionState.DISCONNECTED){
                main.postDelayed(()->{if(!ended&&pc.iceConnectionState()==PeerConnection.IceConnectionState.DISCONNECTED)fail("Связь потеряна");},9000);
            }
            if(s==PeerConnection.IceConnectionState.FAILED){fail("ICE: нет связи");return;}
            if(s==PeerConnection.IceConnectionState.CONNECTED || s==PeerConnection.IceConnectionState.COMPLETED){
                if(callee==0){
                    if(!connected)main.postDelayed(()->{if(!ended)pc.getStats(reports->{
                        long packets=0,frames=0;
                        for(StatsReport r:reports){
                            if(!"ssrc".equals(r.type))continue;
                            boolean isVideo=false;
                            for(StatsReport.Value v:r.values)if("mediaType".equals(v.name)&&"video".equals(v.value))isVideo=true;
                            for(StatsReport.Value v:r.values)
                                if("packetsReceived".equals(v.name))try{
                                    if(isVideo)frames+=Long.parseLong(v.value);else packets+=Long.parseLong(v.value);
                                }catch(Exception ignored){}
                        }
                        long count=packets,vc=frames;
                        later(()->{
                            if(this==b)videoPackets=vc;
                            if(this==a)left=count;else right=count;
                            if(left>=0 && right>=0){
                                connected=true;
                                status("Принято A: "+left+" · B: "+right+" пакетов"+(video?" · видео "+videoPackets:""));
                                if(video)main.postDelayed(()->fail("Проверка завершена"),30000);
                                else end();
                            }
                        });
                    },null);},3000);
                }else if(!connected){
                    connected=true;status("Канал установлен");poll();
                }
            }
        });}
        void poll(){
            main.postDelayed(()->{
                if(ended)return;
                pc.getStats(reports->{
                    long sent=0,received=0;
                    for(StatsReport r:reports){
                        if(!"ssrc".equals(r.type))continue;
                        boolean audio=false;
                        for(StatsReport.Value v:r.values)if("mediaType".equals(v.name)&&"audio".equals(v.value))audio=true;
                        if(!audio)continue;
                        for(StatsReport.Value v:r.values)try{
                            if("packetsReceived".equals(v.name))received+=Long.parseLong(v.value);
                            if("packetsSent".equals(v.name))sent+=Long.parseLong(v.value);
                        }catch(NumberFormatException ignored){}
                    }
                    String label="Аудиопакеты ↑ "+sent+"  ↓ "+received;
                    later(()->{status(label);poll();});
                },null);
            },2000);
        }
        public void onAddTrack(RtpReceiver receiver,MediaStream[] streams){
            MediaStreamTrack track=receiver.track();
            if(callee==0 && track instanceof AudioTrack)((AudioTrack)track).setVolume(0);
            if(track instanceof VideoTrack)later(()->{if(remote!=null)((VideoTrack)track).addSink(remote);});
        }
        public void onIceConnectionReceivingChange(boolean v){}
        public void onIceGatheringChange(PeerConnection.IceGatheringState s){}
        public void onIceCandidatesRemoved(IceCandidate[] c){}
        public void onSignalingChange(PeerConnection.SignalingState s){}
        public void onAddStream(MediaStream s){}
        public void onRemoveStream(MediaStream s){}
        public void onDataChannel(DataChannel d){}
        public void onRenegotiationNeeded(){}
    }
    void end(){
        if(ended)return;
        ui.stopMedia=null;ended=true;main.removeCallbacksAndMessages(null);
        if(socket!=null){try{send("hangup",new JSONObject().put("reason","HUNGUP"));}catch(Exception ignored){}socket.close();}
        if(preview!=null && camTrack!=null)camTrack.removeSink(preview);
        if(camera!=null){try{camera.stopCapture();}catch(Exception ignored){}camera.dispose();}
        if(a!=null)a.pc.dispose();
        if(b!=null)b.pc.dispose();
        if(mic!=null)mic.dispose();
        if(source!=null)source.dispose();
        if(camTrack!=null)camTrack.dispose();
        if(videoSource!=null)videoSource.dispose();
        if(helper!=null)helper.dispose();
        if(remote!=null)remote.release();
        if(preview!=null){preview.release();preview=null;}
        if(video)body.removeAllViews();
        if(video)body.addView(state);
        audio.setSpeakerphoneOn(oldSpeaker);audio.setMode(oldMode);
        if(live==this)live=null;
    }
}
