package ru.maxold.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.json.JSONObject;

/** Проверка новой версии на GitHub Releases. Приложение само ничего не скачивает и не ставит. */
final class Update {
    /** Репозиторий в формате «владелец/название». ЗАМЕНИТЕ на свой. */
    private static final String REPO = "vibecoderzhirniy/OldMax";
    private static final long EVERY = 6L * 60 * 60 * 1000;
    private static boolean running;

    static void check(final MainActivity ui) {
        final SharedPreferences prefs = ui.getSharedPreferences("upd", 0);
        long now = System.currentTimeMillis();
        if (running || now - prefs.getLong("last", 0) < EVERY) return;
        running = true;
        prefs.edit().putLong("last", now).commit();
        new Thread(new Runnable() {
            public void run() {
                try {
                    JSONObject release = new JSONObject(get(ui));
                    String tag = release.optString("tag_name", "");
                    if (!tag.matches("[0-9A-Za-z._-]{1,20}")) return;
                    String mine = ui.getPackageManager().getPackageInfo(ui.getPackageName(), 0).versionName;
                    Log.d("OldMax", "обновления: у нас " + mine + ", на GitHub " + tag);
                    if (newer(tag, mine) && !tag.equals(prefs.getString("skip", ""))) {
                        offer(ui, prefs, tag, release.optString("body", ""));
                    }
                } catch (Exception e) {
                    Log.d("OldMax", "обновления: " + e);
                } finally {
                    running = false;
                }
            }
        }).start();
    }

    private static void offer(final MainActivity ui, final SharedPreferences prefs,
                              final String tag, String notes) {
        if (notes.length() > 500) notes = notes.substring(0, 500) + "…";
        final String text = "Вышла версия " + tag + (notes.length() > 0 ? "\n\n" + notes : "");
        final String page = "https://github.com/" + REPO + "/releases/latest";
        ui.runOnUiThread(new Runnable() {
            public void run() {
                if (!ui.foreground) {
                    ui.notifyMessage("OldMax", "Вышла новая версия " + tag);
                    return;
                }
                if (ui.isFinishing()) return;
                new AlertDialog.Builder(ui)
                        .setTitle("Обновление")
                        .setMessage(text)
                        .setPositiveButton("Скачать", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                try {
                                    ui.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page)));
                                } catch (Exception e) {
                                    ((android.text.ClipboardManager) ui.getSystemService(
                                            android.content.Context.CLIPBOARD_SERVICE)).setText(page);
                                    android.widget.Toast.makeText(ui, "Ссылка скопирована: " + page,
                                            android.widget.Toast.LENGTH_LONG).show();
                                }
                            }
                        })
                        .setNeutralButton("Позже", null)
                        .setNegativeButton("Пропустить", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                prefs.edit().putString("skip", tag).commit();
                            }
                        })
                        .show();
            }
        });
    }

    /** true, если версия a новее b: сравниваем числа через точки, «v» и хвосты игнорируем. */
    static boolean newer(String a, String b) {
        String[] x = a.replaceAll("^[^0-9]*", "").split("[^0-9]+");
        String[] y = b.replaceAll("^[^0-9]*", "").split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && x[i].length() > 0 ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && y[i].length() > 0 ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    /**
     * Запрос к api.github.com. Сертификат здесь не проверяется, потому что цепочка GitHub
     * меняется. Это безопасно: от ответа берём только номер версии, а ссылку строим сами.
     */
    private static String get(MainActivity ui) throws Exception {
        MaxTls tls = new MaxTls(ui, "api.github.com", 443, false);
        try {
            tls.out().write(("GET /repos/" + REPO + "/releases/latest HTTP/1.0\r\n"
                    + "Host: api.github.com\r\nUser-Agent: OldMax\r\n"
                    + "Accept: application/vnd.github+json\r\nConnection: close\r\n\r\n")
                    .getBytes("US-ASCII"));
            tls.out().flush();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try {
                int n;
                while ((n = tls.in().read(buf)) > 0 && all.size() < 400000) all.write(buf, 0, n);
            } catch (IOException end) {
                // конец ответа без уведомления
            }
            String data = new String(all.toByteArray(), "UTF-8");
            int cut = data.indexOf("\r\n\r\n");
            if (cut < 0 || !data.startsWith("HTTP/") || !data.substring(0, 20).contains(" 200")) {
                throw new IOException("GitHub ответил: " + data.substring(0, Math.min(40, data.length())));
            }
            return data.substring(cut + 4);
        } finally {
            tls.close();
        }
    }
}
