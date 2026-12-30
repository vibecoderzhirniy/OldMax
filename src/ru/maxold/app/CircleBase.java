package ru.maxold.app;

import android.graphics.*;
import android.media.MediaPlayer;
import android.view.*;
import android.widget.*;

/** Round video bubble shared by SurfaceView (2.3) and TextureView (4.0+). */
abstract class CircleBase extends FrameLayout {
    interface Source { String open() throws Exception; }
    static CircleBase active;
    final MainActivity ui;
    final Source source;
    final int small, large, background;
    final long duration;
    final ImageView poster;
    final View overlay;
    MediaPlayer player;
    boolean expanded, ready;
    int generation;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final RectF rect=new RectF();
    final Path path=new Path();
    final boolean low;
    long lastSecond=-1;String clock="";

    CircleBase(MainActivity ui,String posterUrl,long duration,int small,int large,int background,Source source){
        super(ui);
        this.ui=ui;low=Micro.lowMemory(ui);this.duration=duration;this.small=small;this.large=large;this.background=background;this.source=source;
        poster=new ImageView(ui){
            protected void onDraw(Canvas c){
                if(!(getDrawable() instanceof android.graphics.drawable.BitmapDrawable))return;
                Bitmap b=((android.graphics.drawable.BitmapDrawable)getDrawable()).getBitmap();
                if(b==null || b.isRecycled())return;
                BitmapShader shader=new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                float scale=Math.max(getWidth()/(float)b.getWidth(),getHeight()/(float)b.getHeight());
                Matrix matrix=new Matrix();matrix.setScale(scale,scale);
                matrix.postTranslate((getWidth()-scale*b.getWidth())/2,(getHeight()-scale*b.getHeight())/2);
                shader.setLocalMatrix(matrix);paint.setShader(shader);paint.setStyle(Paint.Style.FILL);
                c.drawCircle(getWidth()/2f,getHeight()/2f,getWidth()/2f,paint);paint.setShader(null);
            }
        };
        if(posterUrl!=null)Photos.show(ui,posterUrl,poster);
        addView(poster,new LayoutParams(-1,-1));
        overlay=new View(ui){
            protected void onDraw(Canvas c){
                float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y),stroke=Skin.dp(ui,3);
                paint.setStyle(Paint.Style.FILL);paint.setColor(background);
                path.reset();path.setFillType(Path.FillType.EVEN_ODD);
                path.addRect(0,0,getWidth(),getHeight(),Path.Direction.CW);path.addCircle(x,y,r,Path.Direction.CW);
                c.drawPath(path,paint);
                rect.set(x-r+stroke/2,y-r+stroke/2,x+r-stroke/2,y+r-stroke/2);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(Aero.active()?0xffb3ddff:Skin.mix(background,Skin.accent,35));c.drawArc(rect,-90,360,false,paint);
                if(ready && player!=null){
                    try{paint.setColor(-1);c.drawArc(rect,-90,360f*player.getCurrentPosition()/Math.max(1,player.getDuration()),false,paint);}catch(Exception ignored){}
                    postInvalidateDelayed(low?160:50);
                }
                paint.setStyle(Paint.Style.FILL);
                if(!ready){paint.setColor(0x88000000);c.drawCircle(x,y,Skin.dp(ui,20),paint);paint.setColor(-1);
                    if(expanded){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);float d=Skin.dp(ui,12);rect.set(x-d,y-d,x+d,y+d);c.drawArc(rect,(android.os.SystemClock.uptimeMillis()%900)*.4f,250,false,paint);postInvalidateDelayed(low?120:35);}
                    else{path.reset();path.moveTo(x-Skin.dp(ui,5),y-Skin.dp(ui,9));path.lineTo(x+Skin.dp(ui,9),y);path.lineTo(x-Skin.dp(ui,5),y+Skin.dp(ui,9));path.close();c.drawPath(path,paint);}
                }
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xaa000000);
                float h=Skin.dp(ui,24),w=Skin.dp(ui,54);rect.set(x-w/2,getHeight()-h-Skin.dp(ui,8),x+w/2,getHeight()-Skin.dp(ui,8));c.drawRoundRect(rect,h/2,h/2,paint);
                long seconds=duration/1000;try{if(ready)seconds=player.getCurrentPosition()/1000;}catch(Exception ignored){}
                paint.setColor(-1);paint.setTextSize(Skin.dp(ui,12));paint.setTextAlign(Paint.Align.CENTER);if(lastSecond!=seconds){lastSecond=seconds;clock=String.format(java.util.Locale.US,"%d:%02d",seconds/60,seconds%60);}c.drawText(clock,x,rect.centerY()+Skin.dp(ui,4),paint);
            }
        };
        addView(overlay,new LayoutParams(-1,-1));
        setContentDescription("Видеосообщение. Нажмите для просмотра");setOnClickListener(v->{if(expanded)collapse();else expand();});
    }

    private void expand(){
        if(active!=null && active!=this)active.collapse();
        VoicePlay.stop();active=this;expanded=true;ready=false;generation++;
        resize(large);showSurface();overlay.invalidate();
    }

    abstract void showSurface();
    abstract void hideSurface();
    abstract void attach(MediaPlayer player)throws Exception;
    void resize(int side){
        ViewGroup.LayoutParams lp=getLayoutParams();lp.width=lp.height=side;setLayoutParams(lp);
        if(expanded)post(()->{if(expanded)requestRectangleOnScreen(new Rect(0,0,getWidth(),getHeight()),false);});
    }
    void collapse(){
        release();resize(small);overlay.invalidate();
    }
    void release(){
        generation++;expanded=false;ready=false;if(active==this)active=null;
        if(player!=null){player.release();player=null;}
        hideSurface();poster.setVisibility(VISIBLE);
    }

    void start(){
        if(!expanded||player!=null)return;
        final int request=++generation;
        new Thread(()->{
            try{
                String url=source.open();
                ui.runOnUiThread(()->{
                    if(!expanded||generation!=request)return;
                    if(!ui.foreground){collapse();return;}
                    try{
                        player=new MediaPlayer();attach(player);
                        player.setDataSource(url);
                        player.setOnPreparedListener(p->{
                            if(player!=p)return;
                            if(!ui.foreground){collapse();return;}
                            try{
                                p.start();ready=true;poster.setVisibility(GONE);overlay.invalidate();
                                requestRectangleOnScreen(new Rect(0,0,getWidth(),getHeight()),false);
                            }catch(RuntimeException e){fail();}
                        });
                        player.setOnCompletionListener(p->{if(player==p)collapse();});
                        player.setOnErrorListener((p,what,extra)->{if(player==p)fail();return true;});
                        player.prepareAsync();
                    }catch(Exception e){fail();}
                });
            }catch(Exception e){ui.runOnUiThread(()->{if(generation==request)fail();});}
        }).start();
    }
    private void fail(){collapse();Toast.makeText(ui,"Не удалось воспроизвести кружок",Toast.LENGTH_SHORT).show();}
    protected void onDetachedFromWindow(){release();super.onDetachedFromWindow();}
    protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(visibility!=VISIBLE&&expanded)collapse();
    }
}
