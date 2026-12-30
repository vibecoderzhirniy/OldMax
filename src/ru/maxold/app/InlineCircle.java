package ru.maxold.app;

import android.graphics.*;
import android.media.MediaPlayer;
import android.view.*;
import android.widget.*;

/** A round video that expands inside the existing message. API 14+. */
final class InlineCircle extends CircleBase implements TextureView.SurfaceTextureListener {

    private final TextureView texture;
    private android.animation.ValueAnimator animation;
    InlineCircle(MainActivity ui,String posterUrl,long duration,int small,int large,int background,Source source){
        super(ui,posterUrl,duration,small,large,background,source);
        texture=new TextureView(ui);texture.setSurfaceTextureListener(this);texture.setVisibility(GONE);
        addView(texture,0,new LayoutParams(-1,-1));
    }
    void showSurface(){
        texture.setVisibility(VISIBLE);
        if(texture.isAvailable())start();
    }
    void hideSurface(){texture.setVisibility(GONE);}
    void attach(MediaPlayer player){
        Surface target=new Surface(texture.getSurfaceTexture());
        try{player.setSurface(target);}finally{target.release();}
    }
    void resize(int side){
        if(ui.motion()==0){super.resize(side);return;}
        if(animation!=null)animation.cancel();
        animation=android.animation.ValueAnimator.ofInt(getWidth()>0?getWidth():small,side);
        animation.setDuration(180);animation.addListener(new android.animation.AnimatorListenerAdapter(){
            public void onAnimationEnd(android.animation.Animator a){
                if(expanded)post(()->requestRectangleOnScreen(new Rect(0,0,getWidth(),getHeight()),false));
            }
        });animation.addUpdateListener(a->{int n=(Integer)a.getAnimatedValue();ViewGroup.LayoutParams lp=getLayoutParams();lp.width=n;lp.height=n;setLayoutParams(lp);});animation.start();
    }
    public void onSurfaceTextureAvailable(SurfaceTexture surface,int w,int h){start();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface,int w,int h){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface){if(expanded)collapse();return true;}
    public void onSurfaceTextureUpdated(SurfaceTexture surface){}
    protected void onDetachedFromWindow(){if(animation!=null)animation.cancel();super.onDetachedFromWindow();}
}
