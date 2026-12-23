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
}
