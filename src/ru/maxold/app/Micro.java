package ru.maxold.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Микрофункции и выбор оформления. */
final class Micro {
    static EditText input;
    static ListView messages;

    static SharedPreferences prefs(Context c){return c.getSharedPreferences("micro",0);}
    static boolean on(Context c,String key){return prefs(c).getBoolean(key,"lowMemory".equals(key)&&android.os.Build.VERSION.SDK_INT<=10);}
    static boolean lowMemory(Context c){return on(c,"lowMemory");}
    static boolean night(){
        int h=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h>=21 || h<7;
    }

    static void apply(Activity a){
        int keep=WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,secure=WindowManager.LayoutParams.FLAG_SECURE;
        if(on(a,"keepScreen"))a.getWindow().addFlags(keep);else a.getWindow().clearFlags(keep);
        if(on(a,"secure"))a.getWindow().addFlags(secure);else a.getWindow().clearFlags(secure);
    }

    static float textSize(Context c){return prefs(c).getInt("textSize",15);}

    /** Короткое сообщение из одних смайликов показывается крупно. */
    static float size(Context c,String s){
        if(on(c,"bigEmoji") && s.length()<=12 && s.trim().length()>0){
            for(int i=0;i<s.length();i++)if(s.charAt(i)<0x2000)return textSize(c);
            return textSize(c)*2.3f;
        }
        return textSize(c);
    }

    static String preview(Context c,String s){return on(c,"hidePreview")?"Сообщение скрыто":s;}
    static int rowPad(Context c){return on(c,"compact")?2:6;}

    static void composer(EditText field,final View send){
        input=field;
        Context c=field.getContext();
        boolean enter=on(c,"enterSend"),caps=on(c,"caps");
        if(enter || caps){
            int type=android.text.InputType.TYPE_CLASS_TEXT;
            if(caps)type|=android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            if(!enter)type|=android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;
            field.setRawInputType(type);
        }
        if(enter){
            field.setImeOptions(EditorInfo.IME_ACTION_SEND);
            field.setOnEditorActionListener((v,id,e)->{
                if(id==EditorInfo.IME_ACTION_SEND){send.performClick();return true;}
                return false;
            });
            field.setOnKeyListener((v,code,e)->{
                if(code!=KeyEvent.KEYCODE_ENTER || e.isShiftPressed())return false;
                if(e.getAction()==KeyEvent.ACTION_DOWN)send.performClick();
                return true;
            });
        }
    }

    static void sent(Context c){
        if(on(c,"vibrate"))try{
            ((android.os.Vibrator)c.getSystemService(Context.VIBRATOR_SERVICE)).vibrate(30);
        }catch(Exception ignored){}
    }

    static boolean volume(Context c,KeyEvent e){
        int k=e.getKeyCode();
        if(k!=KeyEvent.KEYCODE_VOLUME_UP && k!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        if(!on(c,"volume") || messages==null || !messages.isShown())return false;
        if(e.getAction()==KeyEvent.ACTION_DOWN)
            messages.smoothScrollBy((k==KeyEvent.KEYCODE_VOLUME_UP?-1:1)*messages.getHeight()*3/4,250);
        return true;
    }

    private static final String LAT="qwertyuiop[]asdfghjkl;'zxcvbnm,.`";
    private static final String RUS="йцукенгшщзхъфывапролджэячсмитьбюё";

    static String layout(String s){
        boolean toRus=true;
        for(int i=0;i<s.length();i++)if(RUS.indexOf(Character.toLowerCase(s.charAt(i)))>=0)toRus=false;
        String from=toRus?LAT:RUS,to=toRus?RUS:LAT;
        StringBuilder out=new StringBuilder();
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i),low=Character.toLowerCase(ch);
            int n=from.indexOf(low);
            if(n<0)out.append(ch);
            else out.append(ch==low?to.charAt(n):Character.toUpperCase(to.charAt(n)));
        }
        return out.toString();
    }

    private static void set(String s){input.setText(s);input.setSelection(input.length());}
    private static void insert(String s){
        input.getText().insert(Math.max(0,input.getSelectionStart()),s);
    }

    static void tools(final Context c){
        if(input==null)return;
        String[] items={"Шаблоны ответов","Исправить раскладку (ghbdtn → привет)","ВЕРХНИЙ РЕГИСТР","нижний регистр",
                "Вставить дату и время","Вставить ¯\\_(ツ)_/¯","Вставить (╯°□°)╯︵ ┻━┻","Развернуть текст",
                "Подсчитать символы и слова","Вставить из буфера","Очистить поле"};
        Skin.dialog(c).setTitle("Инструменты текста").setItems(items,(d,i)->{
            String s=input.getText().toString();
            switch(i){
                case 0:templates(c);break;
                case 1:set(layout(s));break;
                case 2:set(s.toUpperCase(new Locale("ru")));break;
                case 3:set(s.toLowerCase(new Locale("ru")));break;
                case 4:insert(DisplayTime.format("dd.MM.yyyy HH:mm").format(new Date()));break;
                case 5:insert("¯\\_(ツ)_/¯");break;
                case 6:insert("(╯°□°)╯︵ ┻━┻");break;
                case 7:set(new StringBuilder(s).reverse().toString());break;
                case 8:Toast.makeText(c,"Символов: "+s.length()+", слов: "
                        +(s.trim().isEmpty()?0:s.trim().split("\\s+").length),Toast.LENGTH_LONG).show();break;
                case 9:
                    CharSequence clip=((android.text.ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE)).getText();
                    if(clip!=null)insert(clip.toString());
                    break;
                case 10:set("");break;
            }
        }).show();
    }

    static void templates(final Context c){
        final List<String> list=new ArrayList<>();
        for(String s:prefs(c).getString("templates","Привет!\u0001Я перезвоню\u0001Буду через 10 минут\u0001Ок, договорились").split("\u0001"))
            if(!s.isEmpty())list.add(s);
        Skin.dialog(c).setTitle("Шаблоны").setItems(list.toArray(new String[0]),(d,i)->insert(list.get(i)))
            .setPositiveButton("Сохранить набранное",(d,i)->{
                String s=input.getText().toString().trim();
                if(s.isEmpty())return;
                list.add(s);save(c,list);
            })
            .setNeutralButton("Удалить…",(d,i)->Skin.dialog(c).setTitle("Удалить шаблон")
                .setItems(list.toArray(new String[0]),(d2,n)->{list.remove(n);save(c,list);}).show())
            .setNegativeButton("Закрыть",null).show();
    }
    private static void save(Context c,List<String> list){
        prefs(c).edit().putString("templates",android.text.TextUtils.join("\u0001",list)).apply();
    }

    private static void add(MainActivity ui,LinearLayout box,String text,final Runnable run){
        Button b=Skin.button(ui,text,Skin.GLASS,0xff5b8fc4,14);
        b.setOnClickListener(v->run.run());
        box.addView(b);
    }

    static void looks(final MainActivity ui,LinearLayout box,final Runnable refresh){
        final SharedPreferences look=ui.getSharedPreferences("appearance",0);
        final String[] names=AppearanceProfiles.STYLES;
        final Runnable reload=()->{Skin.load(ui);refresh.run();};
        add(ui,box,"Стиль: "+names[Skin.style],()->Skin.dialog(ui).setTitle("Оформление")
            .setSingleChoiceItems(names,Skin.style,(d,i)->{
                look.edit().putInt("style",i).putBoolean("material",i==1).putBoolean("metro",i==2).apply();
                d.dismiss();reload.run();
            }).show());
        if(Skin.style!=2)add(ui,box,Skin.dark?"Тема: тёмная":"Тема: светлая",()->{
            prefs(ui).edit().putBoolean("autoNight",false).apply();
            look.edit().putBoolean("dark"+Skin.style,!Skin.dark).apply();
            reload.run();
        });
        add(ui,box,"Профили оформления",()->AppearanceProfiles.open(ui,reload));
        if(CallSupport.available())try{
            Class<?> engine=Class.forName(CallSupport.engine(),false,ui.getClassLoader());
            add(ui,box,"Предпросмотр звонка",()->{
                try{engine.getMethod("preview",MainActivity.class).invoke(null,ui);}
                catch(Exception e){android.widget.Toast.makeText(ui,"Предпросмотр недоступен",0).show();}
            });
        }catch(Throwable ignored){}
        add(ui,box,"Микрофункции",()->settings(ui,reload));
    }

    static void settings(final MainActivity ui,final Runnable refresh){
        final String[][] options={{"enterSend","Отправка по Enter"},{"caps","Заглавная в начале предложения"},
                {"vibrate","Вибрация при отправке"},{"keepScreen","Не гасить экран"},{"volume","Листать чат кнопками громкости"},
                {"bigEmoji","Крупные одиночные смайлы"},{"compact","Компактный список чатов"},
                {"hidePreview","Скрывать текст в списке чатов"},{"secure","Запретить скриншоты"},
                {"autoNight","Тёмная тема с 21:00 до 7:00"},{"lowMemory","Экономия памяти · меньше изображений и анимаций"}};
        LinearLayout list=new LinearLayout(ui);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackgroundColor(Skin.metro||Skin.modern||Skin.material||Skin.dark?Skin.BG:-1);
        Skin.pad(list,6,12);
        for(final String[] o:options){
            LinearLayout row=new LinearLayout(ui);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Skin.pad(row,8,0);
            final Flat.Switch toggle=new Flat.Switch(ui,on(ui,o[0]));
            row.addView(Skin.text(ui,o[1],15,Skin.INK),new LinearLayout.LayoutParams(0,-2,1));
            row.addView(toggle);if(Flat.holo())row.setBackgroundResource(R.drawable.holo_press);
            row.setOnClickListener(v->{
                toggle.on=!toggle.on;toggle.invalidate();
                prefs(ui).edit().putBoolean(o[0],toggle.on).apply();
            });
            list.addView(row);
        }
        add(ui,list,"Размер текста сообщений: "+(int)textSize(ui),()->{
            AppearanceProfiles.adjust(ui,refresh);
        });
        add(ui,list,"Очистить временные файлы",()->{
            long size=clear(ui.getCacheDir())+clear(ui.getExternalCacheDir());
            Toast.makeText(ui,"Освобождено "+size/1024+" КБ",Toast.LENGTH_LONG).show();
        });
        ScrollView scroll=new ScrollView(ui);
        scroll.addView(list);
        AlertDialog dialog=Skin.dialog(ui).setTitle("Микрофункции").setView(scroll).setPositiveButton("Готово",null).create();
        dialog.setOnDismissListener(d->{apply(ui);refresh.run();});
        dialog.show();
    }

    /** Удаляет только временные файлы записи и конвертации. */
    private static long clear(File dir){
        long sum=0;
        File[] files=dir==null?null:dir.listFiles();
        if(files!=null)for(File f:files){
            String n=f.getName();
            if(f.isFile() && (n.startsWith("clip") || n.startsWith("square") || n.startsWith("circle_rec"))){
                long size=f.length();
                if(f.delete())sum+=size;
            }
        }
        return sum;
    }
}
