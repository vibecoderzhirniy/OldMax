package ru.maxold.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ChatTools {

    private ChatTools() {
    }

    private static final Locale RU = new Locale("ru");

    private static final int[] NAME_COLORS = {
            0xff2459a5,
            0xff32812b,
            0xffa54725,
            0xff8744a7,
            0xff167d83,
            0xffb12e61,
            0xff786423,
            0xff4154aa
    };

    static long number(Object value) {
        if (value == null) return 0;

        if (value instanceof Number) {
            return ((Number) value).longValue();
        }

        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception ignored) {
            return 0;
        }
    }

    static int nameColor(long id) {
        int index = (int) ((id ^ (id >>> 32)) & 0x7fffffff);
        return NAME_COLORS[index % NAME_COLORS.length];
    }

    static int unread(Map<?, ?> chat) {
        if (chat == null) return 0;

        Object value = chat.get("unreadCount");

        if (!(value instanceof Number)) return 0;

        long count = number(value);

        if (count <= 0) return 0;

        return (int) Math.min(count, 999999L);
    }

    static String unreadText(int count) {
        if (count > 999) return "999+";
        return String.valueOf(count);
    }

    static TextView badge(Context ctx, int count) {

        TextView t = Skin.text(
                ctx,
                unreadText(count),
                12,
                0xffffffff
        );

        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);

        t.setShadowLayer(1, 0, 1, 0xff36751d);

        t.setBackgroundDrawable(Skin.glossy(
                ctx,
                new int[] {
                        0xffa3e679,
                        0xff73c943,
                        0xff459d23,
                        0xff66ba38
                },
                11,
                0xff3b8c23
        ));

        t.setMinWidth(Skin.dp(ctx, 22));
        t.setMinHeight(Skin.dp(ctx, 20));

        Skin.pad(t, 1, 5);

        return t;
    }

    static Map<?, ?> lastMessage(Map<?, ?> chat) {

        if (chat == null) return null;

        Object last = chat.get("lastMessage");

        return last instanceof Map
                ? (Map<?, ?>) last
                : null;
    }

    static long lastTime(Map<?, ?> chat) {

        Map<?, ?> last = lastMessage(chat);

        if (last == null) return 0;

        return number(last.get("time"));
    }

    private static boolean sameDay(Calendar a, Calendar b) {

        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR)
                == b.get(Calendar.DAY_OF_YEAR);
    }

    static String time(long value) {

        if (value <= 0) return "";

        Calendar now = Calendar.getInstance(DisplayTime.zone());
        Calendar date = Calendar.getInstance(DisplayTime.zone());

        date.setTimeInMillis(value);

        if (sameDay(now, date)) {
            return DisplayTime.format(
                    "HH:mm", RU
            ).format(new Date(value));
        }

        int year = now.get(Calendar.YEAR);

        now.add(Calendar.DAY_OF_YEAR, -1);

        if (sameDay(now, date)) return "Вчера";

        if (year == date.get(Calendar.YEAR)) {
            return DisplayTime.format(
                    "dd.MM", RU
            ).format(new Date(value));
        }

        return DisplayTime.format(
                "dd.MM.yy", RU
        ).format(new Date(value));
    }

    static String day(long value) {

        Calendar now = Calendar.getInstance(DisplayTime.zone());
        Calendar date = Calendar.getInstance(DisplayTime.zone());

        date.setTimeInMillis(value);

        if (sameDay(now, date)) return "Сегодня";

        now.add(Calendar.DAY_OF_YEAR, -1);

        if (sameDay(now, date)) return "Вчера";

        return DisplayTime.format(
                "d MMMM yyyy", RU
        ).format(new Date(value));
    }

    static String preview(Map<?, ?> chat, long me) {

        Map<?, ?> last = lastMessage(chat);

        if (last == null) return "Нет сообщений";

        String text = last.get("text") == null
                ? ""
                : String.valueOf(last.get("text"));

        text = text.replace('\n', ' ')
                .replace('\r', ' ')
                .trim();

        if (text.length() == 0) {

            Object raw = last.get("attaches");

            if (raw instanceof List) {

                List<?> list = (List<?>) raw;

                if (!list.isEmpty()
                        && list.get(0) instanceof Map) {

                    Map<?, ?> a = (Map<?, ?>) list.get(0);

                    String type = String.valueOf(a.get("_type"));

                    if ("PHOTO".equals(type)) {
                        text = "Фотография";

                    } else if ("AUDIO".equals(type)) {

                        long ms = number(a.get("duration"));

                        text = "Голосовое";

                        if (ms > 0) {
                            text += " " + duration(ms);
                        }

                    } else if ("VIDEO".equals(type)) {

                        text = "1".equals(
                                String.valueOf(a.get("videoType"))
                        ) ? "Видеосообщение" : "Видео";

                    } else if ("FILE".equals(type)) {

                        text = a.get("name") == null
                                ? "Файл"
                                : "Файл: " + a.get("name");

                    } else if ("STICKER".equals(type)) {

                        text = "Стикер";

                    } else if ("CONTACT".equals(type)) {

                        text = "Контакт";

                    } else if ("LOCATION".equals(type)) {

                        text = "Местоположение";

                    } else {

                        text = "Вложение";
                    }
                }
            }
        }

        if (text.length() == 0 && last.get("link") != null) {
            text = "Пересланное сообщение";
        }

        if (text.length() == 0) {
            text = "Сообщение";
        }

        if (last.get("sender") != null
                && number(last.get("sender")) == me) {

            text = "Вы: " + text;
        }

        return text;
    }

    static String duration(long ms) {

        long seconds = ms / 1000;

        return seconds / 60
                + ":"
                + (seconds % 60 < 10 ? "0" : "")
                + seconds % 60;
    }

    static int ticks(Map<?, ?> chat, long me) {

        Map<?, ?> last = lastMessage(chat);

        if (last == null) return 0;

        if ("CHANNEL".equals(chat.get("type"))) return 0;

        if (last.get("sender") == null
                || number(last.get("sender")) != me) {

            return 0;
        }

        long time = number(last.get("time"));

        Object participants = chat.get("participants");

        if (participants instanceof Map && time > 0) {

            Map<?, ?> p = (Map<?, ?>) participants;

            for (Map.Entry<?, ?> e : p.entrySet()) {

                if (number(e.getKey()) == me) continue;

                if (number(e.getValue()) >= time) {
                    return 2;
                }
            }
        }

        return 1;
    }
}