package ru.maxold.app;

import android.os.*;
import java.util.*;
import org.json.*;
import okhttp3.HttpUrl;
import static ru.maxold.app.MaxPacket.map;

/** MAX signaling shared by libwebrtc and the audio-only Gingerbread implementation. */
abstract class CallSignal implements okhttp3.internal.ws.CallSocket.Listener {
    static CallSignal active;
    boolean started;
    volatile boolean peerAccepted;
    JSONObject iceParams;
    volatile String peerState="waiting",producerReply="pending";
    abstract void status(String msg);
    abstract void end();
    abstract boolean microphone();
    boolean sendingVideo(){return video;}
    abstract void peerReady(JSONObject ice)throws Exception;
    abstract void peerData(JSONObject payload)throws Exception;
    void topologyChanged(JSONObject ice)throws Exception{fail("Для звонка нужен серверный режим SFU");}
    void producerUpdated(JSONObject msg)throws Exception{}
    Incoming incoming;
    final MainActivity ui;
    final long callee;
    String joinToken;
    final boolean video;
    final Handler main=new Handler(Looper.getMainLooper());
    volatile boolean ended;
    okhttp3.internal.ws.CallSocket socket;
    volatile MaxTls tls;
    long self,peer;
    int device,sequence;
    final Map<Integer,String> commands=new LinkedHashMap<>();
    String type="USER";
    static final String CAPS="3c02f";
    CallSignal(MainActivity ui,long id,boolean video){
        this.ui=ui;callee=id;this.video=video;
    }
    interface Work{void run() throws Exception;}
    void guard(Work w){
        if(ended)return;
        try{w.run();}catch(Throwable e){android.util.Log.e("OldMaxTrace",Errors.describe(e));fail("Ошибка "+e.getClass().getSimpleName());}
    }
    void later(Work w){main.post(()->guard(w));}
    void fail(String msg){if(ended)return;status(msg);end();}
    void beginSignal(){
        status("Подключаюсь к MAX…");
        if(incoming!=null){
            self=incoming.user;
            connect(incoming.target);
            return;
        }
        new Thread(()->{
            try{
                String params=new JSONObject(map("platform","ANDROID","sdkVersion","0.2.1.3","clientAppKey","CGPGAGLGDIHBABABA",
                    "deviceId",ui.getPreferences(0).getString("deviceId",""),"protocolVersion",5,"onlyAdminCanRecord",false,
                    "isWaitForAdminEnabled",false,"hexCapability",CAPS)).toString();
                MaxPacket client=ui.client();
                if(ended)return;
                Map<?,?> reply=joinToken!=null?
                    client.request(166,map("joinLink",joinToken,"internalParams",params,"isVideo",video)):
                    client.request(78,map("conversationId",UUID.randomUUID().toString(),"calleeIds",Collections.singletonList(callee),"internalParams",params,"isVideo",video));
                JSONObject data=endpointData(reply);
                later(()->{
                    JSONObject identity=data.optJSONObject("id");
                    self=identity==null?0:identity.optLong("internal");
                    String endpoint=data.getString("endpoint");
                    if(!endpoint.startsWith("wss://"))throw new IllegalArgumentException();
                    HttpUrl base=HttpUrl.parse("https://"+endpoint.substring(6));
                    if(base==null)throw new IllegalArgumentException();
                    if(self==0)self=CallLayout.userId(base.queryParameter("userId"));
                    if(self==0){fail("Не удалось определить участника конференции");return;}
                    HttpUrl.Builder url=base.newBuilder();
                    url.setQueryParameter("version","5").setQueryParameter("capabilities",CAPS).setQueryParameter("device","Android/"+Build.MODEL)
                        .setQueryParameter("platform","ANDROID").setQueryParameter("clientType","ONE_ME").setQueryParameter("appVersion","sdk-0.2.1.3")
                        .setQueryParameter("osVersion",String.valueOf(Build.VERSION.SDK_INT)).setQueryParameter("tgt","start");
                    connect(url.build());
                });
            }catch(Exception e){later(()->fail(e instanceof MaxPacket.MaxError?e.getMessage():"Не удалось начать звонок"));}
        }).start();
    }
    static JSONObject endpointData(Map<?,?> reply)throws JSONException{
        for(String key:new String[]{"internalParams","internalCallerParams"}){
            Object raw=reply.get(key);
            if(raw==null)continue;
            try{
                JSONObject data=raw instanceof Map?new JSONObject((Map)raw):new JSONObject(String.valueOf(raw));
                if(data.optString("endpoint").startsWith("wss://"))return data;
            }catch(JSONException bad){}
        }
        throw new JSONException("No call endpoint");
    }
    void connect(HttpUrl target){
                    socket=new okhttp3.internal.ws.CallSocket(this);

                    new Thread(()->{
                        try{
                            tls=new MaxTls(ui,target.host(),target.port(),true,true);
                            if(ended){release();return;}
                            socket.run(target,tls.in(),tls.out());
                        }catch(Exception e){
                            String detail=MaxTls.mediaError(e);
                            if(detail==null&&e instanceof org.bouncycastle.tls.TlsFatalAlert)
                                detail="TLS · "+((org.bouncycastle.tls.TlsFatalAlert)e).getAlertDescription();
                            failure(detail==null?e.getClass().getSimpleName():detail);
                        }
                    },"OldMaxWS").start();
    }
    void send(String cmd,JSONObject obj)throws Exception{
        android.util.Log.i("OldMaxTrace","send "+cmd);
        commands.put(++sequence,cmd);if(commands.size()>100)commands.remove(commands.keySet().iterator().next());
        if(!socket.send(obj.put("command",cmd).put("sequence",sequence).toString()))throw new java.io.IOException();
    }
    void media(String cmd)throws Exception{
        send(cmd,new JSONObject().put("mediaSettings",new JSONObject(map("isAudioEnabled",microphone(),"isVideoEnabled",sendingVideo(),"isAnimojiEnabled",false))));
    }
    public void message(String text){
        later(()->{
            if(text.trim().startsWith("{"))receive(new JSONObject(text));
        });
    }
    public void failure(String error){later(()->fail("WS 1000".equals(error)?(joinToken!=null&&peer==0?"Конференция закрыта. Попробуйте войти снова":"Звонок завершён"):"Сигнализация: "+error));}
    public void release(){MaxTls current=tls;if(current!=null)current.close();}
    void receive(JSONObject msg)throws Exception{
        String event=msg.optString("notification");
        String action=event.isEmpty()?commands.get(msg.optInt("sequence")):event;
        if(action!=null&&action.matches("[a-z-]{1,48}"))android.util.Log.i("OldMaxTrace","recv "+action+(msg.isNull("error")?"":" error"));
        if("accept-producer".equals(action)||"producer-updated".equals(event)||"allocate-consumer".equals(action)){
            StringBuilder keys=new StringBuilder();
            for(Iterator<String> it=msg.keys();it.hasNext();){
                String field=it.next();
                if(field.matches("[A-Za-z]{1,28}"))keys.append(field).append(" ");
            }
            android.util.Log.i("OldMaxTrace","signal fields "+keys);
        }
        if("accept-producer".equals(msg.optString("response"))&&(!msg.has("error")||msg.isNull("error")))producerReply="ok";
        if("connection".equals(event)&&!started){
            JSONObject conv=msg.getJSONObject("conversation");
            boolean server="SERVER".equals(conv.optString("topology"));
            JSONArray people=conv.optJSONArray("participants");
            if(people==null)people=new JSONArray();
            for(int i=0;i<people.length();i++){
                JSONObject p=people.getJSONObject(i);
                long identifier=CallLayout.userId(p.opt("id"));
                if(identifier==0||identifier==self)continue;
                peer=identifier;
                if(p.optJSONArray("responderTypes")!=null)type=p.getJSONArray("responderTypes").optString(0,"USER");
                if(p.optJSONArray("responderDeviceIdxs")!=null)device=p.getJSONArray("responderDeviceIdxs").optInt(0);
                break;
            }
            if(peer==0&&!server&&callee>=0){fail("Участник недоступен");return;}
            JSONObject ice=msg.optJSONObject("conversationParams");
            if(incoming!=null)ice=incoming.ice(ice);
            started=true;iceParams=ice;
            if(server)topologyChanged(ice);else peerReady(ice);
        }else if("transmitted-data".equals(event)&&started){
            JSONObject payload=msg.optJSONObject("data");
            if(payload!=null)peerData(payload);
        }
        else if("accepted-call".equals(event)){
            peerAccepted=true;peerState="accepted";
        }else if("participant-state-changed".equals(event)){
            JSONObject part=msg.optJSONObject("participant");
            if(part==null)part=msg;
            if(part.optLong("id",part.optLong("participantId",0))==peer){
                String state=part.optString("participantState","");
                if(state.length()>0&&state.matches("[A-Z_]{1,32}"))peerState=state;
            }
        }else if("topology-changed".equals(event)){
            if("SERVER".equals(msg.optString("topology")))topologyChanged(iceParams);
        }else if("producer-updated".equals(event)){
            producerUpdated(msg);
        }
        else if("hungup".equals(event)||"closed-conversation".equals(event))fail("Вызов завершён");
        else if(msg.has("error")&&!msg.isNull("error")){
            String command=commands.get(msg.optInt("sequence"));
            Object error=msg.opt("error");
            String code=error instanceof JSONObject?((JSONObject)error).optString("code",((JSONObject)error).optString("type","")):String.valueOf(error);
            if(!code.matches("[A-Za-z0-9_ .:-]{1,100}"))code="";
            if("switch-topology".equals(command))return;
            fail("MAX: "+command+" "+code);
        }
    }
    void closeSignal(){
        if(socket!=null){try{send("hangup",new JSONObject().put("reason","HUNGUP"));}catch(Exception ignored){}socket.close();}
        if(active==this)active=null;
    }
}
