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
            case 4: if(CircleEncoder.available(ui))new CircleUi.Recorder(this).show();else systemCircle();break;
            case 11: Micro.tools(ui); break;
            case 5: albumText="";album.clear(); new AlbumPicker(this).open(); break;
            case 6: pollForm(); break;
            case 7: contacts(); break;
            case 8: location(); break;
            case 9: confirm("Создать конференцию MAX? Ссылка останется у вас, пока вы сами не отправите её в чат.",this::conference); break;
            case 10: pick(new Intent(Intent.ACTION_PICK,MediaStore.Video.Media.EXTERNAL_CONTENT_URI),82); break;
            }
        } catch(Exception e){ note("Нет подходящего приложения"); }
    }
    void systemCircle() {
        try {
            Intent camera=new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            camera.putExtra(MediaStore.EXTRA_DURATION_LIMIT,60);
            camera.putExtra(MediaStore.EXTRA_SIZE_LIMIT,12000000L);
            camera.putExtra(MediaStore.EXTRA_VIDEO_QUALITY,0);
            pick(camera,80);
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
        if(code!=81) { if(uri!=null)previewVideo(uri,code==80 && CircleEncoder.available(ui)); return; }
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
        if(album.size()<10)b.setNeutralButton("Ещё фото",(d,i)->{albumText=caption.getText().toString();new AlbumPicker(this).open();});
        b.show();
    }
    void previewVideo(Uri uri,boolean circle) {
        VideoView player=new VideoView(ui);
        LinearLayout pane=box();
        pane.addView(player,new LinearLayout.LayoutParams(-1,Skin.dp(ui,148)));
        pane.addView(button("Смотреть / пауза",()->{if(player.isPlaying())player.pause();else player.start();}));
        AlertDialog.Builder b=Skin.dialog(ui).setTitle(circle?"Кружок · до 60 секунд":"Видео")
            .setView(scroll(pane)).setNegativeButton("Отмена",null);
        if(!circle&&CircleEncoder.available(ui))b.setNeutralButton("Кружком",(d,i)->uploadVideo(uri,true,player.getDuration()));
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
        for(CheckBox c:new CheckBox[]{multi,again}){Flat.checkbox(c);c.setTextColor(Skin.INK);form.addView(c);}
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
    private static final java.util.regex.Pattern CONFERENCE=java.util.regex.Pattern.compile(
        "(?:^|[\\s(«])((?:https://max[.]ru/joincall/)[A-Za-z0-9_-]{1,512})(?=$|[\\s)»,!]|[.](?:$|\\s))");
    static String findConference(String text){
        if(text==null||!text.contains("max.ru/joincall/"))return null;
        java.util.regex.Matcher m=CONFERENCE.matcher(text);
        return m.find()?m.group(1):null;
    }
    boolean rtc(){
        if(!CallSupport.available())return false;
        try{Class.forName("ru.maxold.app.RtcCall",false,ui.getClassLoader());return true;}
        catch(Throwable missing){return false;}
    }
    void callMenu(){
        List<String> options=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        boolean old=android.os.Build.VERSION.SDK_INT<11;
        boolean modern=rtc(),legacy=CallSupport.legacy(ui);
        long peer=owner.peer(chat);
        if(modern&&peer>0&&"DIALOG".equals(chat.get("type"))){
            options.add("Аудиозвонок");actions.add(()->startCall(peer,false));
            options.add("Видеозвонок");actions.add(()->startCall(peer,true));
        }
        if(modern&&num(id)!=0&&"CHAT".equals(chat.get("type"))){
            options.add("Войти в звонок группы");actions.add(this::groupCall);
        }
        if(modern){options.add("Войти по ссылке");actions.add(()->promptConference(ui));}
        options.add("Показать QR по ссылке");
        actions.add(()->{
            EditText input=new EditText(ui);input.setHint("https://max.ru/joincall/…");input.setSingleLine(true);
            Skin.dialog(ui).setTitle("Ссылка на звонок MAX").setView(input).setNegativeButton("Отмена",null)
                .setPositiveButton("Далее",(a,b)->showConference(input.getText().toString().trim(),false)).show();
        });
        options.add("Создать конференцию");actions.add(()->choose(9));
        options.add("Журнал этого чата");actions.add(this::callHistory);
        if(legacy||modern){
            options.add("Проверить аудио на телефоне");actions.add(()->startCall(0,false));
            if(modern){
                options.add("Проверить видео на телефоне");actions.add(()->startCall(0,true));
            }else{
                options.add("Проверить связь с MAX");actions.add(()->async(()->{
                    MaxTls test=new MaxTls(ui,"videowebrtc.okcdn.ru",443,true,true);test.close();
                    return ()->note("Сервер звонков MAX доступен");
                }));
                if(!old&&peer>0&&"DIALOG".equals(chat.get("type"))){
                    options.add("Аудиозвонок MAX · тест");actions.add(()->startCall(peer,false));
                }
            }
            if(!old){
                options.add("Проверить входящий звонок");actions.add(()->{
                    try{Class.forName(CallSupport.engine()).getMethod("testIncoming",MainActivity.class).invoke(null,ui);}
                    catch(Throwable e){note("Тест недоступен");}
                });
            }
        }
        Skin.dialog(ui).setTitle(old?"На Android 2.3 звонки пока не работают":"Звонки MAX")
            .setItems(options.toArray(new String[0]),(d,i)->actions.get(i).run()).show();
    }
    void startCall(long peer,boolean video){
        String title=peer==0?(video?"Проверить камеру и микрофон без отправки?":"Проверить микрофон без отправки?"):
            (video?"Видеозвонок":"Аудиозвонок")+" контакту "+owner.person(peer)+"?";
        confirm(title,()->{
            try{Class.forName(CallSupport.engine()).getMethod("start",MainActivity.class,long.class,boolean.class)
                .invoke(null,ui,peer,video);}
            catch(Throwable e){note("Модуль звонков недоступен");}
        });
    }
    static void enter(MainActivity ui,String url,String name){
        if(!isConference(url))return;
        if(!CallSupport.available()){
            Skin.dialog(ui).setTitle("Конференция MAX").setMessage("Для звонков нужен Android 4.1 или новее с модулем WebRTC.")
                .setPositiveButton("Закрыть",null).show();return;
        }
        Skin.dialog(ui).setTitle(name).setMessage(CONFERENCE_WARNING+"Войти в звонок с выключенными микрофоном и камерой?")
            .setNegativeButton("Отмена",null).setPositiveButton("Войти",(d,i)->{
                try{Class.forName("ru.maxold.app.RtcCall").getMethod("join",MainActivity.class,String.class,String.class)
                    .invoke(null,ui,url.substring(url.lastIndexOf('/')+1),name);}
                catch(Throwable e){Toast.makeText(ui,"Не удалось открыть конференцию",Toast.LENGTH_LONG).show();}
            }).show();
    }
    void join(String url,String name){if(active())enter(ui,url,name);}
    static String normalizeConference(String text){
        if(text==null)return null;
        text=text.trim();
        if(text.startsWith("max.ru/joincall/"))text="https://"+text;
        if(text.endsWith("/"))text=text.substring(0,text.length()-1);
        return isConference(text)?text:findConference(text);
    }
    static void promptConference(MainActivity ui){
        EditText field=new EditText(ui);field.setSingleLine(true);field.setHint("https://max.ru/joincall/…");
        field.setTextColor(Skin.INK);field.setHintTextColor(Skin.FADED);
        AlertDialog form=Skin.dialog(ui).setTitle("Войти в звонок по ссылке").setView(field)
            .setPositiveButton("Далее",null).setNegativeButton("Отмена",null).show();
        form.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String url=normalizeConference(field.getText().toString());
            if(url==null){field.setError("Нужна ссылка max.ru/joincall/…");return;}
            form.dismiss();enter(ui,url,"Конференция MAX");
        });
    }
    static final String[] CALL_FIELDS={"videoConversation","activeCall","videoChat","videoConference","callInfo","activeVideoChat"};
    static boolean live(Map<?,?> call){
        return !Boolean.TRUE.equals(call.get("ended"))&&num(call.get("endTime"))<=0&&str(call.get("hangupType")).isEmpty();
    }
    static boolean hasCall(Map<?,?> chat){
        for(String field:CALL_FIELDS){
            Map<?,?> call=obj(chat.get(field));
            if(live(call)&&(activeLink(call)!=null||!str(call.get("conversationId")).isEmpty()))return true;
        }
        return false;
    }
    static String activeLink(Map<?,?> call){
        return live(call)?savedLink(call):null;
    }
    // A conference URL in call history can be reused after an individual participant left.
    static String savedLink(Map<?,?> call){
        String link=str(call.get("joinLink"));
        if(link.matches("[A-Za-z0-9_-]{1,512}"))link="joincall/"+link;
        if(link.startsWith("joincall/"))link="https://max.ru/"+link;
        return normalizeConference(link);
    }
    static String attachmentLink(Map<?,?> attach){
        String kind=Attachments.type(attach);
        if("CALL".equals(kind))return savedLink(attach);
        return "SHARE".equals(kind)?normalizeConference(str(attach.get("url"))):null;
    }
    void joinInvite(Chats.GroupInvite call){
        confirm(CONFERENCE_WARNING+"Войти в звонок группы с выключенными микрофоном и камерой?",()->{
            if(owner.invite(num(id))!=call){note("Приглашение устарело");return;}
            try{Class.forName("ru.maxold.app.RtcCall").getMethod("joinInvite",MainActivity.class,String.class,String.class,long.class,String.class)
                .invoke(null,ui,call.session,call.vcp,call.caller,owner.title(chat));}
            catch(Throwable e){note("Приглашение недоступно");}
        });
    }
    static long onlyPeer(Map<?,?> group,long me){
        if(!"CHAT".equals(group.get("type"))||num(group.get("participantsCount"))!=2)return 0;
        Map<?,?> members=obj(group.get("participants"));
        if(members.size()!=2)return 0;
        boolean present=false;long other=0;
        for(Object key:members.keySet()){
            long member=num(key);
            if(member==me)present=true;else other=member;
        }
        return present&&other>0?other:0;
    }
    static final String CONFERENCE_WARNING="Конференции в разработке. Звук через медиасервер MAX пока не работает.\n\n";
    void groupCall(){
        long other=onlyPeer(chat,owner.me);
        if(other==0){openConference();return;}
        Skin.dialog(ui).setTitle(owner.title(chat)).setItems(new String[]{
            "Позвонить напрямую · "+owner.person(other),"Конференция · в разработке"
        },(d,i)->{if(i==0)startCall(other,false);else openConference();}).show();
    }
    void openConference(){
        Chats.GroupInvite call=owner.invite(num(id));
        if(call!=null){joinInvite(call);return;}
        note("Проверяю активный звонок группы…");
        async(()->{
            List<?> chats;
            try{chats=list(ui.client().request(48,map("chatIds",Collections.singletonList(id))).get("chats"));}
            catch(MaxPacket.MaxError unsupported){chats=Collections.singletonList(chat);}
            if(chats.isEmpty())chats=Collections.singletonList(chat);
            for(Object item:chats){
                Map<?,?> fresh=obj(item);
                if(num(id)!=num(fresh.get("id")))continue;
                for(String field:CALL_FIELDS){
                    Map<?,?> info=obj(fresh.get(field));
                    String url=activeLink(info);
                    if(url!=null){
                        android.util.Log.i("OldMaxTrace","group room found, participants="+list(info.get("previewParticipantIds")).size());
                        return ()->{owner.updateGroupBanner(fresh);join(url,owner.title(chat));};
                    }
                    String session=str(info.get("conversationId"));
                    if(!session.isEmpty()&&live(info)){
                        return ()->confirm("Получить ссылку для входа в текущий звонок? В чат она не отправится.",()->async(()->{
                            String link=activeLink(ui.client().request(84,map("conversationId",session)));
                            return ()->{if(link==null)note("MAX не выдал ссылку на звонок");else join(link,owner.title(chat));};
                        }));
                    }
                }
            }
            // Only offer recent links from this group, never automatically join a posted link.
            Map<?,?> history=ui.client().request(49,map("chatId",id,"from",System.currentTimeMillis(),
                "forward",0,"backward",50,"getMessages",true));
            Map<String,Long> links=new LinkedHashMap<>();
            for(Object entry:list(history.get("messages"))){
                Map<?,?> message=obj(entry);
                String url=normalizeConference(str(message.get("text")));
                for(Object item:list(message.get("attaches"))){
                    Map<?,?> attach=obj(item);
                    String attached=attachmentLink(attach);
                    if(attached!=null)url=attached;
                }
                if(url!=null&&(!links.containsKey(url)||links.get(url)<num(message.get("time"))))links.put(url,num(message.get("time")));
            }
            return ()->{
                Chats.GroupInvite latest=owner.invite(num(id));
                if(latest!=null)joinInvite(latest);
                else if(!links.isEmpty()){
                    List<String> urls=new ArrayList<>(links.keySet());
                    Collections.sort(urls,(a,b)->links.get(b).compareTo(links.get(a)));
                    String[] labels=new String[urls.size()];
                    for(int i=0;i<urls.size();i++)labels[i]="Приглашение · "+DisplayTime.format("dd.MM HH:mm").format(new Date(links.get(urls.get(i))));
                    Skin.dialog(ui).setTitle("Ссылки из последних сообщений").setItems(labels,(d,i)->join(urls.get(i),owner.title(chat))).show();
                }else Skin.dialog(ui).setTitle("Звонок группы")
                    .setMessage("Нет активного приглашения. Когда поступит групповой вызов, его можно принять здесь без ссылки.")
                    .setPositiveButton("Ввести ссылку",(d,i)->promptConference(ui)).setNegativeButton("Закрыть",null).show();
            };
        });
    }
    void showConference(String url,boolean canSend){
        if(!active())return;
        if(!isConference(url)){note("Нужна ссылка на конференцию MAX");return;}
        LinearLayout body=box();
        if(rtc())body.addView(button("Войти в OldMax",()->join(url,"Конференция MAX")));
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
        body.addView(Skin.text(ui,"Можно открыть ссылку в другом приложении или отсканировать код.",13,Skin.INK));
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
                calls.add(DisplayTime.format("dd.MM HH:mm").format(new Date(num(c.get("time"))))+
                    " · "+(num(c.get("callerId"))==owner.me?"Исходящий":"Входящий")+" · "+("VIDEO".equals(c.get("callType"))?"Видео · ":"")+duration(num(c.get("durationMs"))));
            }
            return ()->{if(calls.isEmpty())note("Нет звонков в этом чате");
                else Skin.dialog(ui).setTitle("Звонки MAX").setItems(calls.toArray(new String[0]),null).show();};
        });
    }
}
