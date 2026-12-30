package ru.maxold.app;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import static ru.maxold.app.MaxPacket.map;
import static ru.maxold.app.ChatExtras.*;

/** Story feed, photo viewer and explicit photo publication. */
final class Stories {
    private final MainActivity ui;
    private final Chats chats;
    Stories(MainActivity ui,Chats chats){this.ui=ui;this.chats=chats;}

    private static long cacheTime;
    private static long cacheAccount;
    private static List<?> cachedFeed=Collections.emptyList();
    private LinearLayout stripItems;
    private boolean loadingFeed;

    View strip(){
        LinearLayout wrapper=new LinearLayout(ui);wrapper.setOrientation(1);
        TextView handle=Skin.text(ui,"Истории  ▾",13,Skin.FADED);handle.setGravity(Gravity.CENTER);handle.setPadding(0,Skin.dp(ui,5),0,Skin.dp(ui,5));wrapper.addView(handle);
        HorizontalScrollView scroll=new HorizontalScrollView(ui);scroll.setHorizontalScrollBarEnabled(false);
        stripItems=new LinearLayout(ui);stripItems.setGravity(Gravity.CENTER_VERTICAL);scroll.addView(stripItems);wrapper.addView(scroll,new LinearLayout.LayoutParams(-1,Skin.dp(ui,Aero.active()||Flat.holo()?72:88)));
        scroll.setVisibility(ui.getSharedPreferences("appearance",0).getBoolean("storiesExpanded",!Micro.lowMemory(ui))?View.VISIBLE:View.GONE);
        handle.setText(scroll.getVisibility()==View.VISIBLE?"Истории  ▴":"Истории  ▾");
        handle.setOnClickListener(v->toggleStrip(wrapper));
        if(scroll.getVisibility()==View.VISIBLE){renderStrip(cacheAccount==chats.me?cachedFeed:Collections.emptyList());refreshStrip(false);}
        return wrapper;
    }
    void toggleStrip(View wrapper){
        LinearLayout panel=(LinearLayout)wrapper;View scroll=panel.getChildAt(1);
        boolean show=scroll.getVisibility()!=View.VISIBLE;if(show){scroll.setVisibility(View.VISIBLE);Motion.reveal(scroll,ui.motion());}else Motion.hide(scroll,ui.motion(),()->scroll.setVisibility(View.GONE));
        ((TextView)panel.getChildAt(0)).setText(show?"Истории  ▴":"Истории  ▾");
        ui.getSharedPreferences("appearance",0).edit().putBoolean("storiesExpanded",show).apply();
        if(show){renderStrip(cacheAccount==chats.me?cachedFeed:Collections.emptyList());refreshStrip(false);}
    }
    private void refreshStrip(boolean force){
        if(loadingFeed||ui.offlineMode||(!force&&cacheAccount==chats.me&&System.currentTimeMillis()-cacheTime<45000))return;
        loadingFeed=true;new Thread(()->{try{
            Map<?,?> result=ui.client().request(208,map("cursor","0","count",20));List<?> data=list(result.get("storiesPreviews"));
            Set<Long> ids=new HashSet<>();for(Object item:data)ids.add(ChatTools.number(obj(obj(item).get("owner")).get("ownerId")));ids.remove(0L);try{chats.loadStoryAvatars(ids);}catch(Exception ignored){}
            ui.runOnUiThread(()->{cacheAccount=chats.me;cachedFeed=data;cacheTime=System.currentTimeMillis();loadingFeed=false;renderStrip(data);});
        }catch(Exception e){ui.runOnUiThread(()->loadingFeed=false);}}).start();
    }
    private void renderStrip(List<?> previews){
        if(stripItems==null)return;stripItems.removeAllViews();
        addTile("Моя история",chats.me,0,0,()->newStory(),()->loadOwner(map("ownerId",chats.me,"type",0),"Мои истории"));
        for(Object item:previews){Map<?,?> preview=obj(item),owner=obj(preview.get("owner"));long id=ChatTools.number(owner.get("ownerId"));if(id==0||id==chats.me)continue;
            String name=chats.person(id);int total=(int)ChatTools.number(preview.get("totalCount")),read=(int)ChatTools.number(preview.get("readCount"));
            addTile(name,id,total,read,()->loadOwner(owner,name),null);
        }
        if(previews.size()>=20){Button more=Skin.button(ui,"Ещё",Skin.GLASS,0,12);more.setOnClickListener(v->open());stripItems.addView(more);}
    }
    private void addTile(String name,long id,int total,int read,Runnable tap,Runnable hold){
        LinearLayout tile=new LinearLayout(ui);tile.setOrientation(1);tile.setGravity(Gravity.CENTER);tile.setPadding(Skin.dp(ui,3),0,Skin.dp(ui,3),0);
        RingAvatar icon=new RingAvatar(ui,name,total,read,id==chats.me);tile.addView(icon,new LinearLayout.LayoutParams(Skin.dp(ui,Aero.active()||Flat.holo()?48:58),Skin.dp(ui,Aero.active()||Flat.holo()?48:58)));
        String url=chats.personAvatar(id);if(url!=null&&!ui.offlineMode)Photos.avatar(ui,url,icon);
        TextView label=Skin.text(ui,name,11,Skin.INK);label.setGravity(Gravity.CENTER);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);tile.addView(label,new LinearLayout.LayoutParams(-1,-2));
        tile.setContentDescription(name+(total>0?", историй "+total:""));tile.setOnClickListener(v->{if(total>0){icon.loading=true;icon.invalidate();icon.postDelayed(()->{icon.loading=false;icon.invalidate();},1800);}tap.run();});if(hold!=null)tile.setOnLongClickListener(v->{hold.run();return true;});
        stripItems.addView(tile,new LinearLayout.LayoutParams(Skin.dp(ui,80),-1));
    }
    private void newStory(){Skin.dialog(ui).setTitle("Новая история").setItems(new String[]{"Фото","Видео","Мои истории"},(d,i)->{if(i==2)loadOwner(map("ownerId",chats.me,"type",0),"Мои истории");else pick(i==1);}).show();}
    private static final class RingAvatar extends ImageView {
        final android.graphics.Paint paint=new android.graphics.Paint(3);final android.graphics.RectF bounds=new android.graphics.RectF();final String initials;final int total,read;final boolean me;boolean loading;
        android.graphics.drawable.Drawable glint,plus;
        android.graphics.BitmapShader shader;
        android.graphics.Bitmap source;
        int previousWidth;
        RingAvatar(MainActivity ui,String name,int total,int read,boolean me){super(ui);initials=name.isEmpty()?"?":name.substring(0,1).toUpperCase(java.util.Locale.US);this.total=total;this.read=read;this.me=me;
            if(Aero.active()){
                Aero.glass(this,total>read||me?R.drawable.aero_story:R.drawable.aero_seen);
                glint=Aero.xml(ui,R.drawable.aero_glint);
                if(me)plus=Aero.drawable(ui,R.drawable.aero_send);
            }else if(Flat.holo()&&me)plus=Flat.box(ui,Skin.accent,2,Skin.BG);
        }
        protected void onDraw(android.graphics.Canvas canvas){
            float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-Skin.dp(getContext(),2),inner=r-Skin.dp(getContext(),glint==null?4:1);paint.setStyle(android.graphics.Paint.Style.FILL);paint.setShader(null);paint.setColor(Skin.mix(Skin.accent,Skin.CARD,45));
            if(getDrawable() instanceof android.graphics.drawable.BitmapDrawable){android.graphics.Bitmap bmp=((android.graphics.drawable.BitmapDrawable)getDrawable()).getBitmap();if(bmp!=null&&!bmp.isRecycled()){if(source!=bmp||previousWidth!=getWidth()){source=bmp;previousWidth=getWidth();shader=new android.graphics.BitmapShader(bmp,android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);float scale=2*inner/Math.min(bmp.getWidth(),bmp.getHeight());android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.setScale(scale,scale);matrix.postTranslate(cx-bmp.getWidth()*scale/2,cy-bmp.getHeight()*scale/2);shader.setLocalMatrix(matrix);}paint.setShader(shader);}}
            canvas.drawCircle(cx,cy,inner,paint);boolean photo=paint.getShader()!=null;paint.setShader(null);if(!photo){paint.setColor(-1);paint.setTextAlign(android.graphics.Paint.Align.CENTER);paint.setTextSize(Skin.dp(getContext(),20));canvas.drawText(initials,cx,cy+Skin.dp(getContext(),7),paint);}
            if(glint!=null){
                int inset=Skin.dp(getContext(),2);
                glint.setBounds(inset,inset,getWidth()-inset,getHeight()-inset);glint.draw(canvas);
            }
            if(glint==null&&total>0){int segments=Math.min(24,total);float step=360f/segments,gap=segments==1?0:Math.min(7,step/4);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(Skin.dp(getContext(),2));paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);bounds.set(cx-r,cy-r,cx+r,cy+r);for(int i=0;i<segments;i++){paint.setColor(i<Math.round(read*(float)segments/total)?(Flat.holo()?0xff555555:Skin.FADED):Skin.accent);canvas.drawArc(bounds,-90+i*step+gap/2,step-gap,false,paint);}}
            if(loading){paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setColor(Skin.accent);paint.setStrokeWidth(Skin.dp(getContext(),2));bounds.set(cx-r,cy-r,cx+r,cy+r);canvas.drawArc(bounds,(android.os.SystemClock.uptimeMillis()%900)*.4f,100,false,paint);postInvalidateDelayed(50);}
            if(me){paint.setStyle(android.graphics.Paint.Style.FILL);
                if(plus!=null){
                    int side=Skin.dp(getContext(),18);
                    plus.setBounds(getWidth()-side,getHeight()-side,getWidth(),getHeight());plus.draw(canvas);
                }else{paint.setColor(Skin.BG);canvas.drawCircle(cx+inner*.72f,cy+inner*.72f,Skin.dp(getContext(),10),paint);paint.setColor(Skin.accent);canvas.drawCircle(cx+inner*.72f,cy+inner*.72f,Skin.dp(getContext(),8),paint);}paint.setColor(-1);paint.setStrokeWidth(Skin.dp(getContext(),2));float x=cx+inner*.72f,y=cy+inner*.72f,d=Skin.dp(getContext(),4);if(plus!=null){x=getWidth()-Skin.dp(getContext(),9);y=getHeight()-Skin.dp(getContext(),9);}canvas.drawLine(x-d,y,x+d,y,paint);canvas.drawLine(x,y-d,x,y+d,paint);}
        }
    }

    void open(){
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);box.setBackgroundColor(Skin.BG);Skin.pad(box,12,12);
        Button add=Skin.button(ui,"+  Новая история",Skin.GREEN,0,15);box.addView(add);
        ScrollView scroll=new ScrollView(ui);LinearLayout list=new LinearLayout(ui);list.setOrientation(1);scroll.addView(list);box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        Dialog dialog=new Dialog(ui);dialog.setTitle("Истории");dialog.setContentView(box);dialog.show();dialog.getWindow().setLayout(-1,Math.min(ui.getResources().getDisplayMetrics().heightPixels*4/5,Skin.dp(ui,600)));
        add.setOnClickListener(v->{dialog.dismiss();
            Skin.dialog(ui).setTitle("Новая история").setItems(new String[]{"Фото","Видео"},(d,i)->pick(i==1)).show();
        });
        Button mine=Skin.button(ui,"Мои истории",Skin.GLASS,0,14);list.addView(mine);mine.setOnClickListener(v->loadOwner(map("ownerId",chats.me,"type",0),"Мои истории"));
        page(list,dialog,"0");
    }

    private void page(LinearLayout list,Dialog dialog,String cursor){
        TextView loading=Skin.text(ui,"Загрузка…",14,Skin.FADED);list.addView(loading);
        new Thread(()->{
            try{
                Map<?,?> result=ui.client().request(208,map("cursor",cursor,"count",20));
                ui.runOnUiThread(()->{
                    if(!dialog.isShowing())return;list.removeView(loading);
                    List<?> previews=list(result.get("storiesPreviews"));
                    for(Object item:previews){
                        Map<?,?> preview=obj(item),owner=obj(preview.get("owner"));long id=ChatTools.number(owner.get("ownerId"));
                        if(id==0 || id==chats.me)continue;
                        String name=chats.person(id);long total=ChatTools.number(preview.get("totalCount")),read=ChatTools.number(preview.get("readCount"));
                        LinearLayout row=new LinearLayout(ui);row.setGravity(Gravity.CENTER_VERTICAL);row.setBackgroundDrawable(Skin.modern?Flat.row(ui):Skin.flat(Skin.CARD));Skin.pad(row,8,8);
                        TextView icon=Skin.text(ui,name.isEmpty()?"?":name.substring(0,1),20,Skin.INK);icon.setGravity(Gravity.CENTER);
                        icon.setBackgroundDrawable(Flat.box(ui,Skin.CARD,40,total>read?Skin.accent:Skin.FADED));row.addView(icon,new LinearLayout.LayoutParams(Skin.dp(ui,44),Skin.dp(ui,44)));
                        TextView label=Skin.text(ui,name+"\n"+total+" · новых "+Math.max(0,total-read),14,Skin.INK);Skin.pad(label,4,10);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));list.addView(row);
                        row.setOnClickListener(v->loadOwner(owner,name));
                    }
                    String next=str(result.get("cursor"));if(!next.isEmpty()&&!next.equals(cursor)){
                        Button more=Skin.button(ui,"Ещё",Skin.GLASS,0,14);list.addView(more);more.setOnClickListener(v->{list.removeView(more);page(list,dialog,next);});
                    }else if(previews.isEmpty()&&cursor.equals("0"))list.addView(Skin.text(ui,"Активных историй пока нет",14,Skin.FADED));
                });
            }catch(Exception e){ui.runOnUiThread(()->loading.setText("Истории: "+e.getMessage()));}
        }).start();
    }

    private void loadOwner(Map<?,?> owner,String name){
        new Thread(()->{
            try{
                Map<String,Object> peer=map("ownerId",ChatTools.number(owner.get("ownerId")),"type",(int)ChatTools.number(owner.get("type")));
                Map<?,?> response=loadStories(peer);
                List<Map<?,?>> items=new ArrayList<>();for(Object entry:list(response.get("peerStories")))for(Object story:list(obj(entry).get("stories")))items.add(obj(story));
                ui.runOnUiThread(()->{if(items.isEmpty())note("Нет активных историй");else new Viewer(owner,name,items).show();});
            }catch(Exception e){android.util.Log.w("OldMaxStories","Истории: "+e.getClass().getSimpleName());note("Истории: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));}
        }).start();
    }

    private Map<?,?> loadStories(Map<String,Object> peer)throws Exception{
        Object id=peer.get("ownerId");
        Map<String,Object> compact=map("ownerId",id,"type",(byte)ChatTools.number(peer.get("type")));
        return ui.client().request(210,map("owners",Collections.singletonList(compact)));
    }

    private final class Viewer {
        final Map<?,?> owner;final String name;final List<Map<?,?>> stories;int index;
        Dialog dialog;LinearLayout bars;FrameLayout media;TextView caption;
        final android.os.Handler timer=new android.os.Handler();long started;ImageView currentImage;boolean photoMode;ProgressBar activeBar;final Set<String> marked=new HashSet<>();
        Viewer(Map<?,?> owner,String name,List<Map<?,?>> stories){this.owner=owner;this.name=name;this.stories=stories;}
        void show(){
            dialog=new Dialog(ui,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            LinearLayout root=new LinearLayout(ui);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);Skin.pad(root,8,8);
            bars=new LinearLayout(ui);root.addView(bars,new LinearLayout.LayoutParams(-1,Skin.dp(ui,3)));
            LinearLayout header=new LinearLayout(ui);header.setGravity(Gravity.CENTER_VERTICAL);caption=Skin.text(ui,name,17,-1);header.addView(caption,new LinearLayout.LayoutParams(0,-2,1));Button close=Skin.button(ui,"×",Skin.GLASS,0,20);close.setOnClickListener(v->dialog.dismiss());header.addView(close);root.addView(header);
            media=new FrameLayout(ui);root.addView(media,new LinearLayout.LayoutParams(-1,0,1));
            LinearLayout controls=new LinearLayout(ui);Button prev=Skin.button(ui,"‹",Skin.GLASS,0,20),next=Skin.button(ui,"›",Skin.GLASS,0,20);controls.addView(prev,new LinearLayout.LayoutParams(0,-2,1));controls.addView(next,new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);
            prev.setOnClickListener(v->{if(index>0){index--;render();}});next.setOnClickListener(v->next());
            dialog.setContentView(root);Motion.dialog(dialog,ui);dialog.setOnDismissListener(d->{timer.removeCallbacks(progress);cacheTime=0;if(stripItems!=null)refreshStrip(true);});dialog.show();render();
        }
        void mark(Map<?,?> story){Object id=story.get("id");if(id==null||ChatTools.number(owner.get("ownerId"))==chats.me||!marked.add(String.valueOf(id)))return;
            new Thread(()->{try{ui.client().request(214,map("storyId",id,"owner",map("ownerId",ChatTools.number(owner.get("ownerId")),"type",(byte)ChatTools.number(owner.get("type")))));}catch(Exception ignored){}}).start();}
        void next(){if(index+1<stories.size()){index++;render();}else dialog.dismiss();}
        final Runnable progress=new Runnable(){public void run(){if(!dialog.isShowing()||!photoMode)return;if(started!=0){long elapsed=android.os.SystemClock.elapsedRealtime()-started;if(activeBar!=null)activeBar.setProgress((int)Math.min(1000,elapsed*1000/5500));if(elapsed>=5500){next();return;}}timer.postDelayed(this,120);}};
        void render(){
            timer.removeCallbacks(progress);started=0;photoMode=false;
            bars.removeAllViews();activeBar=null;for(int i=0;i<stories.size();i++){View segment;if(i==index){activeBar=new ProgressBar(ui,null,android.R.attr.progressBarStyleHorizontal);activeBar.setMax(1000);activeBar.setProgressDrawable(ui.getResources().getDrawable(R.drawable.story_progress));activeBar.setProgress(0);segment=activeBar;}else{segment=new View(ui);segment.setBackgroundColor(i<index?-1:0xff666666);}LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(2,0,2,0);bars.addView(segment,lp); }
            Map<?,?> story=stories.get(index),data=obj(story.get("media"));media.removeAllViews();caption.setText(name+"  "+(index+1)+" / "+stories.size());
            ImageView image=new ImageView(ui){public void setImageBitmap(android.graphics.Bitmap bitmap){super.setImageBitmap(bitmap);if(currentImage==this&&bitmap!=null&&photoMode&&dialog.isShowing()){started=android.os.SystemClock.elapsedRealtime();mark(story);}}};currentImage=image;image.setScaleType(ImageView.ScaleType.FIT_CENTER);media.addView(image,new FrameLayout.LayoutParams(-1,-1));
            photoMode=!"VIDEO".equals(data.get("_type"));
            String url=str(data.get("baseUrl"));if(url.isEmpty())url=str(data.get("thumbnail"));if(!url.isEmpty())Photos.show(ui,url,image);
            image.setOnClickListener(v->next());
            photoMode=!"VIDEO".equals(data.get("_type"));if(photoMode){if(currentImage.getDrawable() instanceof android.graphics.drawable.BitmapDrawable&&url.isEmpty())started=android.os.SystemClock.elapsedRealtime();timer.postDelayed(progress,300);}
            if("VIDEO".equals(data.get("_type"))){
                Button play=Skin.button(ui,"▶  Видео",Skin.GREEN,0,16);media.addView(play,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
                play.setOnClickListener(v->{play.setEnabled(false);new Thread(()->{try{
                    Map<?,?> response=ui.client().request(83,map("videoId",data.get("videoId"),"storyId",story.get("id"),"owner",owner));String link=Chats.pickVideoUrl(response);if(link==null)throw new java.io.IOException("Нет ссылки на видео");String local=VideoProxy.start(ui,link);
                    ui.runOnUiThread(()->{if(dialog.isShowing()){mark(story);chats.showVideo(local);}play.setEnabled(true);});
                }catch(Exception e){ui.runOnUiThread(()->play.setEnabled(true));note("Видео истории: "+e.getMessage());}}).start();});
            }
        }
    }

    private void pick(boolean video){
        try{ui.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType(video?"video/*":"image/*"),video?84:83);}
        catch(Exception e){note("Нет приложения для выбора файла");}
    }
    void picked(Uri uri,boolean video){
        if(uri==null)return;
        if(video){
            if(android.os.Build.VERSION.SDK_INT<10){
                new Thread(()->{
                    android.media.MediaPlayer player=new android.media.MediaPlayer();
                    try{
                        player.setDataSource(ui,uri);player.prepare();
                        int duration=player.getDuration();
                        ui.runOnUiThread(()->{if(!ui.isFinishing())confirmVideo(uri,duration);});
                    }catch(Exception e){note("Не удалось прочитать видео");}
                    finally{player.release();}
                }).start();return;
            }
            int ms;
            android.media.MediaMetadataRetriever retriever=new android.media.MediaMetadataRetriever();
            try{retriever.setDataSource(ui,uri);ms=Integer.parseInt(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));}
            catch(Exception e){note("Не удалось определить длительность видео");return;}
            finally{try{retriever.release();}catch(Exception ignored){}}
            confirmVideo(uri,ms);return;
        }
        ImageView preview=new ImageView(ui);preview.setAdjustViewBounds(true);preview.setMaxHeight(Skin.dp(ui,300));
        try{android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inSampleSize=4;try(java.io.InputStream input=ui.getContentResolver().openInputStream(uri)){preview.setImageBitmap(android.graphics.BitmapFactory.decodeStream(input,null,options));}}catch(Exception ignored){}
        Skin.dialog(ui).setTitle("Опубликовать фото в истории на 48 часов?").setView(preview).setNegativeButton("Отмена",null).setPositiveButton("Опубликовать",(d,i)->publish(uri,0)).show();
    }
    private void confirmVideo(Uri uri,int ms){
            if(ms<=0){note("Пустое видео");return;}
            Skin.dialog(ui).setTitle("Опубликовать видео в истории на 48 часов?").setMessage("Длительность: "+(ms/1000)+" сек.")
                .setNegativeButton("Отмена",null).setPositiveButton("Опубликовать",(d,i)->publish(uri,ms)).show();
    }
    private Map<String,Object> uploadVideo(Uri uri,int duration)throws Exception{
        java.io.File file=java.io.File.createTempFile("story",".mp4",ui.getCacheDir());
        try{
            try(java.io.InputStream input=ui.getContentResolver().openInputStream(uri);java.io.OutputStream output=new java.io.FileOutputStream(file)){
                byte[] buffer=new byte[16384];int n;while((n=input.read(buffer))>0){if(file.length()+n>24000000)throw new java.io.IOException("Видео больше 24 МБ");output.write(buffer,0,n);}
            }
            List<?> slots=list(ui.client().request(82,map("type",(byte)3,"count",(byte)1)).get("info"));
            Map<?,?> slot=obj(slots.isEmpty()?null:slots.get(0));String token=str(slot.get("token")),url=str(slot.get("url"));
            long size=file.length();if(token.isEmpty()||url.isEmpty()||size==0)throw new java.io.IOException("Нет слота видео");
            try(java.io.InputStream input=new java.io.FileInputStream(file)){
                byte[] response=Raw.stream(ui,url,"application/octet-stream","Content-Disposition: attachment; filename=story.mp4\r\nContent-Range: bytes 0-"+(size-1)+"/"+size+"\r\n",input,size);
                String body=new String(response,"UTF-8");if(body.contains("error_code")||body.contains("error_msg"))throw new java.io.IOException("MAX отклонил видео");
            }
            return map("_type","VIDEO","videoType",(byte)2,"duration",duration,"token",token);
        }finally{file.delete();}
    }
    private void publish(Uri uri,int duration){new Thread(()->{try{
        Map<String,Object> media=duration>0?uploadVideo(uri,duration):map("_type","PHOTO","photoToken",chats.uploadPhoto(uri,1));
        Map<String,Object> story=map("cid",System.currentTimeMillis(),"media",media,"settings",(byte)1,"expiration",172800000,"layers",Collections.emptyList());
        Map<?,?> result=ui.client().request(215,map("stories",Collections.singletonList(story)));if(list(result.get("stories")).isEmpty())throw new java.io.IOException("Сервер не подтвердил публикацию");note("История опубликована");
    }catch(Exception e){note("История: "+e.getMessage());}}).start();}
    private void note(String text){ui.runOnUiThread(()->Toast.makeText(ui,text,Toast.LENGTH_SHORT).show());}
}
