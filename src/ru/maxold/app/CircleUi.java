package ru.maxold.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.hardware.Camera;
import android.media.*;
import android.net.Uri;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.Locale;
import static ru.maxold.app.Skin.dp;

/** Круглые экраны записи и просмотра кружков. */
final class CircleUi {
    private static final int BACK=0xff10161d, BLUE=0xff2f8aad;

    /** Затемнение с круглым окном и дугой прогресса: работает поверх SurfaceView и на 2.3. */
    static final class Mask extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path hole=new Path();final RectF arc=new RectF();
        float cx,cy,radius,progress;
        Runnable sized;
        Mask(Context c){super(c);}
        protected void onSizeChanged(int w,int h,int ow,int oh){
            cx=w/2f;cy=h*.43f;radius=Math.min(w,h*.62f)*.43f;
            hole.reset();hole.setFillType(Path.FillType.EVEN_ODD);
            hole.addRect(0,0,w,h,Path.Direction.CW);
            hole.addCircle(cx,cy,radius,Path.Direction.CW);
            if(sized!=null)post(sized);
        }
        protected void onDraw(Canvas c){
            p.setStyle(Paint.Style.FILL);p.setColor(BACK);c.drawPath(hole,p);
            float in=radius+dp(getContext(),3);
            arc.set(cx-in,cy-in,cx+in,cy+in);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(dp(getContext(),3));
            p.setColor(0x55ffffff);c.drawArc(arc,0,360,false,p);
            p.setColor(Skin.accent);
            c.drawArc(arc,-90,360*progress,false,p);
        }
    }

    static final class Icon extends View {
        char kind;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context c,char k,String label){super(c);kind=k;setContentDescription(label);setClickable(true);}
        protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),u=Math.min(w,h)/48f;
            c.save();c.translate(w/2,h/2);c.scale(u,u);
            if(kind=='s' || kind=='c'){
                p.setStyle(Paint.Style.FILL);p.setColor(kind=='s'?Skin.accent:0xaa000000);c.drawCircle(0,0,23,p);
            }
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.8f);p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(kind=='d'?0xffd2455a:kind=='p'||kind=='r'?Skin.accent:-1);
            switch(kind){
                case 'd':c.drawRect(-8,-7,8,12,p);c.drawLine(-12,-7,12,-7,p);c.drawLine(-4,-12,4,-12,p);break;
                case 'p':c.drawRoundRect(new RectF(-13,-13,13,13),7,7,p);c.drawLine(-4,-5,-4,5,p);c.drawLine(4,-5,4,5,p);break;
                case 'r':c.drawRoundRect(new RectF(-13,-13,13,13),7,7,p);p.setStyle(Paint.Style.FILL);c.drawCircle(0,0,5,p);break;
                case 's':c.drawLine(0,-10,0,11,p);c.drawLine(0,-10,-8,-2,p);c.drawLine(0,-10,8,-2,p);break;
                case 'c':RectF o=new RectF(-10,-10,10,10);c.drawArc(o,200,130,false,p);c.drawArc(o,20,130,false,p);
                    c.drawLine(9,-6,9,-12,p);c.drawLine(9,-6,3,-6,p);c.drawLine(-9,6,-9,12,p);c.drawLine(-9,6,-3,6,p);break;
                case 'x':c.drawLine(-9,-9,9,9,p);c.drawLine(9,-9,-9,9,p);break;
            }
            c.restore();
        }
    }

    private static Dialog screen(Context c){
        Dialog d=new Dialog(c,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        return d;
    }
    private static TextView pill(Context c){
        TextView t=Skin.text(c,"",16,-1);
        android.graphics.drawable.GradientDrawable g=Skin.flat(0xcc000000);
        g.setCornerRadius(dp(c,18));t.setBackgroundDrawable(g);
        t.setPadding(dp(c,14),dp(c,6),dp(c,14),dp(c,6));
        return t;
    }
    private static void put(FrameLayout root,View v,int w,int h,int gravity,int side,int bottom){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h,gravity);
        p.leftMargin=p.rightMargin=side;p.bottomMargin=bottom;
        root.addView(v,p);
    }

    static final class Recorder implements SurfaceHolder.Callback, Runnable {
        final ChatExtras owner;final MainActivity ui;
        Dialog dialog;Mask mask;SurfaceView surface;TextView time;
        Camera camera;MediaRecorder recorder;CamcorderProfile profile;Camera.Size preview;
        File file;int id,hint,oldOrientation;long started,total;boolean running,paused;
        SurfaceHolder holder;

        Recorder(ChatExtras owner){this.owner=owner;ui=owner.ui;}

        void show(){
            int count=Camera.getNumberOfCameras();
            if(count==0){owner.systemCircle();return;}
            Camera.CameraInfo info=new Camera.CameraInfo();
            for(int i=0;i<count;i++){
                Camera.getCameraInfo(i,info);
                if(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT){id=i;break;}
            }
            File dir=ui.getExternalCacheDir();
            file=new File(dir!=null?dir:ui.getCacheDir(),"circle_rec.mp4");
            oldOrientation=ui.getRequestedOrientation();
            ui.setRequestedOrientation(1);
            dialog=screen(ui);
            FrameLayout root=new FrameLayout(ui);
            surface=new SurfaceView(ui);
            surface.getHolder().setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
            surface.getHolder().addCallback(this);
            root.addView(surface,new FrameLayout.LayoutParams(-1,-1));
            mask=new Mask(ui);mask.sized=this::place;
            root.addView(mask,new FrameLayout.LayoutParams(-1,-1));
            time=pill(ui);
            put(root,time,-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(ui,88));
            int b=dp(ui,56);
            Icon trash=new Icon(ui,'d',"Удалить"),send=new Icon(ui,'s',"Отправить");
            put(root,trash,b,b,Gravity.BOTTOM|Gravity.LEFT,dp(ui,10),dp(ui,12));
            put(root,send,b,b,Gravity.BOTTOM|Gravity.RIGHT,dp(ui,10),dp(ui,12));
            trash.setOnClickListener(v->dialog.dismiss());
            send.setOnClickListener(v->send());
            if(Build.VERSION.SDK_INT>=24){
                Icon pause=new Icon(ui,'p',"Пауза");
                put(root,pause,b,b,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(ui,12));
                pause.setOnClickListener(v->pause(pause));
            }
            if(count>1){
                Icon turn=new Icon(ui,'c',"Сменить камеру (запись начнётся заново)");
                put(root,turn,b,b,Gravity.BOTTOM|Gravity.LEFT,dp(ui,10),dp(ui,78));
                turn.setOnClickListener(v->{
                    release();id=(id+1)%Camera.getNumberOfCameras();
                    if(holder!=null)begin();
                });
            }
            dialog.setContentView(root);
            dialog.setOnDismissListener(d->{release();ui.setRequestedOrientation(oldOrientation);});
            dialog.show();
        }

        void begin(){
            try{
                camera=Camera.open(id);
                Camera.CameraInfo info=new Camera.CameraInfo();
                Camera.getCameraInfo(id,info);
                int degrees=ui.getWindowManager().getDefaultDisplay().getRotation()*90;
                boolean front=info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT;
                camera.setDisplayOrientation(front?(360-(info.orientation+degrees)%360)%360:(info.orientation-degrees+360)%360);
                hint=front?(info.orientation+degrees)%360:(info.orientation-degrees+360)%360;
                profile=Build.VERSION.SDK_INT>=11 && CamcorderProfile.hasProfile(id,4)
                        ?CamcorderProfile.get(id,4):CamcorderProfile.get(id,CamcorderProfile.QUALITY_HIGH);
                Camera.Parameters params=camera.getParameters();
                float aspect=profile.videoFrameWidth/(float)profile.videoFrameHeight,best=Float.MAX_VALUE;
                for(Camera.Size s:params.getSupportedPreviewSizes()){
                    float score=Math.abs(s.width/(float)s.height-aspect)*2000+Math.abs(s.height-480);
                    if(score<best){best=score;preview=s;}
                }
                params.setPreviewSize(preview.width,preview.height);
                camera.setParameters(params);
                camera.setPreviewDisplay(holder);
                camera.startPreview();
                place();
                camera.unlock();
                recorder=new MediaRecorder();
                recorder.setCamera(camera);
                recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
                recorder.setVideoSource(MediaRecorder.VideoSource.CAMERA);
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                recorder.setAudioEncoder(Build.VERSION.SDK_INT>=10?MediaRecorder.AudioEncoder.AAC:MediaRecorder.AudioEncoder.AMR_NB);
                recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
                recorder.setVideoSize(profile.videoFrameWidth,profile.videoFrameHeight);
                recorder.setVideoFrameRate(profile.videoFrameRate);
                recorder.setVideoEncodingBitRate(Math.min(profile.videoBitRate,1200000));
                recorder.setOrientationHint(hint);
                recorder.setMaxDuration(60000);
                recorder.setPreviewDisplay(holder.getSurface());
                recorder.setOutputFile(file.getPath());
                recorder.setOnInfoListener((r,what,extra)->{
                    if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED){total=60000;running=false;}
                });
                recorder.prepare();
                recorder.start();
                started=android.os.SystemClock.elapsedRealtime();total=0;running=true;paused=false;
                mask.removeCallbacks(this);mask.post(this);
            }catch(Exception e){
                android.util.Log.w("OldMaxVideo","circle recorder",e);
                dialog.dismiss();
                owner.systemCircle();
            }
        }

        void place(){
            if(preview==null || mask.radius==0)return;
            int side=(int)(mask.radius*2);
            float aspect=preview.width/(float)preview.height;
            int w=Math.max(side,(int)(side/aspect)),h=Math.max(side,(int)(side*aspect));
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h,Gravity.TOP|Gravity.LEFT);
            p.leftMargin=(int)(mask.cx-w/2f);p.topMargin=(int)(mask.cy-h/2f);
            surface.setLayoutParams(p);
        }

        long elapsed(){return total+(running && !paused?android.os.SystemClock.elapsedRealtime()-started:0);}

        public void run(){
            long ms=Math.min(60000,elapsed());
            time.setText(String.format(Locale.US,"● %02d:%02d.%02d",ms/60000,ms/1000%60,ms/10%100));
            mask.progress=ms/60000f;mask.invalidate();
            if(running)mask.postDelayed(this,50);
        }

        void pause(Icon button){
            if(Build.VERSION.SDK_INT<24 || recorder==null || !running)return;
            try{
                if(paused){recorder.resume();started=android.os.SystemClock.elapsedRealtime();}
                else{total=elapsed();recorder.pause();}
                paused=!paused;button.kind=paused?'r':'p';button.invalidate();
            }catch(Exception ignored){}
        }

        void send(){
            if(recorder==null)return;
            long ms=Math.min(60000,elapsed());
            if(ms<1000){owner.note("Слишком коротко");return;}
            boolean ok=true;
            try{recorder.stop();}catch(RuntimeException e){ok=total==60000;}
            running=false;
            dialog.dismiss();
            if(ok && owner.active())owner.uploadVideo(Uri.fromFile(file),true,(int)ms);
            else owner.note("Запись не получилась");
        }

        void release(){
            running=false;mask.removeCallbacks(this);
            if(recorder!=null){
                try{recorder.stop();}catch(RuntimeException ignored){}
                recorder.release();recorder=null;
            }
            if(camera!=null){
                try{camera.lock();camera.stopPreview();}catch(RuntimeException ignored){}
                camera.release();camera=null;
            }
        }

        public void surfaceCreated(SurfaceHolder h){holder=h;begin();}
        public void surfaceChanged(SurfaceHolder h,int f,int w,int height){}
        public void surfaceDestroyed(SurfaceHolder h){holder=null;release();if(dialog.isShowing())dialog.dismiss();}
    }

    static void play(final MainActivity ui,String url){
        final Dialog dialog=screen(ui);
        final FrameLayout root=new FrameLayout(ui);
        final VideoView video=new VideoView(ui);
        root.addView(video,new FrameLayout.LayoutParams(-1,-1));
        final Mask mask=new Mask(ui);
        root.addView(mask,new FrameLayout.LayoutParams(-1,-1));
        mask.sized=()->{
            int side=(int)(mask.radius*2);
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(side,side,Gravity.TOP|Gravity.LEFT);
            p.leftMargin=(int)(mask.cx-mask.radius);p.topMargin=(int)(mask.cy-mask.radius);
            video.setLayoutParams(p);
        };
        final TextView time=pill(ui);
        put(root,time,-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(ui,28));
        Icon close=new Icon(ui,'x',"Закрыть");
        put(root,close,dp(ui,56),dp(ui,56),Gravity.BOTTOM|Gravity.LEFT,dp(ui,10),dp(ui,16));
        close.setOnClickListener(v->dialog.dismiss());
        mask.setOnClickListener(v->{if(video.isPlaying())video.pause();else video.start();});
        final Runnable tick=new Runnable(){
            public void run(){
                if(!dialog.isShowing())return;
                int all=video.getDuration(),now=video.getCurrentPosition();
                if(all>0){
                    mask.progress=Math.min(1f,now/(float)all);mask.invalidate();
                    time.setText(String.format(Locale.US,"%d:%02d / %d:%02d",now/60000,now/1000%60,all/60000,all/1000%60));
                }
                mask.postDelayed(this,60);
            }
        };
        video.setOnPreparedListener(mp->{
            video.start();
            if(Build.VERSION.SDK_INT>=23){
                final TextView speed=pill(ui);
                speed.setText("1×");
                final float[] s={1f};
                put(root,speed,-2,-2,Gravity.BOTTOM|Gravity.RIGHT,dp(ui,16),dp(ui,28));
                speed.setOnClickListener(v->{
                    s[0]=s[0]>=2f?1f:s[0]+.5f;
                    try{mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(s[0]));speed.setText(s[0]==1.5f?"1.5×":(int)s[0]+"×");}
                    catch(Exception ignored){}
                });
            }
        });
        video.setOnErrorListener((mp,a,b)->{
            String error=VideoProxy.error();
            Toast.makeText(ui,error!=null?error:"Не удалось воспроизвести кружок ("+a+"/"+b+")",Toast.LENGTH_LONG).show();
            dialog.dismiss();
            return true;
        });
        dialog.setOnDismissListener(d->video.stopPlayback());
        dialog.setContentView(root);
        video.setVideoURI(Uri.parse(url));
        dialog.show();
        mask.post(tick);
    }
}
