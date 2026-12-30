package ru.maxold.app;

import android.app.AlertDialog;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Executors;

/** A bounded thumbnail gallery using APIs present on Android 2.3. */
final class AlbumPicker {
    private static final java.util.concurrent.ExecutorService thumbnails=Executors.newSingleThreadExecutor();
    final ChatExtras target;
    final MainActivity ui;
    final LinkedHashSet<Uri> selected=new LinkedHashSet<>();
    final ArrayList<Long> ids=new ArrayList<>();
    final LinkedHashMap<Long,Bitmap> cache=new LinkedHashMap<Long,Bitmap>(32,.75f,true){protected boolean removeEldestEntry(Map.Entry<Long,Bitmap> e){return size()>32;}};
    AlertDialog dialog;Button next;TextView count;GridView grid;BaseAdapter adapter;
    AlbumPicker(ChatExtras target){this.target=target;this.ui=target.ui;selected.addAll(target.album);}
    void open(){
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);
        count=Skin.text(ui,"Выбрано: "+selected.size()+" / 10",14,Skin.INK);Skin.pad(count,8,12);box.addView(count);
        grid=new GridView(ui);grid.setNumColumns(3);grid.setVerticalSpacing(Skin.dp(ui,3));grid.setHorizontalSpacing(Skin.dp(ui,3));box.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        adapter=new BaseAdapter(){public int getCount(){return ids.size();}public Object getItem(int i){return ids.get(i);}public long getItemId(int i){return ids.get(i);}public View getView(int i,View recycled,ViewGroup parent){
            FrameLayout tile=recycled instanceof FrameLayout?(FrameLayout)recycled:new FrameLayout(ui);tile.removeAllViews();tile.setLayoutParams(new AbsListView.LayoutParams(-1,Skin.dp(ui,100)));final long id=ids.get(i);final Uri uri=ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,id);
            ImageView image=new ImageView(ui);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setImageResource(android.R.drawable.ic_menu_gallery);tile.addView(image,new FrameLayout.LayoutParams(-1,-1));Bitmap bitmap=cache.get(id);if(bitmap!=null)image.setImageBitmap(bitmap);else thumbnails.execute(()->{try{Bitmap b=MediaStore.Images.Thumbnails.getThumbnail(ui.getContentResolver(),id,MediaStore.Images.Thumbnails.MICRO_KIND,null);if(b!=null)ui.runOnUiThread(()->{if(dialog!=null&&dialog.isShowing()){cache.put(id,b);image.setImageBitmap(b);}});}catch(Exception ignored){}});
            TextView mark=Skin.text(ui,selected.contains(uri)?"✓":"+",16,-1);mark.setGravity(Gravity.CENTER);mark.setBackgroundDrawable(Flat.box(ui,selected.contains(uri)?Skin.accent:0x99000000,16,0));FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(Skin.dp(ui,28),Skin.dp(ui,28),Gravity.RIGHT|Gravity.TOP);corner.setMargins(2,2,2,2);tile.addView(mark,corner);return tile;
        }};grid.setAdapter(adapter);grid.setOnItemClickListener((parent,v,i,id)->{Uri uri=ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,id);if(!selected.remove(uri)){if(selected.size()>=10){target.note("До 10 фотографий");return;}selected.add(uri);}update();});
        dialog=Skin.dialog(ui).setTitle("Выберите фотографии").setView(box).setNegativeButton("Отмена",null).setNeutralButton("Галерея",(d,i)->{target.album.clear();target.album.addAll(selected);target.another();}).setPositiveButton("Далее",(d,i)->{if(target.active()){target.album.clear();target.album.addAll(selected);target.result(81,null);}}).create();dialog.show();dialog.getWindow().setLayout(-1,Math.min(ui.getResources().getDisplayMetrics().heightPixels*9/10,Skin.dp(ui,580)));next=dialog.getButton(-1);update();
        new Thread(()->{ArrayList<Long> found=new ArrayList<>();Cursor cursor=null;try{cursor=ui.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,new String[]{"_id"},null,null,"date_added DESC");if(cursor!=null)while(cursor.moveToNext())found.add(cursor.getLong(0));}catch(Exception ignored){}finally{if(cursor!=null)cursor.close();}ui.runOnUiThread(()->{if(dialog.isShowing()){ids.addAll(found);adapter.notifyDataSetChanged();if(ids.isEmpty())count.setText("Нет фото · откройте галерею");}});}).start();
    }
    void update(){count.setText("Выбрано: "+selected.size()+" / 10");if(next!=null)next.setEnabled(!selected.isEmpty());adapter.notifyDataSetChanged();}
}
