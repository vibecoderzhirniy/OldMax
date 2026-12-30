package ru.maxold.app;

import android.content.Context;
import android.graphics.*;
import android.widget.ImageView;

/** Bitmap shader avoids allocating a second rounded copy of each contact photo. */
final class AvatarImage extends ImageView {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix=new Matrix();
    private Bitmap bitmap;
    private BitmapShader shader;
    AvatarImage(Context context){super(context);}
    public void setImageBitmap(Bitmap value){super.setImageBitmap(value);bitmap=value;shader=value==null?null:new BitmapShader(value,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);update();}
    protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);update();}
    private void update(){if(shader==null||bitmap==null||getWidth()==0)return;float scale=Math.max(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight());matrix.setScale(scale,scale);matrix.postTranslate((getWidth()-scale*bitmap.getWidth())/2,(getHeight()-scale*bitmap.getHeight())/2);shader.setLocalMatrix(matrix);paint.setShader(shader);invalidate();}
    protected void onDraw(Canvas canvas){if(shader!=null&&bitmap!=null&&!bitmap.isRecycled())canvas.drawCircle(getWidth()/2f,getHeight()/2f,Math.min(getWidth(),getHeight())/2f,paint);}
}
