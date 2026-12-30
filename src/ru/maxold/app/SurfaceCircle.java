package ru.maxold.app;

import android.media.MediaPlayer;
import android.view.*;

/** Gingerbread media decoder. Only the currently playing row owns a Surface. */
final class SurfaceCircle extends CircleBase implements SurfaceHolder.Callback {
    private SurfaceView video;
    SurfaceCircle(MainActivity ui,String poster,long duration,int small,int large,int background,Source source){
        super(ui,poster,duration,small,large,background,source);
    }
    void showSurface(){
        video=new SurfaceView(ui);
        video.getHolder().setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        video.getHolder().addCallback(this);
        addView(video,0,new LayoutParams(-1,-1));
    }
    void hideSurface(){
        if(video==null)return;
        SurfaceView old=video;video=null;
        old.getHolder().removeCallback(this);old.setVisibility(GONE);
        post(()->{if(old.getParent()==this)removeView(old);});
    }
    void attach(MediaPlayer player){player.setDisplay(video.getHolder());}
    public void surfaceCreated(SurfaceHolder holder){if(video!=null&&holder==video.getHolder())start();}
    public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
    public void surfaceDestroyed(SurfaceHolder holder){if(expanded&&video!=null&&holder==video.getHolder())collapse();}
}
