package ru.maxold.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;

/** Заполнение уведомления: метод setLatestEventInfo есть на Android 2.3 до 5.x, но убран из новых SDK, поэтому вызываем его через рефлексию. */
final class Notes {
    static void info(Notification n, Context c, String title, String text, PendingIntent pi) {
        try {
            Notification.class.getMethod("setLatestEventInfo", Context.class, CharSequence.class,
                    CharSequence.class, PendingIntent.class).invoke(n, c, title, text, pi);
        } catch (Throwable ignored) {
            // на очень новых системах такого метода нет: уведомление всё равно покажет заголовок
        }
    }
    static void twoLines(Context c,Notification n,String title,String body){
        android.widget.RemoteViews row=new android.widget.RemoteViews(c.getPackageName(),R.layout.legacy_note);
        row.setTextViewText(R.id.note_sender,title);
        row.setTextViewText(R.id.note_preview,body.length()>220?body.substring(0,220)+"…":body);
        n.contentView=row;
    }
    // Keep references to post-Gingerbread classes out of Dalvik's verifier.
    static Notification expanded(Context c,Notification fallback,String who,String text,PendingIntent target){
        try{
            Class<?> builder=Class.forName("android.app.Notification$Builder");
            Object b=builder.getConstructor(Context.class).newInstance(c);
            builder.getMethod("setSmallIcon",int.class).invoke(b,R.drawable.icon);
            builder.getMethod("setContentTitle",CharSequence.class).invoke(b,who);
            builder.getMethod("setContentText",CharSequence.class).invoke(b,text);
            builder.getMethod("setContentIntent",PendingIntent.class).invoke(b,target);
            Class<?> style=Class.forName("android.app.Notification$BigTextStyle");
            Object big=style.getConstructor(builder).newInstance(b);
            style.getMethod("bigText",CharSequence.class).invoke(big,text);
            return (Notification)builder.getMethod("build").invoke(b);
        }catch(Exception unsupported){return fallback;}
    }
}
