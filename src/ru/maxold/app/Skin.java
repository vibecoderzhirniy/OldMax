package ru.maxold.app;

import android.content.Context;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Оформление: глянцевые зелёные панели (ICQ) и голубое стекло (Aero). */
final class Skin {
    static int INK = 0xff263222, FADED = 0xff6c7f66, RED = 0xffd2491c;
    static int BG = 0xffeef7e8, ZEBRA = 0xfff4faf0, BLUE = 0xff2a5db0;
    private static final int[] ORIGINAL = {0xffcdf2b4, 0xff8fd864, 0xff5ab033, 0xff79c64e};
    private static final int[] ICE = {0xffe9f4fe, 0xffc3def7, 0xff93c3ee, 0xffb6d8f6};
    static int[] GREEN = ORIGINAL, GLASS = ICE;
    static int primary, secondary;
    static boolean custom, material, metro, light;
    static int accent, tonal;
    static int style, CARD, BAR, CHAT, LINE, IN, OUT;
    static boolean dark, modern;

    static GradientDrawable shape(Context c, int resource, int color) {
        GradientDrawable d = (GradientDrawable)c.getResources().getDrawable(resource).mutate();
        d.setColor(color);
        return d;
    }

    static GradientDrawable flat(int color){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        return d;
    }

    static android.graphics.drawable.Drawable field(Context c) {
        if(modern)return Flat.field(c);
        if(metro){
            android.graphics.drawable.StateListDrawable d=new android.graphics.drawable.StateListDrawable();
            GradientDrawable focus=flat(BG), idle=flat(BG);
            focus.setStroke(dp(c,2),accent);idle.setStroke(dp(c,2),FADED);
            d.addState(new int[]{android.R.attr.state_focused},focus);d.addState(new int[]{},idle);
            return d;
        }
        return material ? shape(c,R.drawable.m3_surface,dark?CARD:mix(secondary,-1,83))
                : glossy(c,new int[]{0xffeeeeee,0xffffffff},6,0xff7fbf6a);
    }

    static int muted() { return material ? mix(accent, BG, 25) : FADED; }

    static GradientDrawable avatar(Context c, int color) {
        if(modern)return (GradientDrawable)Flat.avatar(c,color);
        return material ? shape(c,R.drawable.m3_pill,mix(color,0,20))
                : glossy(c,new int[]{color | 0x00404040,color,color & 0xffc0c0c0,color},6,0xff557766);
    }

    static AlertDialog.Builder dialog(final Context context) {
        final boolean styled=material||metro||modern||dark||Aero.active();
        final Context light = new android.view.ContextThemeWrapper(context,(metro||modern||dark)&&!Skin.light?android.R.style.Theme:android.R.style.Theme_Light);
        return new AlertDialog.Builder(styled?light:context) {
            @Override public AlertDialog create() {
                final AlertDialog dialog = super.create();
                Motion.dialog(dialog,context);
                if(styled)dialog.setOnShowListener(new DialogInterface.OnShowListener() {
                    public void onShow(DialogInterface ignored) { styleDialog(dialog); }
                });
                return dialog;
            }

            @Override public AlertDialog show() {
                AlertDialog dialog = create();
                dialog.show();
                return dialog;
            }
        };
    }

    private static void styleDialog(AlertDialog dialog) {
        Context context = dialog.getContext();
        {
            ListView choices=dialog.getListView();
            if(choices!=null){
                int fill=material?BG:tonal;
                choices.setBackgroundColor(fill);
                choices.setCacheColorHint(fill);
                choices.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                    public boolean onPreDraw(){
                        for(int i=0;i<choices.getChildCount();i++){
                            View v=choices.getChildAt(i);
                            if(v instanceof TextView && ((TextView)v).getCurrentTextColor()!=INK)
                                ((TextView)v).setTextColor(INK);
                        }
                        return true;
                    }
                });
            }
        }
        if(metro||modern||Aero.active()){
            View base=dialogView(dialog,"parentPanel");
            if(base!=null){
                base.setBackgroundColor(tonal);
                styleTree(base);
                for(int id:new int[]{-1,-2,-3}){
                    Button key=dialog.getButton(id);
                    if(key==null)continue;
                    android.view.ViewParent p=key.getParent();
                    while(p instanceof View && p!=base){
                        ((View)p).setBackgroundColor(tonal);p=p.getParent();
                    }
                }
                for(String id:new String[]{"topPanel","contentPanel","buttonPanel","customPanel"}){
                    View p=dialogView(dialog,id);
                    if(p!=null)p.setBackgroundColor(tonal);
                }
            }
            return;
        }
        View panel = dialogView(dialog,"parentPanel");
        if (panel != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            panel.setBackgroundDrawable(shape(context,R.drawable.m3_surface,BG));
            for (String id : new String[]{"topPanel","contentPanel","customPanel","buttonPanel","titleDivider"}) {
                View child = dialogView(dialog,id);
                if (child != null) child.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }
        }
        View title = dialogView(dialog,"alertTitle");
        if (title instanceof TextView) ((TextView)title).setTextColor(accent);
        View message = dialog.findViewById(android.R.id.message);
        if (message instanceof TextView) ((TextView)message).setTextColor(INK);
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,
                AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(which);
            if (button == null) continue;
            boolean positive = which == AlertDialog.BUTTON_POSITIVE;
            android.view.ViewParent parent = button.getParent();
            while (panel != null && parent instanceof View && parent != panel) {
                ((View) parent).setBackgroundColor(android.graphics.Color.TRANSPARENT);
                parent = parent.getParent();
            }
            button.setBackgroundDrawable(buttonBackground(context,R.drawable.m3_pill,positive ? accent : tonal));
            button.setTextColor(positive ? 0xffffffff : accent);
            button.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
    }

    private static void styleTree(View v){
        if("oldmax-own-style".equals(v.getTag()))return;
        if(v instanceof EditText){
            EditText field=(EditText)v;
            field.setTextColor(INK);field.setHintTextColor(FADED);
            field.setBackgroundDrawable(field(v.getContext()));
            pad(v,6,8);
        }else if(v instanceof Button && !(v instanceof CompoundButton)){
            ((Button)v).setTextColor(INK);
            v.setBackgroundDrawable(buttonBackground(v.getContext(),0,BG));
            pad(v,8,4);
        }else if(v instanceof TextView)((TextView)v).setTextColor(INK);
        if(v instanceof android.view.ViewGroup && !(v instanceof AdapterView)){
            android.view.ViewGroup g=(android.view.ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)styleTree(g.getChildAt(i));
        }
    }

    private static View dialogView(AlertDialog dialog, String name) {
        int id = dialog.getContext().getResources().getIdentifier(name,"id","android");
        return id == 0 ? null : dialog.findViewById(id);
    }

    private static android.graphics.drawable.StateListDrawable buttonBackground(Context c, int form, int fill) {
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        if(metro||form==0){
            bg.addState(new int[]{android.R.attr.state_pressed},flat(modern?(accent&0xffffff)|0x4d000000:accent));
            bg.addState(new int[]{},flat(fill));
            return bg;
        }
        bg.addState(new int[]{android.R.attr.state_pressed},shape(c,form,mix(fill,0,14)));
        bg.addState(new int[]{},shape(c,form,fill));
        return bg;
    }
    static int mix(int a, int b, int percent) {
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8)
            result |= ((((a >> shift) & 255) * (100 - percent)
                    + ((b >> shift) & 255) * percent) / 100) << shift;
        return result;
    }

    static int[] tint(int color) {
        return new int[]{mix(color,-1,76), mix(color,-1,54), mix(color,-1,32), mix(color,-1,46)};
    }

    static void load(Context ctx) {
        android.content.SharedPreferences prefs = ctx.getSharedPreferences("colors", 0);
        custom = prefs.contains("primary");
        material = ctx.getSharedPreferences("appearance",0).getBoolean("material",false);
        metro=ctx.getSharedPreferences("appearance",0).getBoolean("metro",false);
        if(metro)material=false;
        INK=metro?0xffffffff:0xff263222;
        FADED=metro?0xffbbbbbb:0xff6c7f66;
        RED=metro?0xffff867e:0xffd2491c;
        primary = prefs.getInt("primary", ORIGINAL[2]);
        accent=primary;
        secondary = prefs.getInt("secondary", ICE[2]);
        GREEN = custom ? tint(primary) : ORIGINAL;
        GLASS = custom ? tint(secondary) : ICE;
        BG = custom ? mix(primary,-1,91) : 0xffeef7e8;
        ZEBRA = custom ? mix(secondary,-1,94) : 0xfff4faf0;
        BLUE = custom ? mix(secondary,0,55) : 0xff2a5db0;
        if(metro){
            light=Micro.on(ctx,"autoNight")?!Micro.night():ctx.getSharedPreferences("appearance",0).getBoolean("metroLight",false);
            primary=ctx.getSharedPreferences("appearance",0).getInt("metroAccent",0xff0078d7);
            accent=primary;
            tonal=light?0xfff2f2f2:0xff1f1f1f;
            BG=light?-1:0xff000000;ZEBRA=BG;
            if(light){INK=0xff000000;FADED=0xff606060;RED=0xffaa1111;}
            BLUE=accent;
        }
        if (material) {
            if (!custom) { primary = 0xff7151bf; secondary = 0xff6782bf; }
            accent = mix(primary,0,custom ? 56 : 12);
            tonal = mix(secondary,-1,77);
            BG = mix(primary,-1,95);
            ZEBRA = mix(secondary,-1,93);
            BLUE = accent;
        }
        Flat.palette(ctx);
        if(Aero.active()){BG=dark?0xff172638:0xfff2f8ff;ZEBRA=dark?0xff22384a:0xffe6f2ff;BAR=Aero.base(ctx);CARD=dark?0xff263b50:0xffffffff;LINE=dark?0xff40586f:0xffc5d6e8;INK=dark?0xffeff7ff:0xff102a43;FADED=dark?0xffafc6da:0xff486581;BLUE=dark?0xffa4d5ff:0xff20578b;accent=Aero.accent(ctx);CHAT=BG;tonal=CARD;primary=BAR;custom=false;IN=dark?0xff183254:0xffe6f2ff;OUT=dark?0xff0d47a1:0xff1565c0;GREEN=tint(accent);GLASS=tint(BAR);}
    }
    static final int[] WHITE = {0xffffffff, 0xfff2f2f2, 0xffdddddd, 0xffeeeeee};

    static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + .5f);
    }

    static GradientDrawable glossy(Context c, int[] colors, int radius, int stroke) {
        if(modern)return (GradientDrawable)Flat.glossy(c,colors,radius);
        if(dark&&!metro&&!material&&colors!=GREEN&&colors!=GLASS)return Flat.box(c,colors==WHITE?0xff772323:CARD,radius,LINE);
        if(metro)return flat(colors==GREEN?accent:colors==GLASS?tonal:colors==WHITE?0xff772323:colors[0]);
        if (material && (colors == GREEN || colors == GLASS))
            return shape(c,radius == 0 ? R.drawable.m3_surface : R.drawable.m3_pill,
                    colors == GREEN ? accent : tonal);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        g.setCornerRadius(dp(c, radius));
        if (custom && (colors == GREEN || colors == GLASS))
            stroke = mix(colors == GREEN ? primary : secondary, 0, 25);
        g.setStroke(1, stroke);
        return g;
    }

    static void pad(View v, int h, int w) {
        Context c = v.getContext();
        v.setPadding(dp(c, w), dp(c, h), dp(c, w), dp(c, h));
    }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, material ? 18 : 17, material ? (dark?INK:accent) : custom&&!dark ? 0xff101010 : 0xffffffff);
        if(modern){
            t.setTextColor(INK);t.setTextSize(18);t.setSingleLine(true);
            t.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
            t.setTypeface(Flat.holo()?android.graphics.Typeface.create("sans-serif-condensed",1):android.graphics.Typeface.DEFAULT_BOLD);
            return t;
        }
        if(metro){
            t.setTextColor(INK);t.setTextSize(21);t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
            t.setTypeface(android.graphics.Typeface.create("sans-serif-light",0));
            return t;
        }
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        if (!custom && !material) t.setShadowLayer(1, 0, 1, 0xff2c6a14);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        return t;
    }

    static Button button(Context c, String s, int[] colors, int stroke, int sp) {
        Button b = new Button(c);
        b.setText(s);
        b.setTextSize(sp);
        b.setTextColor(INK);
        b.setSingleLine(true);
        b.setBackgroundDrawable(glossy(c, colors, 8, stroke));
        if (material) {
            boolean main = colors == GREEN;
            int fill = main ? accent : colors == WHITE ? 0xffffdad6 : tonal;
            int form = main ? R.drawable.m3_pill : R.drawable.m3_surface;
            b.setBackgroundDrawable(buttonBackground(c,form,fill));
            b.setTextColor(main ? 0xffffffff : colors == WHITE ? 0xff731b16 : 0xff232031);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setMinHeight(dp(c,32));
            b.setMinimumHeight(dp(c,32));
        }
        if(metro){
            if(colors==GREEN)b.setTextColor(Metro.onAccent());
            b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(c,34));b.setMinimumHeight(dp(c,34));
            b.setBackgroundDrawable(buttonBackground(c,0,colors==GREEN?accent:colors==WHITE?0xff782121:tonal));
        }
        if(material&&dark)b.setTextColor(colors==GREEN?0xffffffff:colors==WHITE?0xff731b16:INK);
        if(modern){
            b.setBackgroundDrawable(Flat.button(c,colors));
            b.setTextColor(colors==GREEN||colors==WHITE?0xffffffff:INK);
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setMinHeight(dp(c,40)); b.setMinimumHeight(dp(c,40));
        }
        pad(b, 6, 8);
        if(Aero.active()){Aero.button(b,colors==GREEN);if(colors==WHITE){Aero.glass(b,R.drawable.aero_red);b.setTextColor(-1);}}
        return b;
    }

    /** Верхняя панель: необязательные кнопки слева и справа. */
    static LinearLayout bar(Context c, String title, String left, View.OnClickListener l,
                            String right, View.OnClickListener r) {
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundDrawable(material ? shape(c,R.drawable.m3_header,mix(primary,-1,84))
                : glossy(c, GREEN, 0, 0xff3f8a2a));
        if(metro)bar.setBackgroundColor(BG);
        if(material&&dark)bar.setBackgroundColor(BAR);
        if(modern)bar.setBackgroundDrawable(Flat.bar(c));
        if(Aero.active())Aero.glass(bar,R.drawable.aero_header);
        pad(bar, 5, 6);
        if(Flat.holo())bar.setMinimumHeight(dp(c,54));
        if(left==null&&modern&&Flat.holo()){
            ImageView logo=new ImageView(c);logo.setBackgroundResource(R.drawable.holo_press);logo.setImageResource(R.drawable.icon);logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);logo.setPadding(dp(c,7),dp(c,7),dp(c,7),dp(c,7));bar.addView(logo,new LinearLayout.LayoutParams(dp(c,44),dp(c,40)));
        }else bar.addView(side(c,left,l),new LinearLayout.LayoutParams(dp(c,metro&&left==null?6:44),-2));
        TextView heading=title(c,title);if(Aero.active()){heading.setTextColor(Aero.ink(BAR,dark));heading.setShadowLayer(1,0,1,0x66002b59);heading.setGravity(Gravity.CENTER);bar.setMinimumHeight(dp(c,48));}bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(side(c,right,r),new LinearLayout.LayoutParams(dp(c,44),-2));
        return bar;
    }

    private static View side(Context c, String s, View.OnClickListener l) {
        if(s==null)return new TextView(c);
        Button b = button(c, s, GLASS, 0xff5b8fc4, 14);
        if(modern){String icon="≡".equals(s)?"menu":"+".equals(s)?"plus":"‹".equals(s)?"arrow-left":"•••".equals(s)?"ellipsis":null;
            if(icon!=null)Flat.actionIcon(b,icon,"menu".equals(icon)?"Меню":"plus".equals(icon)?"Создать":"arrow-left".equals(icon)?"Назад":"Действия",false,false,INK);
            else if(Flat.holo())b.setBackgroundResource(R.drawable.holo_press);else b.setBackgroundDrawable(buttonBackground(c,0,BAR));
        }else if(metro)b.setBackgroundDrawable(buttonBackground(c,0,BG));
        if(Aero.active()&&"+".equals(s)){Aero.button(b,true);b.setTextSize(20);}
        b.setOnClickListener(l);
        return b;
    }
}
