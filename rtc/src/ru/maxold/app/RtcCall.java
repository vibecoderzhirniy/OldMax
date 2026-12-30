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

public final class RtcCall extends CallSignal {
    /** Local theme preview. Does not open a socket, camera or microphone. */
    public static void preview(MainActivity ui){
        CallScreen screen=new CallScreen(ui,"OldMax","Предпросмотр звонка",0);
        screen.state.setText("Входящий аудиозвонок…");
        screen.action("handset","Отклонить",0xffd73b46,screen::dismiss);
        screen.action("handset","Принять",0xff188447,()->{
            screen.state.setText("01:24 · Пример");
            screen.controls.removeAllViews();
            Button mic=screen.action("mic","Микрофон",0,()->{});
            mic.setOnClickListener(v->{
                boolean on=!v.isSelected();v.setSelected(on);
                screen.style(mic,on?"mic-off":"mic",on?"Включить":"Микрофон",on?0xffb33541:0);
            });
            Button output=screen.action("speaker","Динамик",0,()->{});
            output.setOnClickListener(v->{
                boolean on=!v.isSelected();v.setSelected(on);
                screen.style(output,"speaker",on?"Телефон":"Динамик",on?Skin.accent:0);
            });
            screen.action("handset","Завершить",0xffd73b46,screen::dismiss);
        });
        screen.show();
    }
    public static void testIncoming(MainActivity ui){
        Toast.makeText(ui,"Через 5 секунд поступит тестовый вызов",Toast.LENGTH_SHORT).show();
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            if(ui.isFinishing()||active!=null||Incoming.pending!=null)return;
            try{new Incoming(ui).show(true);}catch(Exception e){Toast.makeText(ui,"Ошибка проверки",Toast.LENGTH_SHORT).show();}
        },5000);
    }
    public static void ring(MainActivity ui,String session,String vcp,long caller,String name,boolean video,boolean silent)throws Exception{
        new Incoming(ui,session,vcp,caller,name,video).show(silent);
    }
    public static void ringGroup(MainActivity ui,String session,String vcp,long caller,String name,boolean silent)throws Exception{
        Incoming call=new Incoming(ui,session,vcp,caller,name,false);
        call.group=true;call.groupSession=session;
        call.show(silent);
    }
    public static void joinInvite(MainActivity ui,String session,String vcp,long caller,String name)throws Exception{
        if(active!=null||Incoming.pending!=null)return;
        Incoming invitation=new Incoming(ui,session,vcp,caller,name,false);
        if(ui.chats!=null)ui.chats.forgetInvite(session);
        RtcCall call=new RtcCall(ui,-1,false);
        call.incoming=invitation;
        call.dialog.title.setText(name);call.dialog.mode.setText("Групповой звонок");
        active=call;call.dialog.show();call.main.post(()->call.guard(call::begin));
    }
    public static void join(MainActivity ui,String token,String name){
        if(active!=null||Incoming.pending!=null||!token.matches("[A-Za-z0-9_-]{1,512}"))return;
        RtcCall call=new RtcCall(ui,-1,false);
        call.joinToken=token;
        call.dialog.title.setText(name);
        if(!name.isEmpty())call.dialog.badge.setText(name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.getDefault()));
        call.dialog.mode.setText("Конференция MAX");
        active=call;call.dialog.show();
        call.main.post(()->call.guard(call::begin));
    }
    static PeerConnectionFactory factory;
    static EglBase egl;
    final AudioManager audio;
    final int oldMode;
    final boolean oldSpeaker;
    final TextView state;
    final CallScreen dialog;
    Button mute,speaker,display,flip,cameraKey;
    boolean muted;
    volatile boolean watching=true;
    long startedAt;
    volatile String presentation="";
    final Set<Long> knownMedia=new HashSet<>();
    final Map<Long,String> feeds=new LinkedHashMap<>();
    final Runnable timer=new Runnable(){
        public void run(){
            if(ended||!connected)return;
            long seconds=(SystemClock.elapsedRealtime()-startedAt)/1000;
            status(String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60)+(muted?"  ·  Микрофон выключен":""));
            main.postDelayed(this,1000);
        }
    };
    AudioSource source;
    AudioTrack mic;
    CameraVideoCapturer camera;
    VideoSource videoSource;
    VideoTrack camTrack;
    SurfaceTextureHelper helper;
    volatile SurfaceViewRenderer remote;
    SurfaceViewRenderer preview;
    Side a,b;
    boolean connected,serverMode;
    Object serverSession;
    boolean accepted;
    int serverRetries;
    long left=-1,right=-1;
    long videoPackets;

    public static void start(MainActivity ui,long id,boolean video){
        if(active!=null)return;
        RtcCall call=new RtcCall(ui,id,video);
        active=call;
        call.dialog.show();

        call.main.post(()->call.guard(call::begin));
    }
    RtcCall(MainActivity ui,long id,boolean video){
        super(ui,id,video);
        audio=(AudioManager)ui.getSystemService("audio");
        oldMode=audio.getMode();oldSpeaker=audio.isSpeakerphoneOn();
        String name=id==0?"Проверка WebRTC":id<0?"Конференция MAX":ui.chats==null?"MAX":ui.chats.person(id);
        dialog=new CallScreen(ui,name,video?"Видеозвонок":"Аудиозвонок",id);
        state=dialog.state;
        muted=id<0;
        if(id!=0){
            mute=dialog.action("mic","Микрофон",0,()->{
                if(mic==null||ended)return;
                muted=!muted;mic.setEnabled(!muted);updateMute();
                if(accepted)guard(()->media("change-media-settings"));
            });
            updateMute();
            speaker=dialog.action("speaker",video?"Телефон":"Динамик",video?Skin.accent:0,()->{
                boolean on=!audio.isSpeakerphoneOn();
                audio.setSpeakerphoneOn(on);
                dialog.style(speaker,"speaker",on?"Телефон":"Динамик",on?Skin.accent:0);
            });
            cameraKey=dialog.tool("camera","Камера",()->guard(this::toggleCamera));
            display=dialog.action("monitor","Видео",0,()->{
                watching=!watching;updateDisplay();
                if(a!=null)a.requestVideo();
            });
            display.setVisibility(8);
        }
        dialog.action("handset","Завершить",0xffd73b46,dialog::dismiss);
        ui.stopMedia=()->{end();dialog.dismiss();};
        dialog.setOnDismissListener(d->end());
    }
    void notice(String text){Toast.makeText(ui,text,Toast.LENGTH_LONG).show();}
    boolean sendingVideo(){return camTrack!=null&&camTrack.enabled();}
    void toggleCamera()throws Exception{
        if(!started||a==null){notice("Дождитесь подключения к звонку");return;}
        if(camTrack==null){
            openCamera();
            if(camTrack==null||ended)return;
            if(!a.sendCamera(camTrack)){
                closeCamera();notice("Нет свободной видеодорожки");return;
            }
        }else{
            a.sendCamera(null);
            closeCamera();
        }
        media("change-media-settings");
    }
    void closeCamera(){
        if(preview!=null&&camTrack!=null)camTrack.removeSink(preview);
        if(camera!=null){try{camera.stopCapture();}catch(Exception ignored){}camera.dispose();camera=null;}
        if(camTrack!=null){camTrack.dispose();camTrack=null;}
        if(videoSource!=null){videoSource.dispose();videoSource=null;}
        if(helper!=null){helper.dispose();helper=null;}
        if(preview!=null){dialog.stage.removeView(preview);preview.release();preview=null;}
        if(flip!=null){dialog.tools.removeView(flip);flip=null;}
        if(cameraKey!=null)dialog.toolLabel(cameraKey,"camera","Камера",0);
    }
    void updateMute(){
        dialog.style(mute,muted?"mic-off":"mic",muted?"Включить":"Микрофон",muted?0xffb33541:0);
    }
    void showRemote(boolean visible){
        if(remote==null)return;
        for(int i=0;i<dialog.stage.getChildCount();i++){
            android.view.View child=dialog.stage.getChildAt(i);
            if(child==preview){if(!visible)child.setVisibility(0);continue;}
            child.setVisibility((child==remote)==visible?0:8);
        }
        dialog.stage.setBackgroundColor(visible?0xff000000:0);
    }
    void updateDisplay(){
        showRemote(watching);
        if(display==null)return;
        dialog.style(display,"camera",watching?"Скрыть":"Смотреть",watching?Skin.accent:0);
        if(!watching){dialog.expand(false);if(a!=null)a.shown=null;}
        dialog.mode.setText(!watching?"Видео скрыто":"Видео собеседника");
    }
    static void trace(String line){android.util.Log.i("OldMaxTrace",line);}
    static void nativeEvent(String msg,Logging.Severity level,String tag){
        if(level==Logging.Severity.LS_VERBOSE||msg.contains("STUN ping"))return;
        // Never forward native messages: they may contain addresses, SDP or TURN credentials.
        for(String event:new String[]{"STUN binding error","Wrong username","Failed to authenticate","received ping","Received ping","Received STUN binding","Binding request","Binding response","Port will be pruned","Connection created","Received a TCP","TCP connection","Socket connect error","Socket closed","Failed to connect","Connection failed","Failed to send","Received binding","Ping response","ICE connection state","Changing connection state","Role conflict","Remote ICE mode","Changing writable","Connection deleted","Error response","TURN allocation","STUN response","STUN error","Incoming STUN","Unrecognized STUN","Received STUN error","Received STUN response","Received STUN ping","STUN request timed out","Port allocation failed","TCP connect failed","Connection refused","No route to host","Network is unreachable","Permission denied","DTLS handshake failed","DTLS handshake complete","Failed to set remote","Failed to create connection","Failed to parse candidate","Allocation failed","ICE role conflict","ICE failed","unreachable","unwritable","No matching connection","SSL_ERROR","STUN_ATTR_ERROR_CODE"}){
            if(msg.contains(event)){trace("native "+event);break;}
        }
    }
    void status(String msg){state.setText(msg);android.util.Log.i("OldMaxRTC",msg);}
    void begin()throws Exception{
        trace("begin "+(callee==0?"loopback":joinToken!=null?"link":callee<0?"group":"person"));
        if(factory==null){
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ui.getApplicationContext()).setInjectableLogger(RtcCall::nativeEvent,Logging.Severity.LS_INFO).createInitializationOptions());
            egl=EglBase.create();
            // Exynos MediaCodec can crash in nativeOnEncodedFrame during Camera1 switches.
            factory=PeerConnectionFactory.builder().setVideoEncoderFactory(new SoftwareVideoEncoderFactory())
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())).createPeerConnectionFactory();
        }
        audio.setMode(AudioManager.MODE_IN_COMMUNICATION);audio.setSpeakerphoneOn(video);
        source=factory.createAudioSource(new MediaConstraints());
        mic=factory.createAudioTrack("audio",source);
        mic.setEnabled(!muted);
        if(video)openCamera();
        if(ended)return;
        main.postDelayed(()->{if(!ended&&!connected&&!(joinToken!=null&&started&&peer==0&&!serverMode))fail("Нет соединения");},callee==0?15000:78000);
        if(callee==0){
            status(video?"Проверка видео…":"Проверка аудиоканала…");
            a=new Side(null,true);b=new Side(null,true);
            a.other=b;b.other=a;a.offer();return;
        }
        beginSignal();
    }
    void openCamera()throws Exception{
        FrameLayout stage=dialog.stage;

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
        camTrack=factory.createVideoTrack(self==0?"video":"u"+self+":sCAMERA",videoSource);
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

        camTrack.addSink(preview);
        if(cameraKey!=null)dialog.toolLabel(cameraKey,"camera","Выкл.",Skin.accent);
        if(names.length>1){
            flip=dialog.tool("camera","Сменить",()->{if(preview!=null&&preview.isEnabled())preview.performClick();});
            flip.setContentDescription("Сменить камеру");
            preview.setContentDescription("Сменить камеру");
            preview.setOnClickListener(v->guard(()->{
                final SurfaceViewRenderer tileView=preview;
                preview.setEnabled(false);
                camera.switchCamera(new CameraVideoCapturer.CameraSwitchHandler(){
                    public void onCameraSwitchDone(boolean nowFront){
                        later(()->{
                            if(preview!=tileView)return;
                            preview.setMirror(nowFront);

                            if(preview==tileView)preview.setEnabled(true);
                            android.util.Log.i("OldMaxRTC",nowFront?"Фронтальная камера":"Задняя камера");
                        });
                    }
                    public void onCameraSwitchError(String error){
                        later(()->{
                            if(preview==tileView)preview.setEnabled(true);
                            Toast.makeText(ui,"Не удалось переключить камеру",Toast.LENGTH_SHORT).show();
                        });
                    }
                });
            }));

        }
    }
    boolean microphone(){return mic.enabled();}
    void peerReady(JSONObject ice)throws Exception{
        a=new Side(ice,true);
        if(incoming!=null){status("Принимаю звонок…");acceptOnce();return;}
        if(joinToken!=null){
            acceptOnce();
            status(peer==0?"Ожидаю участников…":"Вхожу в конференцию…");
            if(peer!=0)waitForGroupOffer();
            return;
        }
        status("Вызов…");a.offer();
    }
    void waitForGroupOffer(){
        // MAX may have an offer queued before the joiner receives "connection".
        final Side side=a;
        main.postDelayed(()->{
            if(!ended&&!serverMode&&side==a&&!side.disposed&&peer!=0&&side.lastOffer==null&&!side.ready&&!side.negotiating)
                guard(side::offer);
        },1800);
    }
    void receive(JSONObject msg)throws Exception{
        super.receive(msg);
        if(ended)return;
        String event=msg.optString("notification");
        if("connection".equals(event)){
            JSONArray people=msg.getJSONObject("conversation").optJSONArray("participants");
            if(people==null)people=new JSONArray();
            for(int i=0;i<people.length();i++)participant(people.getJSONObject(i),false);
        }else if("participants-state-changed".equals(event)){
            JSONArray people=msg.optJSONArray("participants");
            if(people!=null)for(int i=0;i<people.length();i++)participant(people.getJSONObject(i),false);
        }else if("participant-state-changed".equals(event)||"media-settings-changed".equals(event)||"participant-joined".equals(event)
            ||"participant-added".equals(event)||"participant-left".equals(event)||"participant-removed".equals(event)){
            JSONObject person=msg.optJSONObject("participant");
            participant(person==null?msg:person,event.endsWith("left")||event.endsWith("removed"));
        }else return;
        selectFeed();
    }
    void selectFeed(){
        String selected="";
        for(String feed:feeds.values()){
            if(selected.isEmpty())selected=feed;
        }
        if(!selected.equals(presentation)){
            trace("feed "+(selected.isEmpty()?"none":"camera"));
            presentation=selected;
            if(a!=null){a.shown=null;a.requestVideo();}
            if(display!=null&&!selected.isEmpty()){display.setVisibility(0);updateDisplay();}
            if(selected.isEmpty()&&display!=null){
                dialog.expand(false);
                if(remote!=null){remote.clearImage();showRemote(false);}
                display.setVisibility(8);dialog.mode.setText("Аудиозвонок");
                if(a!=null)a.shown=null;
            }
        }
    }
    void participant(JSONObject person,boolean left){
        long id=CallLayout.userId(person.opt("participantId"));
        if(id==0)id=CallLayout.userId(person.opt("id"));
        if(id==0||id==self)return;
        if(left){knownMedia.add(id);feeds.remove(id);return;}
        if(joinToken!=null&&!serverMode&&peer==0&&a!=null){
            peer=id;device=person.optInt("deviceIdx",0);type=person.optString("participantType","USER");waitForGroupOffer();
        }
        JSONObject settings=person.optJSONObject("mediaSettings");
        if(settings==null)return;
        String key="u"+id;
        if(!settings.has("isVideoEnabled"))return;
        knownMedia.add(id);
        if(settings.optBoolean("isVideoEnabled"))feeds.put(id,key+":sCAMERA");
        else feeds.remove(id);
    }
    void peerData(JSONObject payload)throws Exception{if(!serverMode&&a!=null)a.receive(payload);}
    private void acceptOnce()throws Exception{
        if(!accepted){media("accept-call");accepted=true;}
    }
    void topologyChanged(JSONObject ice)throws Exception{
        if(serverMode)return;
        serverMode=true;connected=false;
        if(a!=null){Side previous=a;a=null;previous.dispose();}
        a=new Side(ice,true);
        a.openServerChannels();
        status("Подключаюсь к серверу звонков…");
        acceptOnce();
        send("allocate-consumer",new JSONObject().put("capabilities",new JSONObject(map(
            "maxH264Decoders",1,"producerNotificationDataChannelVersion",7,"producerCommandDataChannelVersion",2,
            "audioMix",true,"consumerUpdate",true,"onDemandTracks",true,"singleSession",true,"unifiedPlan",true,
            "red",true,"videoTracksCount",1,"csrcAccessible",true))));
    }
    void producerUpdated(JSONObject msg)throws Exception{
        if(!serverMode)topologyChanged(iceParams);
        Object session=msg.opt("sessionId");
        if(serverSession!=null&&session!=null&&!JSONObject.NULL.equals(session)&&!serverSession.equals(session)){
            Side previous=a;a=null;previous.dispose();connected=false;
            a=new Side(iceParams,true);a.openServerChannels();
        }
        if(session!=null&&!JSONObject.NULL.equals(session))serverSession=session;
        Object desc=msg.opt("description");
        if(!(desc instanceof JSONObject)&&!(desc instanceof String))return;
        String sdp=desc instanceof JSONObject?((JSONObject)desc).optString("sdp",((JSONObject)desc).optString("description")):String.valueOf(desc);
        if(sdp.isEmpty())return;
        trace("offer lite="+sdp.contains("a=ice-lite")+" setup="+(sdp.contains("a=setup:actpass")?"actpass":sdp.contains("a=setup:active")?"active":"passive")+" session="+(session==null?"none":session.getClass().getSimpleName()));
        a.serverOffer=sdp;
        a.receive(new JSONObject().put("sdp",new JSONObject(map("type","offer","sdp",sdp))));
    }
    abstract class Sdp implements SdpObserver{
        public void onCreateFailure(String s){
            String reason=s==null?"":s.replaceAll("[0-9]{2,}","_").replaceAll("[^A-Za-z :_-]"," ");
            int cut=reason.indexOf("a:");
            if(cut>=0)reason=reason.substring(0,cut);
            android.util.Log.w("OldMaxRTC","SDP "+reason.substring(0,Math.min(96,reason.length())));
            later(()->fail("Не удалось согласовать параметры звонка"));
        }
        public void onSetFailure(String s){onCreateFailure(s);}
        public void onCreateSuccess(SessionDescription d){}
        public void onSetSuccess(){}
    }
    final class Viewer extends SurfaceViewRenderer{
        VideoFrame pending;
        boolean ready,closed;
        Viewer(){super(RtcCall.this.ui);}
        public synchronized void onFrame(VideoFrame frame){
            if(closed)return;
            if(ready){super.onFrame(frame);return;}
            dropPending();
            frame.retain();pending=frame;
        }
        public synchronized void surfaceCreated(android.view.SurfaceHolder holder){
            super.surfaceCreated(holder);ready=true;
            if(!closed&&pending!=null&&watching&&!ended){super.onFrame(pending);}
            dropPending();
        }
        public void surfaceDestroyed(android.view.SurfaceHolder holder){
            synchronized(this){ready=false;}
            super.surfaceDestroyed(holder);
        }
        synchronized void dropPending(){if(pending!=null){pending.release();pending=null;}}
        public void release(){
            synchronized(this){closed=true;dropPending();}
            super.release();
        }
    }
    final class Side implements PeerConnection.Observer{
        final PeerConnection pc;
        final List<IceCandidate> waiting=new ArrayList<>();
        boolean ready;
        String lastOffer;
        String answerRole,serverOffer;
        final List<DataChannel> channels=new ArrayList<>();
        volatile boolean disposed;
        void openServerChannels(){
            for(String label:new String[]{"producerCommand","producerNotification"}){
                DataChannel.Init init=new DataChannel.Init();init.ordered=true;init.maxRetransmitTimeMs=10000000;
                DataChannel channel=pc.createDataChannel(label,init);
                if(channel==null)continue;
                channels.add(channel);
                if(label.equals("producerCommand")){
                    command=channel;
                    channel.registerObserver(new DataChannel.Observer(){
                        public void onBufferedAmountChange(long n){}
                        public void onMessage(DataChannel.Buffer data){}
                        public void onStateChange(){later(()->{if(!disposed){trace("command "+command.state());requestVideo();}});}
                    });
                }else channel.registerObserver(new DataChannel.Observer(){
                    public void onBufferedAmountChange(long n){}
                    public void onStateChange(){}
                    public void onMessage(DataChannel.Buffer data){
                        if(disposed||!data.binary||data.data.remaining()<2||data.data.remaining()>8192
                                ||data.data.get(data.data.position())!=1)return;
                        byte[] packet=new byte[data.data.remaining()];
                        data.data.duplicate().get(packet);
                        later(()->{
                            if(disposed)return;
                            try{
                                for(String key:CallLayout.aliases(packet)){
                                    long id=CallLayout.userId(key);
                                    if(id==0||id==self||knownMedia.contains(id))continue;
                                    if(!feeds.containsKey(id))feeds.put(id,key);
                                }
                                selectFeed();
                            }catch(java.io.IOException malformed){/* Ignore unknown notification formats. */}
                        });
                    }
                });
            }
        }
        DataChannel command;
        int layoutSequence=1;
        int subscription;
        void requestVideo(){
            if(disposed||!serverMode)return;
            int request=++subscription;
            long time=SystemClock.elapsedRealtime();
            publish();
            if(!watching||presentation.isEmpty())return;
            for(int delay:new int[]{1200,4000,8500})main.postDelayed(()->{
                if(ended||disposed||request!=subscription||lastFrame>time)return;
                publish();
                if(delay==8500)notice("Нет кадров. Нажмите «Скрыть», затем «Смотреть», чтобы повторить");
            },delay);
        }
        void publish(){
            if(disposed||!serverMode||command==null||command.state()!=DataChannel.State.OPEN)return;
            try{
                trace("layout "+(watching&&!presentation.isEmpty()?"subscribe":"idle"));
                byte[] data=CallLayout.encode(layoutSequence++,watching?presentation:"");
                if(!command.send(new DataChannel.Buffer(java.nio.ByteBuffer.wrap(data),true)))
                    status("Не удалось запросить видео");
            }catch(java.io.IOException e){status("Ошибка запроса видео");}
        }
        void dispose(){
            disposed=true;
            for(Map.Entry<VideoTrack,VideoSink> entry:sinks.entrySet())entry.getKey().removeSink(entry.getValue());
            sinks.clear();shown=null;
            if(remote!=null){remote.clearImage();showRemote(false);dialog.expand(false);}
            for(DataChannel channel:channels){channel.unregisterObserver();channel.close();channel.dispose();}
            channels.clear();pc.dispose();
        }
        String outbound(String sdp){
            String camera=camTrack!=null?camTrack.id():cameraSender==null?null:cameraSender.id();
            return CallLayout.label(sdp,self,camera);
        }
        void sendServerAnswer()throws Exception{
            if(disposed||a!=this||!serverMode)return;
            SessionDescription answer=pc.getLocalDescription();
            if(answer==null)return;
            JSONArray ssrcs=new JSONArray();
            Set<String> seen=new LinkedHashSet<>();
            for(String line:serverOffer.split("\r?\n")){
                if(line.startsWith("a=ssrc:")){
                    String id=line.substring(7).split(" ")[0];
                    if(id.matches("[0-9]{1,10}")&&seen.add(id))ssrcs.put(id);
                }
            }
            trace("answer "+pc.iceGatheringState()+" candidates="+(answer.description.split("a=candidate:",-1).length-1)+" ssrcs="+ssrcs.length());
            JSONObject payload=new JSONObject().put("description",outbound(answer.description));
            if(ssrcs.length()>0)payload.put("ssrcs",ssrcs);
            if(serverSession!=null&&!JSONObject.NULL.equals(serverSession))payload.put("sessionId",serverSession);
            send("accept-producer",payload);
            media("change-media-settings");
            status("Подключаюсь к конференции…");requestVideo();
        }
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
            trace("ICE servers="+servers.size());
            config.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
            config.bundlePolicy=PeerConnection.BundlePolicy.MAXBUNDLE;
            config.continualGatheringPolicy=PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
            config.tcpCandidatePolicy=PeerConnection.TcpCandidatePolicy.ENABLED;
            pc=factory.createPeerConnection(config,this);
            if(pc==null)throw new IllegalStateException();
            if(send&&!serverMode){
                pc.addTrack(mic,Collections.singletonList("stream"));
                if(camTrack!=null&&(callee!=0||a==null))
                    cameraSender=pc.addTrack(camTrack,Collections.singletonList("stream"));
            }
        }
        RtpSender cameraSender;
        boolean offerPending,negotiating,receiveSlot;
        boolean sendCamera(VideoTrack track){
            if(disposed)return false;
        RtpSender sender=cameraSender;
            if(sender!=null){
                if(!sender.setTrack(track,false))return false;
            }else if(track!=null){
                if(serverMode)return false;
                sender=pc.addTrack(track,Collections.singletonList("stream"));
                if(sender==null)return false;
            cameraSender=sender;
                if(peer!=0&&(ready||negotiating))offer();
            }
            return true;
        }
        // A server offer may contain only one outgoing video slot. The remote
        // sendonly audio section is NOT the microphone slot.
        void addServerCandidates(String offer){
            String mid=null;
            Set<String> lines=new LinkedHashSet<>();
            for(String line:offer.split("\\r?\\n")){
                if(mid==null&&line.startsWith("a=mid:"))mid=line.substring(6);
                if(line.startsWith("a=candidate:"))lines.add(line.substring(2));
            }
            if(mid==null)return;
            for(String line:lines){
                boolean ok=pc.addIceCandidate(new IceCandidate(mid,0,line));
                trace("server candidate "+candidateKind(line)+" accepted="+ok);
            }
        }
        String candidateKind(String candidate){
            String lower=candidate.toLowerCase(Locale.US);
            return (lower.contains(" tcp ")?"tcp":"udp")+"/"+(lower.contains(" typ relay")?"relay":lower.contains(" typ srflx")?"srflx":"host")+
                (lower.split(" ").length>4&&lower.split(" ")[4].contains(":")?"/v6":"/v4");
        }
        void prepareSlots(String offer){
            addServerCandidates(offer);
            main.postDelayed(()->pairs(),3500);
            main.postDelayed(()->pairs(),9000);
        cameraSender=null;
            boolean microphoneAssigned=false;
            for(RtpTransceiver t:pc.getTransceivers()){
                boolean sound=t.getMediaType()==MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO;
                String direction=CallLayout.direction(offer,t.getMid(),sound?"audio":"video");
                if("recvonly".equals(direction)){
                    if(sound){
                        if(microphoneAssigned)continue;
                        microphoneAssigned=t.getSender().setTrack(mic,false);
                    }else if(cameraSender==null)cameraSender=t.getSender();
                    else continue;
                    t.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY);
                }else if("sendonly".equals(direction)){
                    t.setDirection(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY);
                }
            }
            trace("slots mic="+microphoneAssigned+" camera="+(cameraSender!=null));
            if(!microphoneAssigned)notice("Нет исходящей аудиодорожки");
            if(camTrack!=null&&!sendCamera(camTrack)){
                closeCamera();notice("Сервер не принял камеру");
            }
        }
        void transmit(JSONObject data)throws Exception{
            if(disposed||serverMode)return;
            if(other!=null)other.receive(data);
            else send("transmit-data",new JSONObject(map("participantId",peer,"participantType",type,"deviceIdx",device,"data",data,"capabilities",CAPS)));
        }
        void offer(){
            if(disposed||serverMode)return;
            if(negotiating||pc.signalingState()!=PeerConnection.SignalingState.STABLE){offerPending=true;return;}
            negotiating=true;offerPending=false;
            if(camTrack==null&&callee!=0&&!receiveSlot&&!ready){
                pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                    new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY));
                receiveSlot=true;
            }
            pc.createOffer(local(),new MediaConstraints());
        }
        Side thisSide(){return this;}
        Sdp local(){return new Sdp(){
            public void onCreateSuccess(SessionDescription generated){later(()->{
                if(disposed)return;
                if(generated.type==SessionDescription.Type.OFFER&&pc.signalingState()!=PeerConnection.SignalingState.STABLE){
                    negotiating=false;trace("remote offer took priority");return;
                }
                SessionDescription desc=generated;
                if(generated.type==SessionDescription.Type.ANSWER && answerRole!=null){
                    desc=new SessionDescription(generated.type,generated.description.replaceAll(
                        "(?m)^a=setup:(active|passive|actpass)(?=\\r?$)","a=setup:"+answerRole));
                }
                final SessionDescription applied=desc;
                pc.setLocalDescription(new Sdp(){
                    public void onSetSuccess(){later(()->{
                        if(disposed)return;
                        if(applied.type==SessionDescription.Type.ANSWER)negotiating=false;
                        if(serverMode){
                            String expected=serverOffer;
                            main.postDelayed(()->{if(!disposed&&expected.equals(serverOffer))guard(thisSide()::sendServerAnswer);},300);
                        }else{
                            transmit(new JSONObject().put("sdp",new JSONObject(map("type",applied.type.canonicalForm(),"sdp",outbound(applied.description)))));
                            if(callee!=0 && incoming==null)acceptOnce();
                            if(applied.type==SessionDescription.Type.ANSWER&&offerPending)offer();
                        }
                    });}
                },applied);
            });}
        };}
        void receive(JSONObject data)throws Exception{
            if(disposed)return;
            JSONObject d=data.optJSONObject("sdp"),c=data.optJSONObject("candidate");
            if(d!=null && d.opt("sdp") instanceof String){
                String kind=d.optString("type");
                if(!"offer".equals(kind)&&!"answer".equals(kind))return;
                if("answer".equals(kind)&&pc.signalingState()!=PeerConnection.SignalingState.HAVE_LOCAL_OFFER)return;
                String description=d.getString("sdp");
                if("offer".equals(kind)){
                    if(description.equals(lastOffer))return;
                    if(!serverMode&&pc.signalingState()==PeerConnection.SignalingState.HAVE_LOCAL_OFFER){
                        trace("skip colliding offer");return;
                    }
                    lastOffer=description;
                    // This WebRTC version requires actpass in the offer. Keep the
                    // opposite DTLS role in our answer when MAX fixes its own role.
                    answerRole=null;
                    StringBuilder legacy=new StringBuilder();
                    for(String line:description.split("\\r?\\n")){
                        if(line.equals("a=setup:active")||line.equals("a=setup:passive")){
                            answerRole=line.endsWith(":active")?"passive":"active";
                            line="a=setup:actpass";
                        }
                        legacy.append(line).append("\r\n");
                    }
                    description=legacy.toString();
                }
                SessionDescription desc=new SessionDescription(SessionDescription.Type.fromCanonicalForm(kind),description);
                pc.setRemoteDescription(new Sdp(){
                    public void onSetSuccess(){later(()->{
                        if(disposed)return;
                        ready=true;
                        if(serverMode&&desc.type==SessionDescription.Type.OFFER)prepareSlots(desc.description);
                        if(desc.type==SessionDescription.Type.ANSWER){
                            negotiating=false;
                            if(offerPending)offer();
                        }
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
        public void onIceCandidate(IceCandidate c){trace("local candidate "+candidateKind(c.sdp));later(()->transmit(new JSONObject().put("candidate",new JSONObject(map("candidate",c.sdp,"sdpMid",c.sdpMid,"sdpMLineIndex",c.sdpMLineIndex)))));}
        public void onIceConnectionChange(PeerConnection.IceConnectionState s){later(()->{
            if(disposed)return;
            trace("ICE "+s);
            if(s==PeerConnection.IceConnectionState.DISCONNECTED){
                main.postDelayed(()->{if(!ended&&!disposed&&pc.iceConnectionState()==PeerConnection.IceConnectionState.DISCONNECTED)fail("Связь потеряна");},9000);
            }
            if(s==PeerConnection.IceConnectionState.FAILED){
                if(serverMode&&serverRetries++<1){
                    connected=false;status("Переподключение к серверу…");
                    send("request-realloc",new JSONObject());
                    main.postDelayed(()->{if(!ended&&!disposed&&!connected)fail("Сервер конференции недоступен");},15000);
                }else fail("Медиасервер MAX не ответил");
                return;
            }
            if(s==PeerConnection.IceConnectionState.CONNECTED || s==PeerConnection.IceConnectionState.COMPLETED){
                if(callee!=0&&!connected)stats();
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
                    connected=true;
                    if(startedAt==0)startedAt=SystemClock.elapsedRealtime();
                    main.removeCallbacks(timer);timer.run();
                }
            }
        });}
        void pairs(){
            if(disposed||ended)return;
            pc.getStats(report->{
                int count=0;
                Map<String,RTCStats> all=report.getStatsMap();
                for(RTCStats r:all.values()){
                    if(!r.getType().equals("candidate-pair"))continue;
                    count++;
                    Map<String,Object> m=r.getMembers();
                    RTCStats local=all.get(m.get("localCandidateId")),remote=all.get(m.get("remoteCandidateId"));
                    trace("pair "+(local==null?"?":local.getMembers().get("candidateType"))+"/"+
                        (remote==null?"?":remote.getMembers().get("protocol"))+" "+m.get("state")+
                        " tx="+m.get("requestsSent")+" rx="+m.get("responsesReceived")+" incoming="+m.get("requestsReceived"));
                }
                if(count==0)trace("no pairs");
            });
        }
        void stats(){
            if(disposed||ended)return;
            pc.getStats(reports->{
                long rx=0,tx=0,ar=0,at=0,dec=0,enc=0,input=-1,output=-1;
                for(StatsReport r:reports){
                    if(!"ssrc".equals(r.type))continue;
                    boolean v=false;
                    for(StatsReport.Value x:r.values)if("mediaType".equals(x.name)&&"video".equals(x.value))v=true;
                    for(StatsReport.Value x:r.values){
                        try{
                            if("packetsReceived".equals(x.name)){if(v)rx+=Long.parseLong(x.value);else ar+=Long.parseLong(x.value);}
                            if("packetsSent".equals(x.name)){if(v)tx+=Long.parseLong(x.value);else at+=Long.parseLong(x.value);}
                            if("audioInputLevel".equals(x.name))input=Math.max(input,Long.parseLong(x.value));
                            if("audioOutputLevel".equals(x.name))output=Math.max(output,Long.parseLong(x.value));
                            if("framesDecoded".equals(x.name))dec+=Long.parseLong(x.value);
                            if("framesEncoded".equals(x.name))enc+=Long.parseLong(x.value);
                        }catch(NumberFormatException ignored){}
                    }
                }
                trace("RTP video rx="+rx+" tx="+tx+" decoded="+dec+" encoded="+enc+" audio rx="+ar+" tx="+at+" mic="+input+" play="+output);
            },null);
            main.postDelayed(this::stats,4000);
        }
        final Map<VideoTrack,VideoSink> sinks=new LinkedHashMap<>();
        volatile VideoTrack shown;
        volatile long lastFrame;
        void videoFrame(VideoTrack track,VideoFrame frame){
            if(disposed||ended||!watching)return;
            long now=SystemClock.elapsedRealtime();
            if(shown!=track){
                if(shown!=null&&now-lastFrame<2000)return;
                shown=track;
                lastFrame=now;
                frame.retain();
                ui.runOnUiThread(()->{
                    try{guard(()->showFrame(track,frame));}
                    finally{frame.release();}
                });
                return;
            }
            lastFrame=now;
            SurfaceViewRenderer target=remote;
            if(target!=null)target.onFrame(frame);
        }
        void showFrame(VideoTrack track,VideoFrame frame){
            if(disposed||shown!=track||!watching)return;
            if(remote==null){
                Viewer view=new Viewer();
                view.init(egl.getEglBaseContext(),new RendererCommon.RendererEvents(){
                    public void onFirstFrameRendered(){android.util.Log.i("OldMaxRTC","Получен видеокадр");}
                    public void onFrameResolutionChanged(int w,int h,int rotation){}
                });
                view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT);
                dialog.stage.addView(view,dialog.stage.getChildCount()-(preview==null?0:1),new FrameLayout.LayoutParams(-2,-2,android.view.Gravity.CENTER));
                view.setContentDescription("Развернуть или свернуть видео");
                view.setOnClickListener(v->{
                    boolean expand=dialog.controls.getVisibility()==0;
                    dialog.expand(expand);
                    if(preview!=null)preview.setVisibility(expand?8:0);
                });
                remote=view;
            }
            if(display!=null)display.setVisibility(0);
            if(!serverMode&&!presentation.startsWith("u"))presentation=":sCAMERA";
            updateDisplay();
            remote.onFrame(frame);
        }
        public void onAddTrack(RtpReceiver receiver,MediaStream[] streams){
            MediaStreamTrack track=receiver.track();
            if(callee==0 && track instanceof AudioTrack)((AudioTrack)track).setVolume(0);
            if(track instanceof VideoTrack)later(()->{
                VideoTrack stream=(VideoTrack)track;
                if(disposed||sinks.containsKey(stream))return;
                VideoSink sink=frame->videoFrame(stream,frame);
                sinks.put(stream,sink);stream.addSink(sink);
            });
        }
        public void onIceConnectionReceivingChange(boolean v){}
        public void onIceGatheringChange(PeerConnection.IceGatheringState s){trace("gather "+s);}
        public void onIceCandidatesRemoved(IceCandidate[] c){}
        public void onSignalingChange(PeerConnection.SignalingState s){}
        public void onAddStream(MediaStream s){}
        public void onRemoveStream(MediaStream s){}
        public void onDataChannel(DataChannel d){}
        public void onRenegotiationNeeded(){}
    }
    void end(){
        if(ended)return;
        trace("end");ui.stopMedia=null;ended=true;main.removeCallbacksAndMessages(null);
        closeSignal();
        if(a!=null)a.dispose();
        if(b!=null)b.dispose();
        closeCamera();
        if(mic!=null)mic.dispose();
        if(source!=null)source.dispose();
        if(remote!=null)remote.release();
        if(dialog.isShowing())dialog.finished();
        {audio.setSpeakerphoneOn(oldSpeaker);audio.setMode(oldMode);}

    }
}
