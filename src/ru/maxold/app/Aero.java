package ru.maxold.app;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Lightweight glass resources and settings rows for both Aero variants. */
final class Aero {
    static final int BLUE=0xff1d75d8,AMBER=0xfff57c00;
    static int base(Context c){return c.getSharedPreferences("appearance",0).getInt("aeroBase",BLUE);}
    static int accent(Context c){return c.getSharedPreferences("appearance",0).getInt("aeroAccent",AMBER);}
    static boolean active(){return Skin.style==0&&!Skin.metro&&!Skin.material;}
    static int darkResource(int res){if(!Skin.dark)return res;if(res==R.drawable.aero_header)return R.drawable.aero_header_dark;if(res==R.drawable.aero_blue)return R.drawable.aero_blue_dark;if(res==R.drawable.aero_amber)return R.drawable.aero_amber_dark;if(res==R.drawable.aero_avatar)return R.drawable.aero_avatar_dark;if(res==R.drawable.aero_card)return R.drawable.aero_card_dark;if(res==R.drawable.aero_screen)return R.drawable.aero_screen_dark;if(res==R.drawable.aero_search)return R.drawable.aero_search_dark;if(res==R.drawable.aero_row)return R.drawable.aero_row_dark;if(res==R.drawable.aero_divider)return R.drawable.aero_divider_dark;return res;}
    static Drawable colored(Context c,int color,int radius,boolean dark){int top=Skin.mix(color,-1,dark?22:47),bottom=Skin.mix(color,0,dark?38:4);GradientDrawable body=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});body.setDither(true);body.setCornerRadius(Skin.dp(c,radius));body.setStroke(Skin.dp(c,1),Skin.mix(color,0,35));GradientDrawable rim=Flat.box(c,0,Math.max(0,radius-1),dark?0x33ffffff:0x66ffffff);GradientDrawable reflection=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{dark?0x35ffffff:0x80ffffff,0x1affffff,0});reflection.setDither(true);reflection.setCornerRadius(Skin.dp(c,Math.max(0,radius-2)));ClipDrawable clip=new ClipDrawable(reflection,Gravity.TOP,ClipDrawable.VERTICAL);LayerDrawable layer=new LayerDrawable(new Drawable[]{body,rim,clip});int inset=Skin.dp(c,1);layer.setLayerInset(1,inset,inset,inset,inset);layer.setLayerInset(2,inset*2,inset*2,inset*2,0);clip.setLevel(5000);return layer;}
    static int ink(int color,boolean dark){
        int luma=Color.red(color)*299+Color.green(color)*587+Color.blue(color)*114;
        if(color==BLUE||color==AMBER)return -1;
        return luma>(dark?164000:136000)?0xff102a43:-1;
    }
    static Drawable xml(Context c,int id){
        return shine(c.getResources().getDrawable(id));
    }
    static Drawable shine(Drawable d){
        d=d.mutate();
        d.setDither(true);
        if(d instanceof LayerDrawable){
            Drawable shine=((LayerDrawable)d).findDrawableByLayerId(R.id.aero_horizon);
            if(shine!=null)shine.setLevel(5000);
        }
        return d;
    }
    static Drawable drawable(Context c,int resource){
        if(active()){
            boolean warm=resource==R.drawable.aero_amber||resource==R.drawable.aero_send;
            boolean primary=resource==R.drawable.aero_header||resource==R.drawable.aero_lens||resource==R.drawable.aero_mic||resource==R.drawable.aero_avatar;
            if(warm||primary){
                int color=warm?accent(c):base(c);
                if(color!=(warm?AMBER:BLUE)){
                    int radius=resource==R.drawable.aero_header?0:resource==R.drawable.aero_mic||resource==R.drawable.aero_send?24:resource==R.drawable.aero_lens?8:10;
                    return colored(c,color,radius,Skin.dark);
                }
            }
            resource=darkResource(resource);
        }
        return xml(c,resource);
    }
    static void glass(View v,int resource){v.setBackgroundDrawable(drawable(v.getContext(),resource));}
    static void press(View v,int id){
        Drawable normal=drawable(v.getContext(),id);
        Drawable pressed=drawable(v.getContext(),id);
        pressed.setColorFilter(0x44204466,android.graphics.PorterDuff.Mode.SRC_ATOP);
        StateListDrawable state=new StateListDrawable();
        state.addState(new int[]{android.R.attr.state_pressed},pressed);
        state.addState(new int[]{},normal);
        v.setBackgroundDrawable(state);
        state.setLevel(5000);
    }
    static void button(Button b,boolean selected){
        Context c=b.getContext();
        press(b,selected?R.drawable.aero_amber:R.drawable.aero_blue);
        int color=selected?ink(accent(c),Skin.dark):Skin.dark?-1:0xff0f2942;
        b.setTextColor(color);
        b.setShadowLayer(1.5f,0,1.5f,color==-1?selected?0xb33d1400:0x88002b59:0x66ffffff);
        b.setMinWidth(0);b.setMinimumWidth(0);
        b.setMinHeight(Skin.dp(c,36));b.setMinimumHeight(Skin.dp(c,36));
    }
    static void icon(Button b,String name,String label,int id){
        Context c=b.getContext();
        int size=Skin.dp(c,40);
        b.setContentDescription(label);b.setText("");
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinimumHeight(0);b.setMinHeight(0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(size,size);
        lp.setMargins(Skin.dp(c,2),0,Skin.dp(c,2),0);b.setLayoutParams(lp);
        press(b,id);
        int color=ink(id==R.drawable.aero_send?accent(c):base(c),Skin.dark);
        b.setCompoundDrawables(Lucide.icon(c,name,color,22),null,null,null);
        b.setPadding(Skin.dp(c,9),0,0,0);
    }
    static Drawable bubble(Context c,boolean mine,boolean dark,int primary,int radius){
        int res=mine?(dark?R.drawable.aero_out_dark:R.drawable.aero_out):(dark?R.drawable.aero_in_dark:R.drawable.aero_in);
        LayerDrawable layers=(LayerDrawable)xml(c,res);
        if(mine&&primary!=BLUE){
            layers=(LayerDrawable)colored(c,primary,radius,dark);
        }
        if(radius!=15||mine&&primary!=BLUE){
            for(int i=0;i<2;i++){
                float r=Skin.dp(c,Math.max(0,radius-i)),small=Math.min(r,Skin.dp(c,4));
                float left=mine?r:small,right=mine?small:r;
                ((GradientDrawable)layers.getDrawable(i)).setCornerRadii(new float[]{r,r,r,r,right,right,left,left});
            }
        }
        return layers;
    }
    static void group(Context c,LinearLayout target,String label){
        boolean h=Flat.holo();
        TextView heading=Skin.text(c,h?label.toUpperCase(new java.util.Locale("ru")):label,h?12:14,Skin.BLUE);
        heading.setTypeface(android.graphics.Typeface.create(h?"sans-serif-condensed":"sans-serif",1));
        Skin.pad(heading,h?6:4,h?12:8);target.addView(heading);
        if(h){
            View line=new View(c);line.setBackgroundColor(Skin.accent);
            target.addView(line,new LinearLayout.LayoutParams(-1,Skin.dp(c,2)));
        }
    }
    static void row(LinearLayout card,Button source){
        Context c=card.getContext();
        boolean h=Flat.holo();
        String text=source.getText().toString();
        int colon=text.indexOf(": ");
        String title=colon<0?text:text.substring(0,colon),value=colon<0?"":text.substring(colon+2);
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.holo_press);
        row.setMinimumHeight(Skin.dp(c,h?44:46));Skin.pad(row,h?5:7,h?12:8);
        ImageView icon=new ImageView(c);
        int tint=h?(Skin.dark?0xffe0e0e0:0xff46545e):Skin.dark?Skin.INK:Skin.BLUE;
        icon.setImageDrawable(Lucide.icon(c,Flat.settingIcon(title,false),tint,h?24:19));
        if(active()){glass(icon,R.drawable.aero_avatar);Skin.pad(icon,4,4);if(Skin.BAR!=BLUE)icon.setImageDrawable(Lucide.icon(c,Flat.settingIcon(title,false),ink(Skin.BAR,Skin.dark),19));}
        int side=Skin.dp(c,h?24:29);
        row.addView(icon,new LinearLayout.LayoutParams(side,side));
        TextView name=Skin.text(c,title,h?15:14,Skin.INK);
        name.setPadding(Skin.dp(c,h?12:8),0,Skin.dp(c,4),0);
        row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        boolean binary=(h||"Снег".equals(title))&&("вкл".equals(value)||"выкл".equals(value));
        Flat.Switch toggle=binary?new Flat.Switch(c,"вкл".equals(value)):null;
        TextView setting=Skin.text(c,value,h?13:12,h?(Skin.dark?0xffb0b0b0:0xff006b91):Skin.FADED);
        setting.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        setting.setMaxWidth(c.getResources().getDisplayMetrics().widthPixels*43/100);
        if(binary)row.addView(toggle);
        else if(value.isEmpty()){
            setting.setCompoundDrawables(null,null,Lucide.icon(c,"chevron-right",Skin.dark?0xff8ab4e8:0xff5a82ad,17),null);
            row.addView(setting);
        }else row.addView(setting);
        row.setOnClickListener(v->{
            source.performClick();
            String current=source.getText().toString();int split=current.indexOf(": ");
            if(split<0)return;
            String next=current.substring(split+2);
            if(binary){toggle.on="вкл".equals(next);toggle.invalidate();}
            else setting.setText(next);
        });
        if(card.getChildCount()>0){
            View divider=new View(c);
            if(active())glass(divider,R.drawable.aero_divider);else divider.setBackgroundColor(Skin.LINE);
            card.addView(divider,new LinearLayout.LayoutParams(-1,active()?2:Skin.dp(c,1)));
        }
        card.addView(row);
    }
}
