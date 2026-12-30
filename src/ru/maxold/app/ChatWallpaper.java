package ru.maxold.app;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;

/** A single small cached wallpaper bitmap; blur is baked once by downsampling. */
final class ChatWallpaper {
    private static Bitmap cached;private static String cachedKey="";
    static android.content.SharedPreferences prefs(MainActivity ui){return ui.getSharedPreferences("chatWallpaper",0);}
    static void menu(MainActivity ui,String key,Runnable reload){
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,8,12);String[] modes={"Стандартный фон","Градиент","Фото"};Spinner mode=new Spinner(ui);ArrayAdapter<String> adapter=new ArrayAdapter<>(ui,android.R.layout.simple_spinner_item,modes);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);mode.setAdapter(adapter);mode.setSelection(prefs(ui).getInt(key+"mode",0));box.addView(mode);
        TextView dimLabel=Skin.text(ui,"Затемнение",14,Skin.INK),blurLabel=Skin.text(ui,"Размытие",14,Skin.INK);SeekBar dim=new SeekBar(ui),blur=new SeekBar(ui);dim.setMax(80);dim.setProgress(prefs(ui).getInt(key+"dim",20));blur.setMax(5);blur.setProgress(prefs(ui).getInt(key+"blur",0));box.addView(dimLabel);box.addView(dim);box.addView(blurLabel);box.addView(blur);Button choose=Skin.button(ui,"Выбрать фото",Skin.GLASS,0,14);box.addView(choose);
        android.app.AlertDialog dialog=Skin.dialog(ui).setTitle("Фон чата").setView(box).setNegativeButton("Отмена",null).setPositiveButton("Применить",(d,i)->{prefs(ui).edit().putInt(key+"mode",mode.getSelectedItemPosition()).putInt(key+"dim",dim.getProgress()).putInt(key+"blur",blur.getProgress()).apply();clear();reload.run();}).create();
        choose.setOnClickListener(v->{prefs(ui).edit().putInt(key+"dim",dim.getProgress()).putInt(key+"blur",blur.getProgress()).putString("pending",key).apply();dialog.dismiss();try{ui.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),85);}catch(Exception e){Toast.makeText(ui,"Галерея недоступна",0).show();}});dialog.show();
    }
    static void picked(MainActivity ui,String key,Uri uri,Runnable reload){if(uri==null)return;new Thread(()->{try{
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;try(InputStream in=ui.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,options);}options.inJustDecodeBounds=false;options.inSampleSize=1;while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>640)options.inSampleSize*=2;options.inPreferredConfig=Bitmap.Config.RGB_565;Bitmap bitmap;try(InputStream in=ui.getContentResolver().openInputStream(uri)){bitmap=BitmapFactory.decodeStream(in,null,options);}if(bitmap==null)throw new IOException("Фото не найдено");
        try(OutputStream out=new FileOutputStream(file(ui,key))){bitmap.compress(Bitmap.CompressFormat.JPEG,82,out);}finally{bitmap.recycle();}prefs(ui).edit().putInt(key+"mode",2).apply();ui.runOnUiThread(()->{clear();reload.run();});
    }catch(Exception e){ui.runOnUiThread(()->Toast.makeText(ui,"Фон: "+e.getMessage(),0).show());}}).start();}
    private static File file(MainActivity ui,String key){return new File(ui.getFilesDir(),"wallpaper_"+key+".jpg");}
    private static void clear(){cached=null;cachedKey="";}
    static Drawable drawable(MainActivity ui,String key){
        int mode=prefs(ui).getInt(key+"mode",0),dim=prefs(ui).getInt(key+"dim",20),blur=prefs(ui).getInt(key+"blur",0);if(mode==0)return null;
        if(mode==1)return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{Skin.mix(Skin.CHAT,Skin.accent,11),Skin.CHAT});
        String cacheKey=key+":"+blur;if(!cacheKey.equals(cachedKey)){BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.RGB_565;options.inSampleSize=1<<blur;cached=BitmapFactory.decodeFile(file(ui,key).getPath(),options);cachedKey=cacheKey;}final Bitmap image=cached;if(image==null)return null;
        return new Flat.Plain(){final Rect source=new Rect(0,0,image.getWidth(),image.getHeight());public void draw(Canvas c){p.setFilterBitmap(true);p.setAlpha(255);c.drawBitmap(image,source,getBounds(),p);p.setColor((dim*255/100)<<24);c.drawRect(getBounds(),p);}};
    }
}
