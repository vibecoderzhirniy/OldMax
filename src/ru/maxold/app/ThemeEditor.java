package ru.maxold.app;

import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static ru.maxold.app.Skin.dp;

/** A single HSV surface, no bitmap allocations. Changes stay local until Save. */
final class ThemeEditor extends View {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF square=new RectF(),strip=new RectF();
    private final float[] hsv=new float[3];
    private final float[] pure={0,1,1};
    private final float unit;
    private LinearGradient saturation,value,hue;
    private boolean choosingHue;
    private Runnable refresh;
    private int color;

    private ThemeEditor(MainActivity ui){
        super(ui);unit=getResources().getDisplayMetrics().density;
        setContentDescription("Палитра. Справа оттенок, слева насыщенность и яркость");
    }
    private void select(int argb){
        color=argb;Color.colorToHSV(color,hsv);updateHue();invalidate();
    }
    protected void onSizeChanged(int w,int h,int oldW,int oldH){
        float margin=10*unit;
        square.set(margin,margin,w-52*unit,h-margin);
        strip.set(w-34*unit,margin,w-margin,h-margin);
        if(square.isEmpty())return;
        hue=new LinearGradient(0,strip.top,0,strip.bottom,new int[]{Color.RED,Color.YELLOW,
                Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA,Color.RED},null,Shader.TileMode.CLAMP);
        value=new LinearGradient(0,square.top,0,square.bottom,0,Color.BLACK,Shader.TileMode.CLAMP);
        updateHue();
    }
    private void updateHue(){
        if(square.isEmpty())return;
        pure[0]=hsv[0];
        saturation=new LinearGradient(square.left,0,square.right,0,-1,Color.HSVToColor(pure),Shader.TileMode.CLAMP);
    }
    protected void onDraw(Canvas canvas){
        if(square.isEmpty())return;
        brush.setStyle(Paint.Style.FILL);
        brush.setShader(hue);canvas.drawRect(strip,brush);
        brush.setShader(saturation);canvas.drawRect(square,brush);
        brush.setShader(value);canvas.drawRect(square,brush);
        brush.setShader(null);
        float x=square.left+square.width()*hsv[1],y=square.bottom-square.height()*hsv[2];
        float dy=strip.top+strip.height()*hsv[0]/360;
        brush.setColor(color);canvas.drawCircle(x,y,8*unit,brush);
        brush.setStyle(Paint.Style.STROKE);
        for(int i=0;i<2;i++){
            brush.setColor(i==0?0xb0000000:-1);brush.setStrokeWidth((i==0?4:2)*unit);
            canvas.drawCircle(x,y,8*unit,brush);
            canvas.drawRect(strip.left-2*unit,dy-3*unit,strip.right+2*unit,dy+3*unit,brush);
        }
    }
    private float clamp(float v){return Math.max(0,Math.min(1,v));}
    public boolean onTouchEvent(MotionEvent e){
        if(square.isEmpty())return false;
        int action=e.getAction();
        if(action==MotionEvent.ACTION_DOWN){
            choosingHue=e.getX()>square.right+8*unit;
            getParent().requestDisallowInterceptTouchEvent(true);
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            getParent().requestDisallowInterceptTouchEvent(false);
            if(action==MotionEvent.ACTION_CANCEL)return true;
        }
        if(choosingHue){
            hsv[0]=359.99f*clamp((e.getY()-strip.top)/strip.height());
            updateHue();
        }else{
            hsv[1]=clamp((e.getX()-square.left)/square.width());
            hsv[2]=clamp((square.bottom-e.getY())/square.height());
        }
        int next=Color.HSVToColor(hsv);
        if(next!=color){color=next;refresh.run();}
        invalidate();return true;
    }

    interface Save {void colors(int[] values);}
    static void open(MainActivity ui,Runnable reload){
        int style=Skin.style;
        boolean aero=style==0,material=style==1;
        String[] names=aero?new String[]{"Шапка","Акцент"}:material?new String[]{"Свои","Входящие"}:new String[]{"Акцент"};
        int[] current=aero?new int[]{Aero.base(ui),Aero.accent(ui)}:material?
                new int[]{Skin.primary,Skin.secondary}:new int[]{Skin.accent};
        int[] defaults=aero?new int[]{Aero.BLUE,Aero.AMBER}:material?new int[]{0xff7151bf,0xff6782bf}:
                new int[]{style==2?0xff0078d7:style==3?0xff33b5e5:Skin.dark?0xff2ea6ff:0xff3390ec};
        pick(ui,"Цвета оформления",names,current,defaults,values->{
            SharedPreferences.Editor look=ui.getSharedPreferences("appearance",0).edit();
            if(aero)look.putInt("aeroBase",values[0]).putInt("aeroAccent",values[1]).remove("accent0");
            else if(material){
                SharedPreferences.Editor colors=ui.getSharedPreferences("colors",0).edit();
                if(java.util.Arrays.equals(values,defaults))colors.remove("primary").remove("secondary");
                else colors.putInt("primary",values[0]).putInt("secondary",values[1]);
                colors.apply();look.remove("accent1");
            }else if(style==2)look.putInt("metroAccent",values[0]);
            else if(values[0]==defaults[0])look.remove("accent"+style);
            else look.putInt("accent"+style,values[0]);
            look.apply();Skin.load(ui);reload.run();
        });
    }

    static void pick(MainActivity ui,String title,String[] names,int[] colors,int[] defaults,Save save){
        ThemeEditor field=new ThemeEditor(ui);
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,4,8);
        box.setTag("oldmax-own-style");box.setBackgroundColor(Skin.CARD);
        LinearLayout tabs=new LinearLayout(ui);box.addView(tabs);
        TextView[] chips=new TextView[colors.length];
        android.graphics.drawable.GradientDrawable[] fills=new android.graphics.drawable.GradientDrawable[colors.length];
        int[] selected={0};
        TextView hex=Skin.text(ui,"",14,Skin.INK);hex.setGravity(Gravity.CENTER);
        hex.setTypeface(Typeface.MONOSPACE);
        field.refresh=()->{
            colors[selected[0]]=field.color;
            for(int i=0;i<chips.length;i++){
                TextView chip=chips[i];
                int c=colors[i],ink=Color.red(c)*299+Color.green(c)*587+Color.blue(c)*114>145000?0xff101820:-1;
                chip.setTextColor(ink);
                boolean checked=selected[0]==i;
                if(chip.getText().length()==0||checked!=chip.isSelected()){
                    chip.setSelected(checked);chip.setText((checked?"✓  ":"")+names[i]);
                    fills[i].setStroke(dp(ui,1),checked?Skin.INK:Skin.LINE);
                }
                fills[i].setColor(c);
            }
            hex.setText(String.format(Locale.US,"#%06X",field.color&0xffffff));
        };
        for(int i=0;i<chips.length;i++){
            final int index=i;
            TextView chip=chips[i]=Skin.text(ui,"",14,-1);chip.setGravity(Gravity.CENTER);chip.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(ui,38),1);lp.setMargins(3,0,3,0);
            tabs.addView(chip,lp);
            fills[i]=Flat.box(ui,colors[i],Flat.holo()?2:7,Skin.LINE);chip.setBackgroundDrawable(fills[i]);
            chip.setOnClickListener(v->{selected[0]=index;field.select(colors[index]);field.refresh.run();});
        }
        int h=Math.max(dp(ui,128),Math.min(dp(ui,215),ui.getResources().getDisplayMetrics().heightPixels-dp(ui,285)));
        box.addView(field,new LinearLayout.LayoutParams(-1,h));
        box.addView(hex,new LinearLayout.LayoutParams(-1,dp(ui,26)));
        field.select(colors[0]);field.refresh.run();
        ScrollView scroll=new ScrollView(ui);scroll.addView(box);
        android.app.AlertDialog dialog=Skin.dialog(ui).setTitle(title).setView(scroll)
            .setPositiveButton("Сохранить",(d,i)->save.colors(colors))
            .setNegativeButton("Отмена",null).setNeutralButton("Сброс",null).create();
        dialog.show();
        dialog.getButton(-3).setOnClickListener(v->{
            System.arraycopy(defaults,0,colors,0,colors.length);
            field.select(colors[selected[0]]);field.refresh.run();
        });
    }
}
