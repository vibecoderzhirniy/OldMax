package ru.maxold.app;

import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import static ru.maxold.app.Skin.dp;

/** Shared ringing and in-call window. No WebRTC references on the invitation path. */
final class CallScreen extends Dialog {
    final MainActivity ui;
    final LinearLayout column,controls,tools;
    final FrameLayout stage;
    final TextView state,title,badge,mode;
    final int accent;
    CallScreen(MainActivity ui,String name,String kind,long uid){
        super(ui,android.R.style.Theme_NoTitleBar_Fullscreen);
        this.ui=ui;
        accent=Skin.accent;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        column=new LinearLayout(ui);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        boolean holo=Flat.holo(),metro=Skin.metro;
        if(Aero.active())Aero.glass(column,R.drawable.aero_screen);
        else if(metro)column.setBackgroundColor(Skin.BG);
        else{
            int top=holo?(Skin.dark?0xff000000:0xfff5f5f5):Skin.mix(Skin.BG,accent,Skin.material?18:32);
            int bottom=holo?(Skin.dark?0xff272d33:0xffe2e5e8):Skin.BG;
            column.setBackgroundDrawable(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom}));
        }
        mode=Skin.text(ui,holo||metro?kind.toUpperCase(java.util.Locale.getDefault()):kind,13,
            Aero.active()?Aero.ink(Skin.BAR,Skin.dark):holo?Skin.accent:Skin.INK);
        mode.setGravity(Gravity.CENTER_VERTICAL|(metro?Gravity.LEFT:Gravity.CENTER_HORIZONTAL));
        mode.setTypeface(Typeface.DEFAULT_BOLD);
        if(holo)mode.setBackgroundColor(Skin.BAR);
        if(Aero.active())Aero.glass(mode,R.drawable.aero_header);
        Skin.pad(mode,6,16);
        column.addView(mode,new LinearLayout.LayoutParams(-1,dp(ui,44)));
        if(holo){View line=new View(ui);line.setBackgroundColor(accent);column.addView(line,new LinearLayout.LayoutParams(-1,dp(ui,2)));}
        title=Skin.text(ui,name,metro?32:24,Skin.INK);
        title.setGravity(metro?Gravity.LEFT:Gravity.CENTER);
        if(!metro)title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Skin.pad(title,9,16);column.addView(title,new LinearLayout.LayoutParams(-1,-2));
        state=Skin.text(ui,"Подготовка…",15,Skin.INK);
        state.setGravity(metro?Gravity.LEFT:Gravity.CENTER);state.setMaxLines(3);
        Skin.pad(state,3,16);column.addView(state,new LinearLayout.LayoutParams(-1,-2));
        stage=new FrameLayout(ui);
        column.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        String initial=name.length()>0?name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(java.util.Locale.getDefault()):"О";
        badge=Skin.text(ui,initial,50,Aero.ink(accent,Skin.dark));badge.setGravity(Gravity.CENTER);
        badge.setBackgroundDrawable(Aero.active()?Aero.colored(ui,Skin.BAR,18,Skin.dark):Flat.box(ui,accent,metro?0:holo?2:Skin.material?36:90,0));
        if(Aero.active())badge.setTextColor(Aero.ink(Skin.BAR,Skin.dark));
        int size=Math.min(dp(ui,144),ui.getResources().getDisplayMetrics().widthPixels/2);
        if(!metro&&!holo){
            int ring=Skin.material?48:100;
            for(int i=2;i>=1;i--){
                View glow=new View(ui);
                int outer=size+dp(ui,i*22);
                int tint=Skin.mix(Skin.BG,Aero.active()?Skin.BAR:accent,i==2?10:21);
                glow.setBackgroundDrawable(Flat.box(ui,tint,Aero.active()?18+i*11:ring,0));
                stage.addView(glow,new FrameLayout.LayoutParams(outer,outer,Gravity.CENTER));
            }
        }
        stage.addView(badge,new FrameLayout.LayoutParams(size,size,Gravity.CENTER));
        String photo=ui.chats==null||uid<=0?null:ui.chats.callAvatar(uid);
        if(photo!=null&&!photo.isEmpty()){
            ImageView image=metro||holo||Aero.active()?new ImageView(ui):new AvatarImage(ui);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if(image instanceof AvatarImage)badge.setBackgroundDrawable(Flat.box(ui,accent,90,0));
            int inset=dp(ui,Aero.active()?12:4);
            stage.addView(image,new FrameLayout.LayoutParams(size-inset,size-inset,Gravity.CENTER));
            Photos.avatar(ui,photo,image);
        }
        tools=new LinearLayout(ui);tools.setGravity(Gravity.CENTER);
        tools.setPadding(dp(ui,4),0,dp(ui,4),0);
        column.addView(tools,new LinearLayout.LayoutParams(-1,-2));
        controls=new LinearLayout(ui);controls.setGravity(Gravity.CENTER);
        if(holo)controls.setBackgroundColor(Skin.BAR);
        if(Aero.active())Aero.glass(controls,R.drawable.aero_card);
        Skin.pad(controls,12,4);
        column.addView(controls,new LinearLayout.LayoutParams(-1,-2));
        setContentView(column);
        getWindow().setLayout(-1,-1);
        setCanceledOnTouchOutside(false);
        if(Micro.on(ui,"secure"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    Button action(String icon,String label,int color,Runnable click){
        Button b=new Button(ui);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setSingleLine(true);b.setTextSize(12);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);b.setCompoundDrawablePadding(dp(ui,4));
        b.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(ui,66),1);
        lp.leftMargin=lp.rightMargin=dp(ui,3);
        controls.addView(b,lp);style(b,icon,label,color);return b;
    }
    void style(Button b,String icon,String label,int color){
        int fill=color==0?Skin.mix(Skin.BG,accent,Skin.dark?23:14):color;
        int ink=color==0?Skin.INK:Aero.ink(fill,Skin.dark);
        int radius=Skin.metro?0:Flat.holo()?2:Skin.material?18:30;
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},Flat.box(ui,Skin.mix(fill,Skin.INK,20),radius,0));
        bg.addState(new int[]{},Aero.active()?Aero.colored(ui,fill,13,Skin.dark):Flat.box(ui,fill,radius,Skin.metro?Skin.INK:0));
        b.setBackgroundDrawable(bg);b.setPadding(0,dp(ui,9),0,dp(ui,5));
        b.setText(label);b.setContentDescription(label);b.setTextColor(ink);
        b.setCompoundDrawables(null,Lucide.icon(ui,icon,ink,23),null,null);
    }
    Button tool(String icon,String label,Runnable action){
        Button b=action(icon,label,0,action);
        controls.removeView(b);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(ui,42),1);
        lp.leftMargin=lp.rightMargin=dp(ui,3);
        tools.addView(b,lp);toolLabel(b,icon,label,0);
        return b;
    }
    void toolLabel(Button b,String icon,String label,int color){
        style(b,icon,label,color);
        b.setPadding(dp(ui,8),0,dp(ui,8),0);
        b.setCompoundDrawables(Lucide.icon(ui,icon,color==0?Skin.INK:Aero.ink(color,Skin.dark),17),null,null,null);
    }
    void expand(boolean expanded){
        for(int i=0;i<column.getChildCount();i++){
            View child=column.getChildAt(i);
            if(child!=stage)child.setVisibility(expanded?View.GONE:View.VISIBLE);
        }
    }
    void finished(){
        expand(false);
        stage.removeAllViews();controls.removeAllViews();tools.removeAllViews();
        action("x","Закрыть",0,this::dismiss);
    }
}
