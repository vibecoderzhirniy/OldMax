package ru.maxold.app;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import static ru.maxold.app.Skin.dp;

final class Metro {
    static int onAccent(){
        int a=Skin.accent;
        return Color.red(a)*299+Color.green(a)*587+Color.blue(a)*114>150000?0xff000000:-1;
    }
    static TextView heading(Context c,String label,int size){
        TextView v=Skin.text(c,label,size,Skin.INK);
        v.setTypeface(Typeface.create("sans-serif-light",0));
        v.setSingleLine();v.setPadding(dp(c,16),0,0,0);return v;
    }
    interface Select {void at(int n);}
    static View pivot(MainActivity c,int active,int previous,Select select){
        HorizontalScrollView scroll=new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);scroll.setHorizontalFadingEdgeEnabled(false);
        LinearLayout row=new LinearLayout(c);
        String[] names={"все","непрочитанные","контакты","профиль","настройки"};
        for(int i=0;i<names.length;i++){
            final int n=i;
            TextView t=heading(c,names[i],24);
            t.setTextColor(i==active?Skin.INK:(Skin.INK&0xffffff)|0x66000000);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setOnClickListener(v->select.at(n));
            row.addView(t,-2,dp(c,48));
        }
        row.addView(new View(c),dp(c,16),1);
        scroll.addView(row);
        scroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
            public void onGlobalLayout(){
                scroll.getViewTreeObserver().removeGlobalOnLayoutListener(this);
                int x=Math.min(row.getChildAt(active).getLeft(),Math.max(0,row.getWidth()-scroll.getWidth()));
                scroll.scrollTo(x,0);
                if(c.motion()!=0 && previous!=active){
                    TranslateAnimation anim=new TranslateAnimation(Math.min(row.getChildAt(previous).getLeft(),Math.max(0,row.getWidth()-scroll.getWidth()))-x,0,0,0);
                    anim.setInterpolator(new DecelerateInterpolator());anim.setDuration(240);row.startAnimation(anim);
                }
            }
        });
        return scroll;
    }
    static Button action(Context c,Runnable run){
        Button b=Skin.button(c,"",Skin.GLASS,0,12);b.setOnClickListener(v->run.run());return b;
    }
    static final class Bar extends LinearLayout {
        final MainActivity ui;
        final LinearLayout more,labels;
        boolean open;
        Bar(MainActivity c,Button[] buttons,String[] names,String icons,String[] menu,Select choose){
            super(c);ui=c;setOrientation(VERTICAL);
            setBackgroundColor(Skin.light?0xffebebeb:0xff141414);
            LinearLayout row=new LinearLayout(c);labels=new LinearLayout(c);
            for(int i=0;i<buttons.length;i++){
                Button b=buttons[i];b.setText("");b.setContentDescription(names[i]);b.setPadding(0,0,0,0);
                b.setBackgroundDrawable(new Glyph(icons.charAt(i)));
                row.addView(b,new LayoutParams(0,-1,1));
                TextView l=Skin.text(c,names[i],11,Skin.INK);l.setGravity(Gravity.CENTER);l.setSingleLine();
                labels.addView(l,new LayoutParams(0,-1,1));
            }
            Button dots=action(c,()->toggle());dots.setContentDescription("ещё");dots.setBackgroundDrawable(new Glyph('.'));
            row.addView(dots,dp(c,44),-1);labels.addView(new View(c),dp(c,44),-1);
            addView(row,-1,dp(c,48));more=new LinearLayout(c);more.setOrientation(VERTICAL);
            more.addView(labels,-1,dp(c,20));
            for(int i=0;i<menu.length;i++){
                final int n=i;
                TextView t=heading(c,menu[i],17);t.setGravity(Gravity.CENTER_VERTICAL);
                t.setOnClickListener(v->{close();choose.at(n);});more.addView(t,-1,dp(c,44));
            }
            addView(more,-1,0);
        }
        boolean close(){if(!open)return false;toggle();return true;}
        void toggle(){
            open=!open;clearAnimation();
            final int from=more.getLayoutParams().height,to=open?dp(ui,108):0;
            Animation a=new Animation(){
                protected void applyTransformation(float t,Transformation tr){
                    more.getLayoutParams().height=from+Math.round((to-from)*t);more.requestLayout();
                }
            };
            a.setInterpolator(new DecelerateInterpolator());a.setDuration(ui.motion()==0?0:200);startAnimation(a);
        }
    }
    static class Glyph extends Drawable{
        final char id;final Paint p=new Paint(1);final Path path=new Path();
        Glyph(char id){this.id=id;}
        public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.exactCenterX(),b.exactCenterY());
            float unit=b.height()/48f;c.scale(unit,unit);
            p.setColor(Skin.INK);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);p.setStrokeCap(Paint.Cap.ROUND);
            if(id!='.')c.drawCircle(0,0,17.25f,p);
            path.reset();
            switch(id){
                case '.':p.setStyle(Paint.Style.FILL);for(int i=-1;i<=1;i++)c.drawCircle(i*7,0,1.8f,p);break;
                case 's':c.drawCircle(-2,-2,6,p);c.drawLine(2,2,9,9,p);break;
                case '+':c.drawLine(0,-9,0,9,p);c.drawLine(-9,0,9,0,p);break;
                case 'm':c.drawRoundRect(new RectF(-3,-10,3,2),3,3,p);c.drawArc(new RectF(-6,-6,6,6),0,180,false,p);c.drawLine(0,6,0,10,p);break;
                case 'a':c.rotate(40);path.moveTo(6,-6);path.lineTo(6,4);path.cubicTo(6,13,-6,13,-6,4);path.lineTo(-6,-5);path.cubicTo(-6,-12,2,-12,2,-5);path.lineTo(2,4);path.cubicTo(2,7,-2,7,-2,4);path.lineTo(-2,-5);break;
                case 'e':c.drawCircle(0,0,10,p);c.drawPoint(-4,-3,p);c.drawPoint(4,-3,p);c.drawArc(new RectF(-5,-4,5,5),25,130,false,p);break;
                case '>':path.moveTo(-9,-8);path.lineTo(10,0);path.lineTo(-9,8);path.lineTo(-6,0);path.close();c.drawLine(-6,0,5,0,p);break;
                case 'h':path.moveTo(-10,0);path.lineTo(0,-9);path.lineTo(10,0);path.moveTo(-7,-2);path.lineTo(-7,8);path.lineTo(7,8);path.lineTo(7,-2);break;
            }
            c.drawPath(path,p);c.restore();
        }
        public void setAlpha(int a){} public void setColorFilter(ColorFilter f){} public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    static Drawable bubble(Context c,boolean mine){
        final int d=dp(c,7),radius=dp(c,AppearanceProfiles.radius(c,2));
        return new Glyph(' '){
            public void draw(Canvas c){
                Rect b=getBounds();p.setColor(mine?Skin.accent:Skin.tonal);
                if(radius==0)c.drawRect(mine?0:d,0,b.right-(mine?d:0),b.bottom,p);else c.drawRoundRect(new RectF(mine?0:d,0,b.right-(mine?d:0),b.bottom),radius,radius,p);
                int x=mine?b.right:0,y=mine?b.bottom:0,s=mine?-d:d;
                path.reset();path.moveTo(x,y);path.lineTo(x+s,y);path.lineTo(x+s,y+s);path.close();c.drawPath(path,p);
            }
        };
    }
    static View pressed;
    static View find(View v,int x,int y){
        if(!v.isShown()||!v.isEnabled())return null;
        Rect r=new Rect();if(!v.getGlobalVisibleRect(r)||!r.contains(x,y))return null;
        if(v instanceof Button || v.getParent() instanceof ListView)return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=g.getChildCount()-1;i>=0;i--){View child=find(g.getChildAt(i),x,y);if(child!=null)return child;}
        }
        return null;
    }
    static void touch(View root,MotionEvent e){
        boolean down=e.getAction()==0;
        if(down)pressed=find(root,(int)e.getX(),(int)e.getY());
        if(pressed==null || !down && e.getAction()!=1 && e.getAction()!=3 && e.getAction()!=2)return;
        float a=down?1:.97f,b=down?.97f:1;
        ScaleAnimation s=new ScaleAnimation(a,b,a,b,1,.5f,1,.5f);
        s.setDuration(down?80:180);s.setFillAfter(down);
        if(!down)s.setInterpolator(new OvershootInterpolator(1.6f));
        pressed.startAnimation(s);if(!down)pressed=null;
    }
    static void exit(ListView list,Runnable done){
        int n=Math.min(10,list.getChildCount());
        for(int i=0;i<n;i++){
            AnimationSet a=new AnimationSet(true);
            a.addAnimation(new TranslateAnimation(1,0,1,-.38f,1,0,1,0));a.addAnimation(new AlphaAnimation(1,0));
            a.setInterpolator(new AccelerateInterpolator());a.setDuration(145);a.setStartOffset(i*24);a.setFillAfter(true);
            list.getChildAt(i).startAnimation(a);
        }
        list.setEnabled(false);list.postDelayed(()->{if(list.getWindowToken()!=null)done.run();},145+24*Math.max(0,n-1));
    }
}