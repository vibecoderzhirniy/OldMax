package ru.maxold.app;

import android.app.Dialog;
import android.graphics.*;
import android.os.Environment;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;

/** A tiny photo annotator: vector strokes are drawn over the existing preview. */
final class PhotoMarkup extends View {
    private static final class Stroke { final Path path=new Path();final int color;Stroke(int color){this.color=color;} }
    private final Bitmap image;private final RectF area=new RectF();private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);private final ArrayList<Stroke> strokes=new ArrayList<>();private Stroke current;private int color=0xff00bcd4;
    PhotoMarkup(MainActivity ui,Bitmap bitmap){super(ui);image=bitmap;}
    protected void onSizeChanged(int w,int h,int ow,int oh){float scale=Math.min(w/(float)image.getWidth(),h/(float)image.getHeight());float width=image.getWidth()*scale,height=image.getHeight()*scale;area.set((w-width)/2,(h-height)/2,(w+width)/2,(h+height)/2);}
    protected void onDraw(Canvas canvas){canvas.drawColor(Color.BLACK);canvas.save();canvas.translate(area.left,area.top);canvas.scale(area.width()/image.getWidth(),area.height()/image.getHeight());drawImage(canvas);canvas.restore();}
    private void drawImage(Canvas canvas){paint.setAlpha(255);paint.setStyle(Paint.Style.FILL);canvas.drawBitmap(image,0,0,paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeWidth(Math.max(3,image.getWidth()/120f));for(Stroke stroke:strokes){paint.setColor(stroke.color);canvas.drawPath(stroke.path,paint);}}
    public boolean onTouchEvent(MotionEvent event){float x=Math.max(0,Math.min(image.getWidth(),(event.getX()-area.left)*image.getWidth()/Math.max(1,area.width()))),y=Math.max(0,Math.min(image.getHeight(),(event.getY()-area.top)*image.getHeight()/Math.max(1,area.height())));switch(event.getAction()){case MotionEvent.ACTION_DOWN:current=new Stroke(color);current.path.moveTo(x,y);current.path.lineTo(x+.1f,y+.1f);strokes.add(current);break;case MotionEvent.ACTION_MOVE:if(current!=null)current.path.lineTo(x,y);break;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:current=null;break;}invalidate();return true;}
    static void open(MainActivity ui,Bitmap bitmap){
        if(bitmap==null||bitmap.isRecycled())return;Dialog dialog=new Dialog(ui,android.R.style.Theme_Black_NoTitleBar_Fullscreen);LinearLayout root=new LinearLayout(ui);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);PhotoMarkup editor=new PhotoMarkup(ui,bitmap);
        LinearLayout tools=new LinearLayout(ui);Button back=Skin.button(ui,"‹",Skin.GLASS,0,18),undo=Skin.button(ui,"↶",Skin.GLASS,0,18),save=Skin.button(ui,"Сохранить",Skin.GREEN,0,13);back.setOnClickListener(v->dialog.dismiss());undo.setOnClickListener(v->{if(!editor.strokes.isEmpty())editor.strokes.remove(editor.strokes.size()-1);editor.invalidate();});tools.addView(back);tools.addView(undo);tools.addView(save);root.addView(tools);root.addView(editor,new LinearLayout.LayoutParams(-1,0,1));LinearLayout palette=new LinearLayout(ui);for(int color:new int[]{Color.WHITE,Color.BLACK,0xff00bcd4,0xffff5252,0xffffca28,0xff66bb6a}){View swatch=new View(ui);swatch.setBackgroundDrawable(Flat.box(ui,color,4,0xff777777));swatch.setOnClickListener(v->editor.color=color);LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,Skin.dp(ui,40),1);size.setMargins(2,2,2,2);palette.addView(swatch,size);}root.addView(palette);dialog.setContentView(root);dialog.show();
        save.setOnClickListener(v->{save.setEnabled(false);Bitmap output;try{output=Bitmap.createBitmap(bitmap.getWidth(),bitmap.getHeight(),Bitmap.Config.RGB_565);editor.drawImage(new Canvas(output));}catch(Throwable e){save.setEnabled(true);Toast.makeText(ui,"Не хватает памяти",0).show();return;}new Thread(()->{try{File dir=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Папка недоступна");File result=new File(dir,"OldMax_edited_"+System.currentTimeMillis()+".jpg");try(FileOutputStream file=new FileOutputStream(result)){output.compress(Bitmap.CompressFormat.JPEG,90,file);}ui.runOnUiThread(()->{save.setEnabled(true);Toast.makeText(ui,"Фото сохранено",0).show();});}catch(Exception e){ui.runOnUiThread(()->{save.setEnabled(true);Toast.makeText(ui,e.getMessage(),0).show();});}finally{output.recycle();}}).start();});
    }
}
