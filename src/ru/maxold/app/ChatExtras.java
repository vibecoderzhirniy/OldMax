package ru.maxold.app;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import static ru.maxold.app.MaxPacket.map;

/** Actions scoped to one conversation, including results from external pickers. */
final class ChatExtras {
    final MainActivity ui;
    final Chats owner;
    final Map<?,?> chat;
    final Object id;
    String albumText="";
    final List<Uri> album = new ArrayList<>();
    ChatExtras(MainActivity ui, Chats owner, Map<?,?> chat) {
        this.ui=ui; this.owner=owner; this.chat=chat; id=chat.get("id");
    }
    boolean active() { return !ui.isFinishing() && ui.chats==owner && owner.extras==this; }
    void note(String s) { Toast.makeText(ui,s,Toast.LENGTH_LONG).show(); }
    static List<?> list(Object v) { return v instanceof List ? (List<?>)v : Collections.emptyList(); }
    static Map<?,?> obj(Object v) { return v instanceof Map ? (Map<?,?>)v : Collections.emptyMap(); }
    static String str(Object v) { return v instanceof String ? (String)v : ""; }
    static long num(Object v) { return ChatTools.number(v); }
    interface Job { Runnable work() throws Exception; }
    void async(Job job) {
        new Thread(()->{
            try {
                Runnable result=job.work();
                ui.runOnUiThread(()->{ if(active()) result.run(); });
            } catch(Exception e) {
                ui.runOnUiThread(()->{ if(active()) note("Ошибка: "+e.getMessage()); });
            }
        }).start();
    }
    LinearLayout box() {
        LinearLayout l=new LinearLayout(ui);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(Skin.BG);
        Skin.pad(l,6,8);
        return l;
    }
    ScrollView scroll(View v) { ScrollView s=new ScrollView(ui); s.addView(v); return s; }
    Button button(String text,Runnable action) {
        Button b=Skin.button(ui,text,Skin.GLASS,0xff5b8fc4,13);
        b.setOnClickListener(v->{ if(active())action.run(); });
        return b;
    }
    void confirm(String text,Runnable action) {
        Skin.dialog(ui).setTitle("Чат · "+owner.title(chat)).setMessage(text)
            .setPositiveButton("Продолжить",(d,i)->{ if(active())action.run(); })
            .setNegativeButton("Отмена",null).show();
    }
    void deliver(String text,List<?> parts,Map<String,Object> reply) throws Exception {
        Map<String,Object> msg=map("cid",-System.currentTimeMillis(),"text",text,"elements",
                Collections.emptyList(),"attaches",parts);
        if(reply!=null)msg.put("link",reply);
        for(int i=0;;i++){
            try {
                ui.client().request(64,map("chatId",id,"message",msg,"notify",true));
                break;
            } catch(MaxPacket.MaxError e) {
                if(i>=12 || !String.valueOf(e.getMessage()).matches("(?s).*not[.](ready|processed|found).*"))throw e;
                Thread.sleep(1500);
            }
        }
    }
    void send(String text,Map<?,?> part) {
        Map<String,Object> reply=owner.replyLink;
        async(()->{
            deliver(text,part==null?Collections.emptyList():Collections.singletonList(part),reply);
            return ()->owner.sent(reply);
        });
    }
    void choose(int i) {
        try {
            switch(i){
            case 3: new StickerPicker(this).open(); break;
            case 4:
                Intent camera=new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
                camera.putExtra(MediaStore.EXTRA_DURATION_LIMIT,60);
                camera.putExtra(MediaStore.EXTRA_SIZE_LIMIT,12000000L);
                camera.putExtra(MediaStore.EXTRA_VIDEO_QUALITY,0);
                pick(camera,80); break;
            case 5: albumText="";album.clear(); another(); break;
            case 6: pollForm(); break;
            case 7: contacts(); break;
            case 8: location(); break;
            case 9: confirm("Создать конференцию MAX? Для участия нужен совместимый клиент или браузер. Ссылка не отправится автоматически.",this::conference); break;
            case 10: pick(new Intent(Intent.ACTION_PICK,MediaStore.Video.Media.EXTERNAL_CONTENT_URI),82); break;
            }
        } catch(Exception e){ note("Нет подходящего приложения"); }
    }
    void pick(Intent intent,int code) {
        ui.startActivityForResult(intent,code);
        owner.picker=this;
    }
    void another(){
        try {pick(new Intent(Intent.ACTION_PICK,MediaStore.Images.Media.EXTERNAL_CONTENT_URI),81);}
        catch(Exception e){note("Галерея недоступна");}
    }
    void result(int code,Uri uri) {
        if(!active())return;
        if(code!=81) { if(uri!=null)previewVideo(uri,code==80); return; }
        if(uri!=null && !album.contains(uri))album.add(uri);
        if(album.isEmpty())return;
        EditText caption=new EditText(ui);
        caption.setHint("Подпись к альбому");caption.setText(albumText);
        AlertDialog.Builder b=Skin.dialog(ui).setTitle("Фото в альбоме: "+album.size()+" / 10")
            .setView(caption).setNegativeButton("Отмена",(d,i)->album.clear())
            .setPositiveButton("Отправить",(d,i)->{
                List<Uri> photos=new ArrayList<>(album);
                String text=caption.getText().toString();
                Map<String,Object> reply=owner.replyLink;
                note("Загружаю фото…");
                async(()->{
                    List<Object> parts=new ArrayList<>();
                    for(Uri image:photos)parts.add(map("_type","PHOTO","photoToken",owner.uploadPhoto(image)));
                    deliver(text,parts,reply);
                    return ()->{album.clear();owner.sent(reply);};
                });
            });
        if(album.size()<10)b.setNeutralButton("Ещё фото",(d,i)->{albumText=caption.getText().toString();another();});
        b.show();
    }
    void previewVideo(Uri uri,boolean circle) {
        VideoView player=new VideoView(ui);
        LinearLayout pane=box();
        pane.addView(player,new LinearLayout.LayoutParams(-1,Skin.dp(ui,148)));
        pane.addView(button("Смотреть / пауза",()->{if(player.isPlaying())player.pause();else player.start();}));
        AlertDialog.Builder b=Skin.dialog(ui).setTitle(circle?"Кружок · до 60 секунд":"Видео")
            .setView(scroll(pane)).setNegativeButton("Отмена",null);
        if(!circle)b.setNeutralButton("Кружком",(d,i)->uploadVideo(uri,true,player.getDuration()));
        if(circle)b.setNeutralButton("Как видео",(d,i)->uploadVideo(uri,false,player.getDuration()));
        b.setPositiveButton(circle?"Кружком":"Видео",(d,i)->uploadVideo(uri,circle,player.getDuration()));
        AlertDialog dialog=b.create();
        dialog.setOnDismissListener(d->player.stopPlayback());
        dialog.show();
        dialog.getButton(-1).setEnabled(false);
        player.setOnPreparedListener(mp->{dialog.getButton(-1).setEnabled(!circle || (mp.getDuration()>0 && mp.getDuration()<=60000));player.seekTo(1);});
        player.setOnErrorListener((mp,a,c)->{note("Не удалось открыть видео");dialog.dismiss();return true;});
        player.setVideoURI(uri);
    }
    void uploadVideo(Uri uri,boolean circle,int ms) {
        if(ms<=0 || (circle && ms>60000)){note("Проверьте длительность видео");return;}
        Map<String,Object> reply=owner.replyLink;
        note(circle?"Готовлю квадратное видео…":"Загружаю видео…");
        async(()->{
            File source=File.createTempFile("clip",".tmp",ui.getCacheDir());
            File file=source;
            try {
                try(InputStream in=ui.getContentResolver().openInputStream(uri); OutputStream out=new FileOutputStream(file)){
                    byte[] buf=new byte[16384];int n;
                    while((n=in.read(buf))>0){
                        if(file.length()+n>24000000)throw new IOException("Видео больше 24 МБ");
                        out.write(buf,0,n);
                    }
                }
                if(circle){
                    file=File.createTempFile("square",".mp4",ui.getCacheDir());
                    CircleEncoder.convert(ui,source,file);
                    if(!active())return ()->{};
                }
                List<?> slots=list(ui.client().request(82,circle?map("uploaderType",(byte)1,"type",(byte)1,"count",(byte)1):map("uploaderType",(byte)0,"type",(byte)0,"count",(byte)1)).get("info"));
                Map<?,?> slot=obj(slots.isEmpty()?null:slots.get(0));
                if(str(slot.get("token")).isEmpty() || file.length()==0)throw new IOException("Нет токена видео или файл пуст");
                long size=file.length();
                byte[] answer;
                try(InputStream in=new FileInputStream(file)){
                    answer=Raw.stream(ui,str(slot.get("url")),"application/octet-stream",
                        "Content-Disposition: attachment; filename="+System.currentTimeMillis()+"\r\nContent-Range: bytes 0-"+(size-1)+"/"+size+"\r\n",in,size);
                }
                Map<String,Object> part=map("_type","VIDEO","token",slot.get("token"),"videoType",(byte)(circle?1:0),"duration",ms);
                if(circle)part.put("wave",new byte[80]);
                if(answer.length>0){
                    String body=new String(answer,"UTF-8");
                    if(body.contains("error_code")||body.contains("error_msg"))throw new IOException("MAX отклонил формат видео");
                }
                deliver("",Collections.singletonList(part),reply);
                return ()->owner.sent(reply);
            } catch(Exception failure){
                String cause=failure.getMessage();
                return ()->{
                    AlertDialog.Builder error=Skin.dialog(ui).setTitle("Видео не отправлено")
                        .setMessage(cause).setNegativeButton("Закрыть",null)
                        .setPositiveButton("К просмотру",(d,i)->previewVideo(uri,circle));
                    if(circle)error.setNeutralButton("Как видео",(d,i)->uploadVideo(uri,false,ms));
                    error.show();
                };
            } finally { if(file!=source)file.delete();source.delete(); }
        });
    }
    void contacts(){
        List<Long> ids=owner.contactIds();
        if(ids.isEmpty()){note("Нет загруженных личных чатов");return;}
        String[] labels=new String[ids.size()];
        for(int i=0;i<ids.size();i++)labels[i]=owner.person(ids.get(i));
        Skin.dialog(ui).setTitle("Контакт MAX").setItems(labels,(d,i)->
            confirm("Поделиться контактом "+labels[i]+"?",()->send("",map("_type","CONTACT","contactId",ids.get(i))))).show();
    }
    void location(){
        LinearLayout form=box();
        EditText lat=new EditText(ui),lon=new EditText(ui);
        for(EditText f:new EditText[]{lat,lon}){
            f.setHint(f==lat?"Широта":"Долгота");
            f.setInputType(0x3002);
            form.addView(f);
        }
        form.addView(button("Определить по GPS",()->locate(lat,lon)));
        AlertDialog dialog=Skin.dialog(ui).setTitle("Геопозиция").setView(scroll(form))
            .setPositiveButton("Отправить",null).setNegativeButton("Отмена",null).show();
        dialog.setOnDismissListener(d->stopGPS());
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                double a=Double.parseDouble(lat.getText().toString().replace(',','.'));
                double b=Double.parseDouble(lon.getText().toString().replace(',','.'));
                if(!(Math.abs(a)<=90 && Math.abs(b)<=180))throw new NumberFormatException();
                dialog.dismiss();
                confirm("Отправить точку "+a+", "+b+"?",()->send("",map("_type","LOCATION","latitude",a,"longitude",b,"zoom",15.0)));
            }catch(NumberFormatException e){note("Проверьте координаты");}
        });
    }
    android.location.LocationListener listener;
    android.location.LocationManager gps;
    void stopGPS(){
        if(listener!=null)try{gps.removeUpdates(listener);}catch(Exception ignored){}
        listener=null;
    }
    void locate(EditText a,EditText b){
        stopGPS();
        gps=(android.location.LocationManager)ui.getSystemService(Context.LOCATION_SERVICE);
        try{
            listener=new android.location.LocationListener(){
                public void onLocationChanged(android.location.Location l){
                    if(listener!=this)return;
                    stopGPS();
                    a.setText(String.valueOf(l.getLatitude()));b.setText(String.valueOf(l.getLongitude()));
                }
                public void onProviderDisabled(String p){}
                public void onProviderEnabled(String p){}
                public void onStatusChanged(String p,int s,android.os.Bundle data){}
            };
            String provider=gps.isProviderEnabled("gps")?"gps":"network";
            if(!gps.isProviderEnabled(provider))throw new IllegalStateException();
            gps.requestLocationUpdates(provider,0,0,listener);
            android.location.LocationListener request=listener;
            a.postDelayed(()->{if(listener==request){stopGPS();note("Координаты не получены");}},30000);
            note("Ищу координаты…");
        }catch(Exception e){stopGPS();note("Геопозиция недоступна. Введите координаты вручную");}
    }
    void pollForm(){
        LinearLayout form=box();
        EditText title=new EditText(ui),options=new EditText(ui);
        title.setHint("Вопрос");options.setHint("Каждый ответ с новой строки");options.setMinLines(3);
        form.addView(title);form.addView(options);
        CheckBox multi=new CheckBox(ui),again=new CheckBox(ui);
        multi.setText("Несколько вариантов");again.setText("Можно отозвать голос");
        for(CheckBox c:new CheckBox[]{multi,again}){c.setTextColor(Skin.INK);form.addView(c);}
        AlertDialog dialog=Skin.dialog(ui).setTitle("Опрос · видимые голоса").setView(scroll(form))
            .setPositiveButton("Создать",null).setNegativeButton("Отмена",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String question=title.getText().toString().trim();
            List<Object> answers=new ArrayList<>();
            for(String s:options.getText().toString().split("\n"))if(!s.trim().isEmpty())answers.add(map("text",s.trim()));
            if(question.isEmpty() || answers.size()<2 || answers.size()>10){note("Нужен вопрос и от 2 до 10 ответов");return;}
            dialog.dismiss();
            send("",map("_type","POLL","title",question,"answers",answers,"settings",(multi.isChecked()?2:0)|(again.isChecked()?4:0)));
        });
    }
    void render(LinearLayout bubble,Map<?,?> a,Object mid,int width){
        String kind=Attachments.type(a);
        if("POLL".equals(kind)){
            Button p=button("Опрос · "+str(a.get("title")),()->poll(a,mid));
            p.setMaxWidth(width);bubble.addView(p);return;
        }
        if("LOCATION".equals(kind)){
            Object x=a.get("latitude"),y=a.get("longitude");
            if(x instanceof Number && y instanceof Number)
                bubble.addView(button("На карте",()->open("geo:"+x+","+y+"?q="+x+","+y)));
            return;
        }
        int count=0;
        for(Object line:list(obj(a.get("keyboard")).get("buttons")))for(Object item:list(line)){
            if(count>=24)return;
            Map<?,?> b=obj(item);
            String label=str(b.get("text"));
            if(label.isEmpty())continue;
            Button key=button(label,()->press(a,b));
            key.setMaxWidth(width);bubble.addView(key);count++;
        }
        if(count==0)bubble.addView(Skin.text(ui,"Кнопки бота недоступны",12,Skin.FADED));
    }
    void poll(Map<?,?> a,Object mid){
        int settings=(int)num(a.get("settings"));
        boolean multiple=(settings&2)!=0,closed=(settings&8)!=0;
        ArrayList<Object> ids=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        List<?> results=list(obj(a.get("state")).get("result"));
        boolean voted=false;
        for(Object option:list(a.get("answers"))){
            Map<?,?> answer=obj(option);
            Object key=answer.get("answerId");if(key==null)continue;
            // Answer IDs are small integers, unlike the 64-bit message and poll IDs.
            long answerId=num(key);
            if(answerId<0 || answerId>Integer.MAX_VALUE)continue;
            if(answerId<=127)ids.add((byte)answerId);else ids.add((int)answerId);
            long votes=0;boolean mine=false;
            for(Object r:results)if(key.toString().equals(String.valueOf(obj(r).get("answerId")))){
                votes=num(obj(r).get("voteCount"));mine=(num(obj(r).get("options"))&1)!=0;break;
            }
            voted|=mine;
            labels.add((mine?"✓ ":"")+str(answer.get("text"))+" · "+votes);
        }
        AlertDialog.Builder b=Skin.dialog(ui).setTitle(str(a.get("title"))+(closed?" · завершён":""))
            .setNegativeButton("Закрыть",null);
        String[] rows=labels.toArray(new String[0]);
        List<Object> selected=new ArrayList<>();
        if(closed || voted || mid==null || a.get("pollId")==null || num(a.get("version"))>2){
            b.setItems(rows,null);
            if(!closed && voted && (settings&4)!=0 && mid!=null)b.setNeutralButton("Отозвать",(d,i)->vote(a,mid,selected));
        }else{
            if(multiple)b.setMultiChoiceItems(rows,null,(d,i,on)->{if(on)selected.add(ids.get(i));else selected.remove(ids.get(i));});
            else b.setSingleChoiceItems(rows,-1,(d,i)->{selected.clear();selected.add(ids.get(i));});
            b.setPositiveButton("Голосовать",(d,i)->{
                if(selected.isEmpty())note("Выберите ответ");else vote(a,mid,selected);
            });
        }
        b.show();
    }
    void vote(Map<?,?> a,Object mid,List<Object> selected){
        owner.run("Голосование обновлено",304,map("chatId",id,"messageId",num(mid),"pollId",num(a.get("pollId")),"answersIds",selected));
    }
    void open(String url){
        try{ui.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(Exception e){note("Нет приложения для этой ссылки");}
    }
    void press(Map<?,?> a,Map<?,?> b){
        String action=str(b.get("type")),url=str(b.get("url")),text=str(b.get("text"));
        if("LINK".equals(action) && (url.startsWith("https://")||url.startsWith("http://")))
            confirm("Открыть "+url+"?",()->open(url));
        else if("MESSAGE".equals(action))confirm("Отправить «"+text+"»?",()->send(text,null));
        else if("CALLBACK".equals(action) && a.get("callbackId")!=null)
            confirm("Передать боту выбор «"+text+"»?",()->{
                Map<String,Object> payload=map("callbackId",a.get("callbackId"),"type",action,"timestamp",System.currentTimeMillis());
                if(b.get("payload") instanceof String)payload.put("payload",b.get("payload"));
                owner.run("Выбор отправлен",118,payload);
            });
        else if("REQUEST_GEO_LOCATION".equals(action)||"REQUEST_LOCATION".equals(action))location();
        else if("REQUEST_CONTACT".equals(action))confirm("Передать боту свой контакт MAX?",()->send("",map("_type","CONTACT","contactId",owner.me)));
        else note("Эта кнопка пока не поддерживается");
    }
    void conference(){
        async(()->{
            String cid=UUID.randomUUID().toString();
            Map<?,?> res=ui.client().request(76,map("conversationId",cid));
            String link=str(res.get("joinLink"));
            if(link.isEmpty())link=str(ui.client().request(84,map("conversationId",
                res.get("conversationId")==null?cid:res.get("conversationId"))).get("joinLink"));
            String token=link.replaceFirst("^(https?://max[.]ru/)?joincall/","");
            if(!token.matches("[A-Za-z0-9_-]+"))throw new IOException("MAX не вернул ссылку");
            String url="https://max.ru/joincall/"+token;
            return ()->showConference(url,true);
        });
    }
    static boolean isConference(String url){
        return url!=null && url.matches("https://max[.]ru/joincall/[A-Za-z0-9_-]{1,512}");
    }
    void callMenu(){
        List<String> options=new ArrayList<>(Arrays.asList("Журнал этого чата","Создать конференцию","Ссылка или QR"));
        long peer=owner.peer(chat);
        try{
            Class.forName("ru.maxold.app.RtcCall",false,ui.getClassLoader());
            options.add("Проверить аудио на телефоне");
            options.add("Проверить видео на телефоне");
            if(peer>0 && "DIALOG".equals(chat.get("type"))){
                options.add("Аудиозвонок MAX · тест");
                options.add("Видеозвонок MAX · тест");
            }
        }catch(Throwable ignored){}
        Skin.dialog(ui).setTitle("Звонки MAX")
            .setItems(options.toArray(new String[0]),(d,i)->{
                if(i>=3){
                    confirm(i==3?"Проверить микрофон и WebRTC локально?":i==4?"Проверить камеру и микрофон локально без отправки?":(i==6?"Видеозвонок":"Аудиозвонок")+" контакту "+owner.title(chat)+"?",()->{
                        try{Class.forName("ru.maxold.app.RtcCall").getMethod("start",MainActivity.class,long.class,boolean.class)
                            .invoke(null,ui,i<=4?0L:peer,i==4||i==6);}
                        catch(Throwable e){note("WebRTC недоступен");}
                    });
                    return;
                }
                if(i==0)callHistory();
                else if(i==1)choose(9);
                else{
                    EditText input=new EditText(ui);
                    input.setHint("https://max.ru/joincall/…");
                    input.setSingleLine(true);
                    Skin.dialog(ui).setView(input).setNegativeButton("Отмена",null)
                        .setPositiveButton("Показать",(a,b)->showConference(input.getText().toString().trim(),false)).show();
                }
            }).show();
    }
    void showConference(String url,boolean canSend){
        if(!active())return;
        if(!isConference(url)){note("Нужна ссылка на конференцию MAX");return;}
        LinearLayout body=box();
        try{
            android.util.DisplayMetrics screen=ui.getResources().getDisplayMetrics();
            int side=Math.min(360,Math.min(screen.widthPixels-Skin.dp(ui,64),
                    Math.max(108,screen.heightPixels-Skin.dp(ui,225))));
            com.google.zxing.common.BitMatrix bits=new com.google.zxing.qrcode.QRCodeWriter().encode(
                url,com.google.zxing.BarcodeFormat.QR_CODE,side,side);
            side=bits.getWidth();
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.RGB_565);
            int[] line=new int[side];
            for(int y=0;y<side;y++){
                for(int x=0;x<side;x++)line[x]=bits.get(x,y)?0xff000000:0xffffffff;
                bitmap.setPixels(line,0,side,0,y,side,1);
            }
            ImageView image=new ImageView(ui);image.setImageBitmap(bitmap);
            body.addView(image,new LinearLayout.LayoutParams(-1,side));
        }catch(Exception e){note("QR-код недоступен");}
        body.addView(Skin.text(ui,"Для участия откройте ссылку в совместимом клиенте или отсканируйте код другим устройством.",13,Skin.INK));
        body.addView(button("Скопировать ссылку",()->{
            ((android.text.ClipboardManager)ui.getSystemService(Context.CLIPBOARD_SERVICE)).setText(url);
            note("Ссылка скопирована");
        }));
        AlertDialog.Builder b=Skin.dialog(ui).setTitle("Конференция MAX").setView(scroll(body))
            .setNeutralButton("Открыть",(d,i)->open(url)).setNegativeButton("Закрыть",null);
        if(canSend)b.setPositiveButton("В чат",(d,i)->confirm("Отправить приглашение?",()->send(url,null)));
        b.show();
    }
    static String duration(long ms){
        long seconds=ms/1000;
        if(seconds<=0)return "без ответа";
        return String.format(Locale.US,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }
    void callHistory(){
        async(()->{
            List<String> calls=new ArrayList<>();
            for(Object entry:list(ui.client().request(163,map("callHistorySync",0)).get("callHistoryItems"))){
                Map<?,?> c=obj(entry);
                if(!String.valueOf(id).equals(String.valueOf(c.get("chatId"))))continue;
                calls.add(new java.text.SimpleDateFormat("dd.MM HH:mm").format(new Date(num(c.get("time"))))+
                    " · "+(num(c.get("callerId"))==owner.me?"Исходящий":"Входящий")+" · "+("VIDEO".equals(c.get("callType"))?"Видео · ":"")+duration(num(c.get("durationMs"))));
            }
            return ()->{if(calls.isEmpty())note("Нет звонков в этом чате");
                else Skin.dialog(ui).setTitle("Звонки MAX").setItems(calls.toArray(new String[0]),null).show();};
        });
    }
}
