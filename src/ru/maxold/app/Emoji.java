package ru.maxold.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.util.Log;
import android.widget.TextView;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Цветные смайлики из assets/emoji (Twemoji, CC-BY 4.0). Нет файла: остаётся обычный текст. */
final class Emoji {
    private static final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private static final Set<String> missing = new HashSet<String>();
    private static boolean reported;
    private static String error = "";
    private static Map<String, byte[]> pack;

    /** Все картинки лежат одним файлом assets/emoji.zip: так надёжнее, чем тысячи отдельных. */
    private static synchronized Map<String, byte[]> pack(Context ctx) {
        if (pack != null) return pack;
        Map<String, byte[]> map = new HashMap<String, byte[]>();
        try {
            ZipInputStream zip = new ZipInputStream(new BufferedInputStream(
                    ctx.getAssets().open("emoji.zip"), 65536));
            try {
                byte[] buf = new byte[8192];
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    int n;
                    while ((n = zip.read(buf)) > 0) out.write(buf, 0, n);
                    String name = entry.getName();
                    name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
                    map.put(name.toLowerCase(), out.toByteArray());
                }
            } finally {
                zip.close();
            }
        } catch (Exception e) {
            error = "emoji.zip: " + e;
        }
        pack = map;
        return map;
    }

    static void set(TextView view, String text) {
        view.setText(apply(view.getContext(), text, (int) (view.getTextSize() * 1.2f)));
    }

    static CharSequence apply(Context ctx, String text, int size) {
        if (text == null) return "";
        if (!reported) {
            reported = true;
            boolean ok = bitmap(ctx, "1f600.png") != null;
            Log.d("OldMax", "emoji 1f600.png: " + (ok ? "найден" : "НЕ найден " + error));
            try {
                android.widget.Toast.makeText(ctx, ok ? "Эмодзи: картинки найдены"
                        : "Эмодзи: картинки НЕ найдены " + error, android.widget.Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {
                // не главный поток: пропускаем сообщение
            }
        }
        SpannableString out = null;
        int i = 0;
        while (i < text.length()) {
            int first = text.codePointAt(i);
            int step = Character.charCount(first);
            if (isEmoji(first, text, i)) {
                int end = sequenceEnd(text, i);
                for (int e = end; e > i; e = lastBoundary(text, i, e)) {
                    String name = fileName(text.substring(i, e));
                    Bitmap b = bitmap(ctx, name);
                    if (b == null) continue;
                    if (out == null) out = new SpannableString(text);
                    BitmapDrawable d = new BitmapDrawable(ctx.getResources(), b);
                    d.setBounds(0, 0, size, size);
                    out.setSpan(new ImageSpan(d, ImageSpan.ALIGN_BOTTOM), i, e, 0);
                    step = e - i;
                    break;
                }
            }
            i += step;
        }
        return out == null ? text : out;
    }

    private static boolean isEmoji(int c, String s, int i) {
        if (c == 0xa9 || c == 0xae || c == 0x203c || c == 0x2049 || c == 0x2122 || c == 0x2139
                || c == 0x3030 || c == 0x303d || c == 0x3297 || c == 0x3299) return true;
        if (c >= 0x2190 && c <= 0x2bff) return true;
        if (c >= 0x1f000 && c <= 0x1faff) return true;
        return (c == '#' || c == '*' || (c >= '0' && c <= '9')) && i + 1 < s.length()
                && (s.charAt(i + 1) == 0xfe0f || s.charAt(i + 1) == 0x20e3);
    }

    /** Конец самой длинной возможной последовательности: модификаторы, ZWJ, флаги, кейкапы. */
    private static int sequenceEnd(String s, int start) {
        int first = s.codePointAt(start);
        int p = start + Character.charCount(first);
        boolean flag = first >= 0x1f1e6 && first <= 0x1f1ff;
        while (p < s.length()) {
            int c = s.codePointAt(p);
            int n = Character.charCount(c);
            if (c == 0xfe0f || c == 0x20e3 || (c >= 0x1f3fb && c <= 0x1f3ff)
                    || (c >= 0xe0020 && c <= 0xe007f)) {
                p += n;
            } else if (c == 0x200d && p + n < s.length()) {
                p += n + Character.charCount(s.codePointAt(p + n));
            } else if (flag && c >= 0x1f1e6 && c <= 0x1f1ff) {
                p += n;
                flag = false;
            } else {
                break;
            }
        }
        return p;
    }

    /** Предыдущая граница символа: на один символ короче. */
    private static int lastBoundary(String s, int start, int end) {
        int p = end - 1;
        if (p > start && Character.isLowSurrogate(s.charAt(p))) p--;
        return p;
    }

    /** Имя файла как в Twemoji: коды через дефис, fe0f только внутри составных (с 200d). */
    private static String fileName(String s) {
        boolean joined = s.indexOf(0x200d) >= 0;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c == 0xfe0f && !joined) continue;
            if (b.length() > 0) b.append('-');
            b.append(Integer.toHexString(c));
        }
        return b.append(".png").toString();
    }

    private static Bitmap bitmap(Context ctx, String name) {
        Bitmap b = cache.get(name);
        if (b != null) return b;
        if (missing.contains(name)) return null;
        byte[] data = pack(ctx).get(name);
        if (data != null) b = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (b == null && pack(ctx).isEmpty() && error.length() == 0) error = "в emoji.zip пусто";
        if (b == null) {
            missing.add(name);
            return null;
        }
        if (cache.size() > 200) cache.clear();
        cache.put(name, b);
        return b;
    }
}
