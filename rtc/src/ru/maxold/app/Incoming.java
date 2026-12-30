package ru.maxold.app;

import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Base64;
import android.widget.Toast;
import java.util.UUID;
import org.json.*;
import okhttp3.HttpUrl;
import okhttp3.internal.ws.CallSocket;

final class Incoming implements MainActivity.Invitation {
    static Incoming pending;
    static final int ID=137;
    final String key=UUID.randomUUID().toString();
    final MainActivity ui;
    final long caller,user;
    final String name,label;
    final boolean video;
    boolean group;
    String groupSession;
    final JSONObject data;
    final HttpUrl target;
    final Handler timer=new Handler(Looper.getMainLooper());
    final NotificationManager manager;
    Dialog dialog;

    Incoming(MainActivity ui){
        this.ui=ui;name="OldMax · проверка";label="Тестовый аудиозвонок";
        video=false;caller=user=0;target=null;data=null;
        manager=(NotificationManager)ui.getSystemService(Context.NOTIFICATION_SERVICE);
    }
    Incoming(MainActivity ui,String session,String vcp,long caller,String name,boolean video)throws Exception{
        this.ui=ui;this.caller=caller;this.name=name;
        manager=(NotificationManager)ui.getSystemService(Context.NOTIFICATION_SERVICE);
        int split=vcp.indexOf(':');
        if(split<1 || split>6 || vcp.length()>65536)throw new IllegalArgumentException();
        int size=Integer.parseInt(vcp.substring(0,split));
        if(size<=0||size>131072)throw new IllegalArgumentException();
        byte[] raw=MaxPacket.lz4(Base64.decode(vcp.substring(split+1),Base64.DEFAULT));
        if(raw.length!=size)throw new IllegalArgumentException();
        data=new JSONObject(new String(raw,"UTF-8"));
        this.video=video||data.optBoolean("iv");
        label=this.video?"Входящий видеозвонок":"Входящий аудиозвонок";
        String turn=data.optString("trnu","");
        user=turn.isEmpty()?0:Long.parseLong(turn.substring(turn.lastIndexOf(':')+1));
        String endpoint=data.getString("wse");
        if(!endpoint.startsWith("wss://"))throw new IllegalArgumentException();
        target=HttpUrl.parse("https://"+endpoint.substring(6)).newBuilder().query(null)
            .addQueryParameter("userId",String.valueOf(user)).addQueryParameter("entityType","USER")
            .addQueryParameter("conversationId",session).addQueryParameter("token",data.getString("tkn"))
            .addQueryParameter("version","5").addQueryParameter("capabilities",CallSignal.CAPS)
            .addQueryParameter("device","Android/"+Build.MODEL).addQueryParameter("platform","ANDROID")
            .addQueryParameter("clientType","ONE_ME").addQueryParameter("appVersion","sdk-0.2.1.3")
            .addQueryParameter("osVersion",String.valueOf(Build.VERSION.SDK_INT)).build();
    }
    JSONObject ice(JSONObject servers)throws JSONException{
        if(servers==null)servers=new JSONObject();
        String stun=data.optString("stne",""),turn=data.optString("trne","");
        if(!servers.has("stun")&&!stun.isEmpty())servers.put("stun",new JSONObject().put("urls",stun));
        if(!servers.has("turn")&&!turn.isEmpty()){
            JSONArray urls=new JSONArray();
            for(String url:turn.split(","))if(!url.trim().isEmpty())urls.put(url.trim());
            servers.put("turn",new JSONObject().put("urls",urls).put("username",data.optString("trnu",""))
                .put("credential",data.optString("trnp","")));
        }
        return servers;
    }
    PendingIntent open(boolean accept){
        Intent i=new Intent(ui,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(accept?"answerCall":"openCall",key);
        return PendingIntent.getActivity(ui,accept?138:137,i,PendingIntent.FLAG_CANCEL_CURRENT|0x04000000);
    }
    void show(boolean silent){
        if(CallSignal.active!=null||pending!=null){reject();return;}
        android.util.Log.i("OldMaxRTC","Входящий вызов");
        pending=this;ui.ringing=this;
        timer.postDelayed(this::clear,45000);
        if(ui.notifyOn()||target==null){
            Intent i=new Intent(ui,DeclineCall.class).putExtra("declineCall",key);
            PendingIntent reject=PendingIntent.getBroadcast(ui,139,i,PendingIntent.FLAG_CANCEL_CURRENT|0x04000000);
            if(Build.VERSION.SDK_INT>=16)Modern.notify(this,reject,silent);
            else{
                Notification n=new Notification(R.drawable.icon,label,System.currentTimeMillis());
                Notes.info(n,ui,name,label,open(false));n.flags|=Notification.FLAG_ONGOING_EVENT;
                if(!silent)n.defaults|=Notification.DEFAULT_SOUND;
                try{manager.notify(ID,n);}catch(RuntimeException ignored){}
            }
        }
        if(ui.foreground)resume(null);
    }
    private static class Modern {
        static void notify(Incoming call,PendingIntent reject,boolean silent){
            Notification.Builder b=new Notification.Builder(call.ui).setSmallIcon(R.drawable.icon)
                .setContentTitle(call.name).setContentText(call.label).setOngoing(true).setContentIntent(call.open(false))
                .setPriority(Notification.PRIORITY_MAX)
                .addAction(android.R.drawable.sym_action_call,"Принять",call.open(true))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Отклонить",reject);
            if(!silent)b.setDefaults(Notification.DEFAULT_SOUND);
            try{call.manager.notify(ID,b.build());}catch(RuntimeException ignored){}
        }
    }
    public void resume(Intent intent){
        if(pending!=this)return;
        if(intent!=null && key.equals(intent.getStringExtra("answerCall"))){
            intent.removeExtra("answerCall");decide(true);return;
        }
        if(dialog==null&&!ui.isFinishing()){
            if(CallSupport.available()){
                CallScreen window=new CallScreen(ui,name,group?"Групповой звонок":label,group?0:caller);
                window.state.setText(group?"Вход без микрофона и камеры":"Входящий вызов…");
                window.setCancelable(false);
                window.action("handset","Отклонить",0xffd73b46,()->decide(false));
                if(group)window.action("clock","Позже",0,this::clear);
                window.action("handset","Принять",0xff188447,()->decide(true));
                dialog=window;window.show();
                return;
            }
            dialog=Skin.dialog(ui).setTitle(name).setMessage(label)
                .setPositiveButton("Принять",(d,i)->decide(true))
                .setNegativeButton("Отклонить",(d,i)->decide(false)).setCancelable(false).show();
        }
    }
    public void clear(){
        if(pending!=this)return;
        pending=null;ui.ringing=null;timer.removeCallbacksAndMessages(null);
        manager.cancel(ID);
        if(dialog!=null)dialog.dismiss();
    }
    void decide(boolean accept){
        if(pending!=this)return;
        clear();
        if(group&&ui.chats!=null)ui.chats.forgetInvite(groupSession);
        if(target==null){
            if(accept){if(CallSupport.available())RtcCall.start(ui,0,false);else LegacyCall.start(ui,0,false);}
            else Toast.makeText(ui,"Тестовый вызов отклонён",Toast.LENGTH_SHORT).show();
            return;
        }
        android.util.Log.i("OldMaxRTC",accept?"Ответ":"Отказ");
        if(!accept||CallSignal.active!=null){reject();return;}
        if(!CallSupport.available()){LegacyCall.launch(ui,caller,this);return;}
        RtcCall call=new RtcCall(ui,group?-1:caller,!group&&video);
        if(group)call.dialog.mode.setText("Групповой звонок");
        call.incoming=this;call.dialog.title.setText(name);CallSignal.active=call;
        call.dialog.show();
        call.main.post(()->call.guard(call::begin));
    }
    void reject(){
        if(target==null)return;
        new Thread(()->{
            try{
                MaxTls tls=new MaxTls(ui,target.host(),target.port(),true,true);
                new Reject(tls).run();
            }catch(Exception e){failed();}
        },"DeclineMAX").start();
    }
    void failed(){ui.runOnUiThread(()->Toast.makeText(ui,"Не удалось передать отказ в MAX",Toast.LENGTH_SHORT).show());}
    final class Reject implements CallSocket.Listener{
        final MaxTls tls;
        final CallSocket ws=new CallSocket(this);
        volatile boolean sent;
        Reject(MaxTls tls){this.tls=tls;}
        void run(){
            try{ws.run(target,tls.in(),tls.out());}
            catch(Exception e){if(!sent)failed();}
            finally{ws.close();}
        }
        public void message(String text){
            try{
                if("connection".equals(new JSONObject(text).optString("notification"))){
                    sent=ws.send(new JSONObject().put("command","hangup").put("reason","REJECTED").put("sequence",1).toString());
                    ws.close();
                }
            }catch(JSONException ignored){}
        }
        public void release(){tls.close();}
        public void failure(String error){failed();}
    }
}
