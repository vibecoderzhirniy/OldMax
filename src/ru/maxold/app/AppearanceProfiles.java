package ru.maxold.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

/** Appearance slots hold independent drafts. Editing a slot never changes the active theme. */
final class AppearanceProfiles {
    static final String[] STYLES={"Aero","Material 3 Expressive","Windows 10 Mobile","Android 4.x Holo","Telegram / MAX"};
    private static SharedPreferences appearance(Context ui){return ui.getSharedPreferences("appearance",0);}
    private static SharedPreferences decks(Context ui){return ui.getSharedPreferences("appearanceProfiles",0);}
    static int defaultRadius(int style){return style==0?15:style==1?17:style==2?0:style==3?3:14;}
    static int radius(Context ui,int style){return appearance(ui).getInt("radius"+style,defaultRadius(style));}

    private static final class Profile {
        String name;int style,size=15,radius,accent,primary,secondary;boolean dark,custom;
        Profile(String name,int style,boolean dark){this.name=name;this.style=style;this.dark=dark;radius=defaultRadius(style);defaults();}
        void defaults(){
            custom=false;
            if(style==0){primary=Aero.BLUE;secondary=0xff93c3ee;accent=Aero.AMBER;}
            else if(style==1){primary=0xff7151bf;secondary=0xff6782bf;accent=dark?0xff7f67be:Skin.mix(primary,0,12);}
            else if(style==2){accent=primary=0xff0078d7;secondary=accent;}
            else if(style==3){accent=primary=secondary=0xff33b5e5;}
            else {accent=primary=secondary=dark?0xff2ea6ff:0xff3390ec;}
        }
        Profile copy(){Profile p=new Profile(name,style,dark);p.size=size;p.radius=radius;p.accent=accent;p.primary=primary;p.secondary=secondary;p.custom=custom;return p;}
        void chooseAccent(int color){accent=color;if(style==0)return;if(style==1){primary=color;custom=true;}else primary=secondary=color;}
    }

    private static Profile current(Context ui){Profile p=new Profile("Текущее оформление",Skin.style,Skin.dark);p.size=(int)Micro.textSize(ui);p.radius=radius(ui,Skin.style);p.accent=Skin.accent;p.primary=Skin.primary;p.secondary=Skin.secondary;p.custom=Skin.custom;if(p.style==0){p.primary=Aero.base(ui);p.accent=Aero.accent(ui);}return p;}
    private static Profile read(Context ui,int slot){
        SharedPreferences saved=decks(ui);if(!saved.contains("style"+slot))return new Profile("Профиль "+slot,slot==1?4:slot==2?3:2,true);
        int style=Math.max(0,Math.min(STYLES.length-1,saved.getInt("style"+slot,4)));Profile p=new Profile(saved.getString("name"+slot,"Профиль "+slot),style,saved.getBoolean("dark"+slot,true));
        p.size=Math.max(12,Math.min(24,saved.getInt("size"+slot,15)));p.radius=Math.max(0,Math.min(24,saved.getInt("radius"+slot,p.radius)));p.accent=saved.getInt("accent"+slot,p.accent);p.primary=saved.getInt("primary"+slot,p.primary);p.secondary=saved.getInt("secondary"+slot,p.secondary);p.custom=saved.getBoolean("custom"+slot,false);return p;
    }
    private static void save(Context ui,int slot,Profile p){decks(ui).edit().putString("name"+slot,p.name).putInt("style"+slot,p.style).putBoolean("dark"+slot,p.dark).putInt("accent"+slot,p.accent).putInt("primary"+slot,p.primary).putInt("secondary"+slot,p.secondary).putBoolean("custom"+slot,p.custom).putInt("radius"+slot,p.radius).putInt("size"+slot,p.size).apply();}
    private static void apply(MainActivity ui,Profile p){
        SharedPreferences.Editor look=appearance(ui).edit().putInt("style",p.style).putBoolean("material",p.style==1).putBoolean("metro",p.style==2).putBoolean("metroLight",!p.dark).putBoolean("dark"+p.style,p.dark).putInt("accent"+p.style,p.accent).putInt("radius"+p.style,p.radius);
        if(p.style==0)look.putInt("aeroBase",p.primary).putInt("aeroAccent",p.accent);
        if(p.style==2)look.putInt("metroAccent",p.accent);look.apply();
        Micro.prefs(ui).edit().putInt("textSize",p.size).putBoolean("autoNight",false).apply();
        if(p.style==1){SharedPreferences.Editor colors=ui.getSharedPreferences("colors",0).edit();if(p.custom)colors.putInt("primary",p.primary).putInt("secondary",p.secondary);else colors.remove("primary").remove("secondary");colors.apply();}
        Skin.load(ui);
    }

    static void open(MainActivity ui,Runnable refresh){
        ScrollView scroll=new ScrollView(ui);LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,12,12);scroll.addView(box);
        AlertDialog collection=Skin.dialog(ui).setTitle("Коллекция оформления").setView(scroll).setPositiveButton("Готово",null).create();
        for(int i=1;i<=3;i++){
            final int slot=i;final Profile[] profile={read(ui,slot)};
            LinearLayout card=new LinearLayout(ui);card.setTag("oldmax-own-style");card.setOrientation(1);Skin.pad(card,10,10);card.setBackgroundDrawable(Flat.box(ui,Skin.CARD,Flat.holo()?2:12,Skin.LINE));LinearLayout.LayoutParams cardSize=new LinearLayout.LayoutParams(-1,-2);cardSize.bottomMargin=Skin.dp(ui,12);box.addView(card,cardSize);
            TextView title=Skin.text(ui,"",16,Skin.INK);title.setTypeface(Typeface.DEFAULT_BOLD);card.addView(title);TextView subtitle=Skin.text(ui,"",12,Skin.FADED);card.addView(subtitle);
            Preview preview=new Preview(ui);LinearLayout.LayoutParams previewSize=new LinearLayout.LayoutParams(-1,-2);previewSize.topMargin=previewSize.bottomMargin=Skin.dp(ui,8);card.addView(preview,previewSize);
            Runnable update=()->{Profile p=profile[0];title.setText(p.name);subtitle.setText(STYLES[p.style]+" · "+(p.dark?"Тёмная":"Светлая"));preview.update(p);};update.run();
            LinearLayout actions=new LinearLayout(ui);Button use=Skin.button(ui,"Применить",Skin.GREEN,0,14),edit=Skin.button(ui,"Редактировать",Skin.GLASS,0,14);actions.addView(use,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(0,-2,1);second.leftMargin=Skin.dp(ui,6);actions.addView(edit,second);card.addView(actions);
            use.setOnClickListener(v->{save(ui,slot,profile[0]);apply(ui,profile[0]);collection.dismiss();refresh.run();Toast.makeText(ui,"Оформление применено",Toast.LENGTH_SHORT).show();});
            edit.setOnClickListener(v->editor(ui,profile[0].copy(),true,p->{save(ui,slot,p);profile[0]=p;update.run();Motion.reveal(preview,ui.motion());Toast.makeText(ui,"Профиль сохранён",Toast.LENGTH_SHORT).show();}));
        }
        collection.show();
    }
    interface Saved {void accept(Profile p);}
    static void adjust(MainActivity ui,Runnable refresh){editor(ui,current(ui),false,p->{apply(ui,p);refresh.run();});}

    private static void editor(MainActivity ui,Profile initial,boolean slot,Saved saved){
        final Profile[] value={initial};LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,10,12);ScrollView scroll=new ScrollView(ui);scroll.addView(box);
        EditText name=new EditText(ui);name.setSingleLine(true);name.setText(initial.name);if(slot){box.addView(Skin.text(ui,"Название профиля",12,Skin.FADED));box.addView(name);}
        Button style=Skin.button(ui,STYLES[initial.style],Skin.GLASS,0,15);style.setTag("oldmax-own-style");style.setCompoundDrawables(null,null,Lucide.icon(ui,"chevron-down",Skin.INK,20),null);box.addView(style);
        LinearLayout theme=new LinearLayout(ui);theme.setGravity(Gravity.CENTER_VERTICAL);Skin.pad(theme,8,2);theme.addView(Skin.text(ui,"Тёмная тема",15,Skin.INK),new LinearLayout.LayoutParams(0,-2,1));Flat.Switch dark=new Flat.Switch(ui,initial.dark);theme.addView(dark);theme.setContentDescription("Тёмная тема");box.addView(theme);
        Preview preview=new Preview(ui);LinearLayout.LayoutParams sample=new LinearLayout.LayoutParams(-1,-2);sample.topMargin=Skin.dp(ui,4);sample.bottomMargin=Skin.dp(ui,8);box.addView(preview,sample);
        TextView sizeLabel=Skin.text(ui,"",13,Skin.INK),radiusLabel=Skin.text(ui,"",13,Skin.INK),accentLabel=Skin.text(ui,"",13,Skin.INK);
        SeekBar size=new SeekBar(ui),radius=new SeekBar(ui);size.setMax(12);size.setProgress(initial.size-12);radius.setMax(24);radius.setProgress(initial.radius);styleSeek(ui,size);styleSeek(ui,radius);box.addView(sizeLabel);box.addView(size);box.addView(radiusLabel);box.addView(radius);box.addView(accentLabel);
        int[] colors={0xff33b5e5,0xff29b6f6,0xff5288c1,0xff2ea6ff,0xff4caf50,0xffab79d6,0xffe78653};LinearLayout palette=new LinearLayout(ui);palette.setTag("oldmax-own-style");Button[] swatches=new Button[colors.length];box.addView(palette);
        Button aeroBase=Skin.button(ui,"Цвет шапки Aero",Skin.GLASS,0,13);box.addView(aeroBase);
        Button aeroAccent=Skin.button(ui,"Цвет акцента Aero",Skin.GLASS,0,13);box.addView(aeroAccent);aeroBase.setVisibility(initial.style==0?View.VISIBLE:View.GONE);
        Runnable update=()->{Profile p=value[0];aeroAccent.setVisibility(View.VISIBLE);
            aeroAccent.setText("Выбрать цвет акцента");
            aeroBase.setVisibility(p.style==0?View.VISIBLE:View.GONE);aeroBase.setText("Выбрать цвет шапки");sizeLabel.setText("Размер текста · "+p.size+" sp");radiusLabel.setText("Углы сообщений · "+p.radius+" dp");accentLabel.setText(String.format(java.util.Locale.US,"Акцент · #%06X",p.accent&0xffffff));preview.update(p);for(int i=0;i<swatches.length;i++)if(swatches[i]!=null){boolean active=colors[i]==p.accent;swatches[i].setText(active?"✓":"");swatches[i].setTextColor(contrast(colors[i]));swatches[i].setBackgroundDrawable(Flat.box(ui,colors[i],6,active?Skin.INK:0));}};
        for(int i=0;i<colors.length;i++){final int color=colors[i];Button swatch=new Button(ui);swatch.setMinWidth(0);swatch.setMinimumWidth(0);swatch.setPadding(0,0,0,0);swatch.setTextSize(15);swatch.setContentDescription(String.format(java.util.Locale.US,"Цвет #%06X",color&0xffffff));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,Skin.dp(ui,36),1);lp.setMargins(Skin.dp(ui,2),0,Skin.dp(ui,2),0);palette.addView(swatch,lp);swatches[i]=swatch;swatch.setOnClickListener(v->{value[0].chooseAccent(color);update.run();});}
        aeroBase.setOnClickListener(v->editColor(ui,value[0],true,update));
        aeroAccent.setOnClickListener(v->editColor(ui,value[0],false,update));
        SeekBar.OnSeekBarChangeListener seek=new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){if(s==size)value[0].size=12+progress;else value[0].radius=progress;update.run();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}};size.setOnSeekBarChangeListener(seek);radius.setOnSeekBarChangeListener(seek);
        style.setOnClickListener(v->Skin.dialog(ui).setTitle("Стиль профиля").setSingleChoiceItems(STYLES,value[0].style,(d,position)->{d.dismiss();Profile p=value[0];if(p.style==position)return;Profile next=new Profile(p.name,position,p.dark);next.size=p.size;value[0]=next;style.setText(STYLES[position]);radius.setProgress(next.radius);update.run();Motion.reveal(preview,ui.motion());}).show());
        theme.setOnClickListener(v->{Profile p=value[0];Profile original=new Profile(p.name,p.style,p.dark);boolean defaultAccent=original.accent==p.accent&&!p.custom;p.dark=!p.dark;dark.on=p.dark;dark.invalidate();if(defaultAccent&&p.style!=0)p.defaults();update.run();Motion.reveal(preview,ui.motion());});
        if(slot){Button copy=Skin.button(ui,"Взять текущее оформление",Skin.GLASS,0,13);box.addView(copy);copy.setOnClickListener(v->{Profile p=current(ui);p.name=name.getText().toString();value[0]=p;style.setText(STYLES[p.style]);dark.on=p.dark;dark.invalidate();size.setProgress(p.size-12);radius.setProgress(p.radius);update.run();});}
        update.run();AlertDialog editor=Skin.dialog(ui).setTitle(slot?"Редактировать профиль":"Настроить оформление").setView(scroll).setNegativeButton("Отмена",null).setPositiveButton(slot?"Сохранить":"Применить",(d,i)->{Profile p=value[0];if(slot&&!name.getText().toString().trim().isEmpty())p.name=name.getText().toString().trim();saved.accept(p.copy());}).create();
        editor.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);editor.show();
    }

    private static void editColor(MainActivity ui,Profile profile,boolean base,Runnable update){
        String label=base?"Цвет шапки":"Цвет акцента";
        Profile defaults=new Profile("",profile.style,profile.dark);
        ThemeEditor.pick(ui,label,new String[]{label},new int[]{base?profile.primary:profile.accent},
                new int[]{base?defaults.primary:defaults.accent},values->{
            if(base)profile.primary=values[0];else profile.chooseAccent(values[0]);
            update.run();
        });
    }
    private static void styleSeek(Context c,SeekBar seek){
        GradientDrawable base=Flat.box(c,Skin.LINE,3,0),fill=Flat.box(c,Skin.accent,3,0);base.setSize(1,Skin.dp(c,5));fill.setSize(1,Skin.dp(c,5));
        android.graphics.drawable.LayerDrawable track=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base,new android.graphics.drawable.ClipDrawable(fill,Gravity.LEFT,android.graphics.drawable.ClipDrawable.HORIZONTAL)});
        track.setId(0,android.R.id.background);track.setId(1,android.R.id.progress);seek.setProgressDrawable(track);GradientDrawable thumb=Flat.box(c,Skin.accent,Flat.holo()?2:12,Skin.BG);thumb.setSize(Skin.dp(c,20),Skin.dp(c,20));seek.setThumb(thumb);seek.setThumbOffset(Skin.dp(c,10));seek.setMinimumHeight(Skin.dp(c,30));
    }
    private static int contrast(int color){return (.299f*Color.red(color)+.587f*Color.green(color)+.114f*Color.blue(color))>150?0xff17212b:Color.WHITE;}
    /** A lightweight sample chat calculated from the draft, without touching shared/global Skin state. */
    private static final class Preview extends LinearLayout {
        final TextView header,incoming,outgoing,composer;
        final LinearLayout chat;
        Preview(Context c){super(c);setTag("oldmax-own-style");setOrientation(1);header=new TextView(c);header.setText("Пример переписки");header.setTextSize(13);header.setTypeface(Typeface.DEFAULT_BOLD);Skin.pad(header,6,9);addView(header,new LayoutParams(-1,-2));
            chat=new LinearLayout(c);chat.setOrientation(1);Skin.pad(chat,8,7);addView(chat,new LayoutParams(-1,-2));
            incoming=new TextView(c);incoming.setText("Привет!");incoming.setMaxLines(2);Skin.pad(incoming,5,9);LayoutParams left=new LayoutParams(-2,-2);left.gravity=Gravity.LEFT;chat.addView(incoming,left);
            outgoing=new TextView(c);outgoing.setText("Уже в пути  ✓✓");outgoing.setMaxLines(2);Skin.pad(outgoing,5,9);LayoutParams right=new LayoutParams(-2,-2);right.gravity=Gravity.RIGHT;right.topMargin=Skin.dp(c,5);chat.addView(outgoing,right);
            composer=new TextView(c);composer.setText("Сообщение");composer.setTextSize(12);Skin.pad(composer,5,9);addView(composer,new LayoutParams(-1,-2));
        }
        void update(Profile p){
            int background,bar,in,out,ink,line,secondary;boolean d=p.dark;
            if(p.style==4){background=d?0xff0e1621:0xffe7eef7;bar=d?0xff212d3b:-1;in=d?0xff182533:-1;out=d?0xff2b5278:0xffd6ebff;ink=d?0xfff5f5f5:0xff111111;line=0;secondary=0xff7d8b99;}
            else if(p.style==3){background=d?0xff101418:0xfff5f5f5;bar=d?0xff1a1a1a:0xffeeeeee;in=d?0xff2a2f35:-1;out=d?0xff163a4a:0xffd9f3fe;ink=d?0xfff2f2f2:0xff1a1a1a;line=d?0xff333333:0xffd0d0d0;secondary=d?0xff999999:0xff666666;}
            else if(p.style==2){background=d?Color.BLACK:Color.WHITE;bar=background;in=d?0xff1f1f1f:0xfff2f2f2;out=p.accent;ink=d?Color.WHITE:Color.BLACK;line=0;secondary=d?0xffbbbbbb:0xff606060;}
            else if(p.style==1){background=d?0xff141218:Skin.mix(p.primary,-1,95);bar=d?0xff211f26:Skin.mix(p.primary,-1,84);in=Skin.mix(p.secondary,d?0:-1,d?70:91);out=Skin.mix(p.primary,d?0:-1,d?55:76);ink=d?0xffe8eee4:0xff263222;line=0;secondary=d?0xff9aa896:0xff6c7f66;}
            else {background=d?0xff132a46:0xfff2f8ff;bar=p.primary;in=d?0xff183254:-1;out=p.primary;ink=d?-1:0xff102a43;line=0;secondary=d?0xffafc6da:0xff486581;}
            Context c=getContext();int radius=p.radius;
            header.setTextColor(ink);header.setBackgroundColor(bar);chat.setBackgroundColor(background);
            incoming.setTextColor(ink);outgoing.setTextColor(p.style==2?contrast(out):ink);
            incoming.setTextSize(p.size);outgoing.setTextSize(p.size);
            GradientDrawable received=Flat.box(c,in,radius,line),sent=Flat.box(c,out,radius,p.style==3?p.accent:line);if(p.style==4||p.style==1){float big=Skin.dp(c,radius),small=Skin.dp(c,Math.min(radius,p.style==4?3:5));received.setCornerRadii(new float[]{big,big,big,big,big,big,small,small});sent.setCornerRadii(new float[]{big,big,big,big,small,small,big,big});}
            incoming.setBackgroundDrawable(received);outgoing.setBackgroundDrawable(sent);composer.setTextColor(p.style==0&&!d?0xff486581:secondary);composer.setBackgroundColor(p.style==0&&!d?0xffe6f2ff:bar);composer.setCompoundDrawablePadding(Skin.dp(c,8));composer.setCompoundDrawables(Lucide.icon(c,"paperclip",p.accent,16),null,Lucide.icon(c,"send",p.accent,16),null);
            if(p.style==0){
                int tint=Aero.ink(p.primary,d);
                header.setTextColor(tint);header.setBackgroundDrawable(p.primary==Aero.BLUE?
                    Aero.xml(c,d?R.drawable.aero_header_dark:R.drawable.aero_header):Aero.colored(c,p.primary,0,d));
                chat.setBackgroundResource(d?R.drawable.aero_chat_dark:R.drawable.aero_chat);
                incoming.setBackgroundDrawable(Aero.bubble(c,false,d,p.primary,radius));
                outgoing.setBackgroundDrawable(Aero.bubble(c,true,d,p.primary,radius));outgoing.setTextColor(tint);
                composer.setBackgroundResource(d?R.drawable.aero_input_dark:R.drawable.aero_input);
            }
            if(p.style==3){chat.setBackgroundResource(d?R.drawable.holo_screen:R.drawable.holo_screen_light);GradientDrawable stripe=Flat.box(c,bar,0,0);android.graphics.drawable.LayerDrawable bottom=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{Skin.flat(p.accent),stripe});bottom.setLayerInset(1,0,0,0,Skin.dp(c,2));header.setBackgroundDrawable(bottom);}
        }
    }
}
