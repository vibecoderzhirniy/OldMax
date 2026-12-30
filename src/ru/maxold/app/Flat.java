package ru.maxold.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.View;
import static ru.maxold.app.Skin.dp;

/** Стили Holo (3) и Telegram/MAX (4), а также тёмные варианты Aero и Material. */
final class Flat {
    static boolean holo(){ return Skin.style==3; }

    static void palette(Context c){
        android.content.SharedPreferences p=c.getSharedPreferences("appearance",0);
        Skin.style=p.getInt("style",Skin.metro?2:Skin.material?1:0);
        Skin.modern=Skin.style>=3;
        if(Skin.metro){ Skin.dark=!Skin.light; }
        else{
            Skin.dark=Micro.on(c,"autoNight")?Micro.night():p.getBoolean("dark"+Skin.style,Skin.modern);
            Skin.light=!Skin.dark;
        }
        boolean d=Skin.dark;
        if(Skin.modern){
            boolean h=holo();
            Skin.material=false;Skin.custom=false;
            Skin.BG=h?(d?0xff101418:0xfff5f5f5):(d?0xff17212b:0xffffffff);
            Skin.BAR=h?(d?0xff1a1a1a:0xffeeeeee):(d?0xff212d3b:0xffffffff);
            Skin.CARD=h?(d?0xff222222:0xffffffff):(d?0xff1d2733:0xfff1f3f6);
            Skin.LINE=h?(d?0x22ffffff:0x1f000000):(d?0xff101820:0xffe6e9ed);
            Skin.CHAT=h?Skin.BG:(d?0xff0e1621:0xffe7eef7);
            Skin.IN=h?(d?0xff2a2f35:0xffffffff):(d?0xff182533:0xffffffff);
            Skin.OUT=h?(d?0xff163a4a:0xffd9f3fe):(d?0xff2b5278:0xffd6ebff);
            Skin.INK=h?(d?0xfff2f2f2:0xff1a1a1a):(d?0xfff5f5f5:0xff111111);
            Skin.FADED=h?(d?0xffaaaaaa:0xff666666):0xff7d8b99;
            Skin.RED=d?0xffff867e:0xffc62828;
            Skin.accent=h?0xff33b5e5:(d?0xff2ea6ff:0xff3390ec);
            Skin.accent=p.getInt("accent"+Skin.style,Skin.accent);Skin.primary=Skin.accent;Skin.secondary=Skin.accent;
            Skin.BLUE=Skin.accent;Skin.tonal=Skin.CARD;Skin.ZEBRA=Skin.BG;
        }else if(d && !Skin.metro){
            boolean m=Skin.material;
            Skin.BG=m?0xff141218:0xff121812;
            Skin.ZEBRA=m?0xff1d1b20:0xff182018;
            Skin.CARD=m?0xff2b2930:0xff232d23;
            Skin.BAR=m?0xff211f26:0xff1e2a1c;
            Skin.LINE=0xff39443a;Skin.CHAT=Skin.BG;
            Skin.INK=0xffe8eee4;Skin.FADED=0xff9aa896;Skin.RED=0xffff867e;
            Skin.BLUE=m?0xffd0bcff:0xff8ab4ff;
            Skin.tonal=Skin.CARD;
            if(m)Skin.accent=0xff7f67be;
            else{
                int g=Skin.custom?Skin.primary:0xff5ab033,s=Skin.custom?Skin.secondary:0xff5b8fc4;
                Skin.accent=Skin.mix(g,0,25);
                Skin.GREEN=new int[]{Skin.mix(g,0,30),Skin.mix(g,0,45),Skin.mix(g,0,60),Skin.mix(g,0,50)};
                Skin.GLASS=new int[]{Skin.mix(s,0,55),Skin.mix(s,0,65),Skin.mix(s,0,75),Skin.mix(s,0,68)};
            }
        }else if(!Skin.metro){
            Skin.BAR=Skin.BG;Skin.CARD=-1;Skin.CHAT=Skin.BG;Skin.LINE=0xffdddddd;
        }
        if(Skin.style<2&&p.contains("accent"+Skin.style)){Skin.accent=p.getInt("accent"+Skin.style,Skin.accent);Skin.BLUE=Skin.accent;}
        if(Skin.metro){Skin.CARD=Skin.tonal;Skin.BAR=Skin.BG;Skin.LINE=Skin.dark?0xff333333:0xffcccccc;Skin.CHAT=Skin.BG;}
        if(c instanceof android.app.Activity)
            ((android.app.Activity)c).getWindow().setBackgroundDrawable(new ColorDrawable(Skin.BG));
    }

    static GradientDrawable box(Context c,int fill,int radius,int stroke){
        GradientDrawable g=Skin.flat(fill);
        g.setCornerRadius(dp(c,radius));
        if(stroke!=0)g.setStroke(Math.max(1,dp(c,1)),stroke);
        return g;
    }

    static Drawable glossy(Context c,int[] colors,int radius){
        if(holo()&&Skin.dark&&radius>0&&colors!=Skin.GREEN&&colors!=Skin.WHITE)return c.getResources().getDrawable(R.drawable.holo_card);
        int r=radius==0?0:holo()?2:radius>=10?16:10;
        if(colors==Skin.GREEN)return box(c,Skin.accent,r,0);
        if(colors==Skin.WHITE)return box(c,0xffa53030,r,0);
        if(radius==0)return box(c,Skin.BAR,0,0);
        return box(c,Skin.CARD,r,Skin.LINE);
    }

    static Drawable button(Context c,int[] colors){
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed},box(c,(Skin.accent&0xffffff)|0x4d000000,holo()?2:8,0));
        s.addState(new int[]{},glossy(c,colors,8));
        return s;
    }

    static Drawable bar(Context c){
        if(holo()&&Skin.dark&&Skin.accent==0xff33b5e5)return c.getResources().getDrawable(R.drawable.holo_bar);
        LayerDrawable l=new LayerDrawable(new Drawable[]{Skin.flat(holo()?Skin.accent:Skin.LINE),Skin.flat(Skin.BAR)});
        l.setLayerInset(1,0,0,0,dp(c,holo()?2:1));
        return l;
    }

    /** Заголовок раздела Holo: подпись и сплошная черта под ней. */
    static Drawable header(Context c){
        LayerDrawable l=new LayerDrawable(new Drawable[]{Skin.flat(holo()?Skin.accent:Skin.LINE),Skin.flat(holo()?Skin.BG:Skin.BAR)});
        l.setLayerInset(1,0,0,0,dp(c,holo()?2:1));
        return l;
    }

    /** Строка списка: фон и тонкий разделитель с отступом. */
    static Drawable row(final Context c){
        if(holo())return c.getResources().getDrawable(R.drawable.holo_row);
        final int left=dp(c,holo()?12:72),right=holo()?dp(c,12):0;
        return new Plain(){
            public void draw(Canvas canvas){
                Rect b=getBounds();
                p.setColor(Skin.BG);canvas.drawRect(b,p);
                p.setColor(Skin.LINE);canvas.drawRect(b.left+left,b.bottom-Math.max(1,dp(c,1)),b.right-right,b.bottom,p);
            }
        };
    }

    static Drawable avatar(Context c,int color){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Skin.mix(color,-1,25),color});
        g.setCornerRadius(dp(c,holo()?2:32));
        return g;
    }

    static Drawable bubble(final Context c,final boolean mine){
        final boolean h=holo();
        final int radius=AppearanceProfiles.radius(c,Skin.style);
        if(h&&radius>=2&&radius<=3&&(!mine||Skin.accent==0xff33b5e5)){
            int res=mine?(Skin.dark?R.drawable.holo_tail_out:R.drawable.holo_tail_out_light)
                        :(Skin.dark?R.drawable.holo_tail_in:R.drawable.holo_tail_in_light);
            return c.getResources().getDrawable(res);
        }
        return new Plain(){
            final Path path=new Path();final RectF r=new RectF();
            public void draw(Canvas canvas){
                Rect b=getBounds();r.set(b.left+1,b.top+1,b.right-1,b.bottom-1);
                float big=dp(c,radius),small=dp(c,Math.min(radius,3));
                float br=mine?small:big,bl=mine?big:small;
                path.reset();
                path.addRoundRect(r,new float[]{big,big,big,big,br,br,bl,bl},Path.Direction.CW);
                p.setStyle(Paint.Style.FILL);p.setColor(mine?Skin.OUT:Skin.IN);canvas.drawPath(path,p);
                if(h){
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);
                    p.setColor(mine?Skin.accent:Skin.LINE);canvas.drawPath(path,p);
                    p.setStyle(Paint.Style.FILL);
                    if(mine){p.setColor(Skin.accent);canvas.drawRect(r.left,r.top+big,r.left+dp(c,3),r.bottom-big,p);}
                }
            }
        };
    }

    static GradientDrawable materialBubble(Context c,boolean mine){
        int color=mine?Skin.mix(Skin.primary,Skin.dark?0:-1,Skin.dark?55:76):Skin.mix(Skin.secondary,Skin.dark?0:-1,Skin.dark?70:91);
        int radius=AppearanceProfiles.radius(c,1);float big=dp(c,radius),small=dp(c,Math.min(radius,5));GradientDrawable shape=Skin.flat(color);
        shape.setCornerRadii(new float[]{big,big,big,big,mine?small:big,mine?small:big,mine?big:small,mine?big:small});return shape;
    }

    /** Поле ввода: Holo-подчёркивание с «усиками», в стиле Telegram без рамки. */
    static Drawable field(final Context c){
        if(!holo())return new ColorDrawable(0);
        return new Plain(){
            boolean focus;
            public boolean isStateful(){return true;}
            protected boolean onStateChange(int[] state){
                boolean f=false;
                for(int s:state)if(s==android.R.attr.state_focused)f=true;
                if(f==focus)return false;
                focus=f;invalidateSelf();return true;
            }
            public void draw(Canvas canvas){
                Rect b=getBounds();int w=dp(c,focus?2:1),up=dp(c,4),y=b.bottom-dp(c,2);
                p.setColor(focus?Skin.accent:0xff555555);
                canvas.drawRect(b.left,y-w,b.right,y,p);
                canvas.drawRect(b.left,y-w-up,b.left+w,y,p);
                canvas.drawRect(b.right-w,y-w-up,b.right,y,p);
            }
        };
    }

    static void holoTab(android.widget.Button b,boolean selected,boolean folder,boolean divider){
        Context c=b.getContext();
        int fill=folder?Skin.BAR:Skin.dark?0xff262626:0xffe3e6e8;
        b.setTextColor(selected?(folder?(Skin.dark?Skin.accent:0xff007ca6):Skin.INK):Skin.dark?0xff888888:0xff58636a);
        b.setTypeface(Typeface.create("sans-serif-condensed",selected?1:0));
        b.setTextSize(12);
        b.setMinHeight(dp(c,folder?34:42));b.setMinimumHeight(dp(c,folder?34:42));
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},Skin.flat(0xff0099cc));
        LayerDrawable layers=new LayerDrawable(new Drawable[]{Skin.flat(selected?Skin.accent:fill),Skin.flat(fill)});
        layers.setLayerInset(1,0,0,0,dp(c,selected?(folder?2:4):0));
        // A one-pixel separator is drawn as a compound drawable to keep each tab a single view.
        if(divider){
            GradientDrawable line=Skin.flat(Skin.LINE);line.setBounds(0,0,dp(c,1),dp(c,24));
            b.setCompoundDrawables(line,null,null,null);
        }
        states.addState(new int[]{},layers);b.setBackgroundDrawable(states);
        Skin.pad(b,0,folder?10:0);
    }
    static Drawable reply(Context c){
        GradientDrawable stripe=box(c,Skin.accent,1,0);
        GradientDrawable panel=box(c,Aero.active()?0x33002140:0x1a000000,2,Aero.active()?0x66ffffff:0);
        return new LayerDrawable(new Drawable[]{panel,stripe}){
            protected void onBoundsChange(Rect b){
                super.onBoundsChange(b);stripe.setBounds(b.left,b.top,b.left+dp(c,3),b.bottom);
            }
        };
    }
    static void checkbox(android.widget.CheckBox box){
        if(!holo())return;
        Context c=box.getContext();
        StateListDrawable states=new StateListDrawable();
        GradientDrawable frame=box(c,0,2,Skin.FADED);frame.setSize(dp(c,22),dp(c,22));
        states.addState(new int[]{android.R.attr.state_checked},Lucide.icon(c,"check",Skin.accent,22));
        states.addState(new int[]{},frame);box.setButtonDrawable(states);
        box.setTextColor(Skin.INK);
    }
    static Drawable tab(Context c,boolean selected){
        LayerDrawable layers=new LayerDrawable(new Drawable[]{Skin.flat(selected?Skin.accent:Skin.LINE),Skin.flat(Skin.BAR)});
        layers.setLayerInset(1,0,0,0,dp(c,selected?3:1));return layers;
    }

    static void setting(android.widget.Button button,boolean danger){
        final Context c=button.getContext();button.setTag("oldmax-own-style");
        button.setGravity(android.view.Gravity.LEFT|android.view.Gravity.CENTER_VERTICAL);
        button.setTextColor(danger?Skin.RED:Skin.INK);button.setTextSize(15);
        button.setMinHeight(dp(c,48));button.setMinimumHeight(dp(c,48));
        button.setSingleLine(false);button.setMaxLines(2);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},box(c,Skin.mix(Skin.CARD,Skin.accent,25),0,0));
        LayerDrawable separator=new LayerDrawable(new Drawable[]{Skin.flat(Skin.LINE),Skin.flat(Skin.BG)});
        separator.setLayerInset(1,0,0,0,dp(c,1));
        states.addState(new int[]{},separator);button.setBackgroundDrawable(states);
        button.setPadding(dp(c,12),dp(c,6),dp(c,12),dp(c,6));
        String icon=settingIcon(button.getText().toString(),danger);
        button.setCompoundDrawablePadding(dp(c,15));button.setCompoundDrawables(Lucide.icon(c,icon,danger?Skin.RED:Skin.dark?0xffe0e0e0:Skin.FADED,24),null,null,null);
    }
    static String settingIcon(String text,boolean danger){
        String icon="settings";
        if(text.contains("Тема")||text.contains("тёмная")||text.contains("светлая"))icon=Skin.dark?"moon":"sun";
        else if(text.contains("Стиль")||text.contains("Цвет"))icon="palette";
        else if(text.contains("Профили"))icon="layers";
        else if(text.contains("Микрофункции")||text.contains("Жесты"))icon="sliders-horizontal";
        else if(text.contains("Офлайн"))icon="wifi-off";
        else if(text.contains("Фото")||text.contains("картинок"))icon="image";
        else if(text.contains("Время"))icon="clock";
        else if(text.contains("истори"))icon="history";
        else if(text.contains("Уведомлен"))icon="bell";
        else if(text.contains("звонка"))icon="handset";
        else if(text.equals("Снег"))icon="snow";
        else if(text.contains("Анимации"))icon="gauge";
        else if(text.contains("Развёрнутый"))icon="file-text";
        else if(text.contains("Избранное"))icon="bookmark";
        else if(text.contains("Чаты"))icon="message-circle";
        else if(text.contains("Контакты"))icon="users";
        else if(text.contains("Архив"))icon="archive";
        else if(danger)icon="log-out";
        return icon;
    }

    static void composerIcon(android.widget.Button button, final char kind, String label){
        String icon=kind=='a'?"paperclip":kind=='e'?"smile":kind=='c'?"camera":kind=='m'?"mic":kind=='n'?"pencil":"send";
        actionIcon(button,icon,label,kind=='s'||kind=='n',kind=='n',Skin.accent);
    }

    static void actionIcon(android.widget.Button button,String icon,String label,boolean filled,boolean large,int color){
        Context c=button.getContext();button.setTag("oldmax-own-style");final Path path=Lucide.path(icon);
        button.setText("");button.setContentDescription(label);button.setPadding(0,0,0,0);
        button.setMinWidth(dp(c,44));button.setMinimumWidth(dp(c,44));button.setMinHeight(dp(c,44));button.setMinimumHeight(dp(c,44));
        button.setBackgroundDrawable(new Plain(){
            public boolean isStateful(){return true;}
            protected boolean onStateChange(int[] state){invalidateSelf();return true;}
            public void draw(Canvas canvas){
                Rect b=getBounds();float x=b.exactCenterX(),y=b.exactCenterY(),radius=Math.min(b.width(),b.height())/2f-dp(c,2);boolean pressed=false;for(int state:getState())if(state==android.R.attr.state_pressed)pressed=true;
                p.setStyle(Paint.Style.FILL);p.setColor(filled?Skin.accent:pressed?(holo()?0x4433b5e5:(Skin.accent&0xffffff)|0x4d000000):0);
                if(filled&&pressed)p.setColor(Skin.mix(Skin.accent,Skin.CARD,25));
                if(holo())canvas.drawRect(b.left,b.top,b.right,b.bottom,p);else canvas.drawCircle(x,y,radius,p);
                Lucide.drawPath(canvas,path,p,x,y,dp(c,large?26:24)/24f,filled?-1:color);
            }
        });
    }

    static class Plain extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        public void draw(Canvas c){}
        public void setAlpha(int a){}
        public void setColorFilter(ColorFilter f){}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    /** Прямоугольный переключатель Holo с I / O. */
    static final class Switch extends View {
        boolean on;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Switch(Context c,boolean value){super(c);on=value;}
        protected void onMeasure(int w,int h){setMeasuredDimension(dp(getContext(),64),dp(getContext(),28));}
        protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight(),d=dp(getContext(),2);
            if(!holo()&&!Skin.metro){
                p.setColor(on?Skin.accent:Skin.LINE);c.drawRoundRect(new RectF(0,d,w,h-d),h/2f,h/2f,p);
                p.setColor(-1);c.drawCircle(on?w-h/2f:h/2f,h/2f,h/2f-d*2,p);return;
            }
            p.setColor(0xff3d3d3d);c.drawRect(0,0,w,h,p);
            p.setColor(Skin.dark?0xff2a2a2a:0xffd3d9dc);c.drawRect(1,1,w-1,h-1,p);
            int x=on?w/2:d;
            p.setColor(on?(Skin.modern?Skin.accent:0xff29b6f6):0xff666666);
            c.drawRect(x,d,x+w/2-d,h-d,p);
            p.setColor(-1);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(h*.5f);
            c.drawText(on?"I":"O",x+(w/2-d)/2f,h*.68f,p);
        }
    }
}
