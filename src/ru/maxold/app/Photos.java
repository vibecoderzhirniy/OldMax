package ru.maxold.app;

import android.graphics.*;
import android.widget.ImageView;
import java.io.*;
import java.net.URL;
import java.util.*;

/** Загрузка картинок по HTTPS через наш TLS. */
final class Photos {
    private static final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();

    private static final Map<String, Bitmap> small = new LinkedHashMap<String, Bitmap>(16, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 80; }
    };
    private static final java.util.concurrent.ExecutorService avatars =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    static void avatar(final MainActivity ui, final String url, final ImageView view) {
        Bitmap ready = small.get(url);
        if (ready != null) { view.setImageBitmap(ready); return; }
        if(ui.offlineMode)return;
        avatars.execute(new Runnable() {
            public void run() {
                try {
                    Bitmap b = load(ui, url, 96);
                    int side = Math.max(b.getWidth(), b.getHeight());
                    if (side > 96) b = Bitmap.createScaledBitmap(b, b.getWidth() * 96 / side,
                            b.getHeight() * 96 / side, true);
                    final Bitmap got = b;
                    ui.runOnUiThread(new Runnable() {
                        public void run() { small.put(url, got); view.setImageBitmap(got); }
                    });
                } catch (Throwable ignored) { }
            }
        });
    }

    static void show(final MainActivity ui, final String url, final ImageView view) {
        final boolean full = view instanceof ZoomImage;
        view.setImageResource(android.R.drawable.ic_menu_gallery);
        Bitmap ready = full ? null : cache.get(url);
        if (ready != null) { view.setImageBitmap(ready); return; }
        if(ui.offlineMode)return;
        images.execute(new Runnable() {
            public void run() {
                Bitmap b = null;
                String error = null;
                try { b = load(ui, url, full ? 1280 : 480); }
                catch (Throwable e) { error = e.getMessage(); }
                final Bitmap got = b;
                final String failed = got == null ? "Картинка: " + error : null;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        if (failed != null) {
                            android.widget.Toast.makeText(ui, failed,
                                    android.widget.Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!full) {
                            if (cache.size() >= 6) cache.clear();
                            cache.put(url, got);
                        }
                        view.setImageBitmap(got);
                    }
                });
            }
        });
    }

    private static final java.util.concurrent.ExecutorService images =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    static void clear() { cache.clear(); small.clear(); }

    /** Скачивает файл по HTTPS и возвращает сырые байты (для голосовых). */
    public static synchronized byte[] download(MainActivity ui, String address) throws Exception {
        URL u = new URL(address);
        if (!"https".equals(u.getProtocol())) throw new IOException("не https");
        MaxTls tls = new MaxTls(ui, u.getHost(), u.getPort() < 0 ? 443 : u.getPort());
        try {
            tls.out().write(("GET " + u.getFile() + " HTTP/1.0\r\nHost: " + u.getHost()
                    + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            tls.out().flush();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            try {
                int n;
                while ((n = tls.in().read(buf)) > 0 && all.size() < 4000000) all.write(buf, 0, n);
            } catch (IOException end) { }
            byte[] data = all.toByteArray();
            String head = new String(data, 0, Math.min(data.length, 4096), "ISO-8859-1");
            int body = head.indexOf("\r\n\r\n");
            if (body < 0) throw new IOException("плохой ответ");
            if (!head.substring(0, head.indexOf('\r')).contains(" 200"))
                throw new IOException("сервер не отдал файл");
            return Arrays.copyOfRange(data, body + 4, data.length);
        } finally {
            tls.close();
        }
    }

    static synchronized byte[] post(MainActivity ui, String address, String type, byte[] body)
            throws Exception {
        URL u = new URL(address);
        if (!"https".equals(u.getProtocol())) throw new IOException("адрес загрузки не https");
        MaxTls tls = new MaxTls(ui, u.getHost(), u.getPort() < 0 ? 443 : u.getPort());
        try {
            tls.out().write(("POST " + u.getFile() + " HTTP/1.0\r\nHost: " + u.getHost()
                    + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            tls.out().write(body);
            tls.out().flush();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try {
                int n;
                while ((n = tls.in().read(buf)) > 0) all.write(buf, 0, n);
            } catch (IOException end) { }
            byte[] data = all.toByteArray();
            String head = new String(data, 0, Math.min(data.length, 2048), "ISO-8859-1");
            int cut = head.indexOf("\r\n\r\n");
            if (cut < 0 || !head.startsWith("HTTP/") || head.charAt(9) != '2') {
                throw new IOException("сервер ответил: " + head.substring(0, Math.min(60, head.length())));
            }
            return Arrays.copyOfRange(data, cut + 4, data.length);
        } finally {
            tls.close();
        }
    }

    private static Bitmap load(MainActivity ui, String address, int max) throws Exception {
        File tmp = File.createTempFile("image-", ".tmp", ui.getCacheDir());
        try {
            MediaDownload.fetch(ui, address, tmp, 0, 24L * 1024 * 1024);
            long budget = Math.min(1600000L, Runtime.getRuntime().maxMemory() / 24);
            DataInputStream header = new DataInputStream(new FileInputStream(tmp));
            boolean webp;
            try {
                webp = tmp.length() >= 12 && header.readInt() == 0x52494646
                        && header.skipBytes(4) == 4 && header.readInt() == 0x57454250;
            } finally { header.close(); }
            if (webp) {
                try {
                    Bitmap decoded = WebPicture.read(tmp.getPath(),max,budget);
                    if (decoded != null) return decoded;
                } catch (LinkageError unavailable) {
                    android.util.Log.w("OldMax","Не удалось загрузить liboldwebp");
                }
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getPath(),o);
            if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Формат не поддерживается");
            o.inSampleSize = 1;
            while (Math.max(o.outWidth,o.outHeight) / o.inSampleSize > max
                    || (long)(o.outWidth/o.inSampleSize)*(o.outHeight/o.inSampleSize) > budget)
                o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            for (int attempt = 0; attempt < 3; attempt++, o.inSampleSize *= 2) {
                try {
                    Bitmap b = BitmapFactory.decodeFile(tmp.getPath(),o);
                    if (b != null) return b;
                } catch (OutOfMemoryError lowMemory) { }
            }
            throw new IOException("Не удалось открыть изображение");
        } finally { tmp.delete(); }
    }

    /** POST сырых байт с дополнительными заголовками (каждый заканчивается на \r\n). */
    static synchronized byte[] postRaw(MainActivity ui, String address, String type,
                                       String extraHeaders, byte[] body) throws Exception {
        URL u = new URL(address);
        if (!"https".equals(u.getProtocol())) throw new IOException("адрес загрузки не https");
        MaxTls tls = new MaxTls(ui, u.getHost(), u.getPort() < 0 ? 443 : u.getPort());
        try {
            tls.out().write(("POST " + u.getFile() + " HTTP/1.0\r\nHost: " + u.getHost()
                    + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                    + "\r\n" + extraHeaders + "Connection: close\r\n\r\n").getBytes("US-ASCII"));
            tls.out().write(body);
            tls.out().flush();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try {
                int n;
                while ((n = tls.in().read(buf)) > 0) all.write(buf, 0, n);
            } catch (IOException end) {
                // конец ответа без уведомления
            }
            byte[] data = all.toByteArray();
            String head = new String(data, 0, Math.min(data.length, 2048), "ISO-8859-1");
            int cut = head.indexOf("\r\n\r\n");
            if (cut < 0 || !head.startsWith("HTTP/") || head.charAt(9) != '2') {
                throw new IOException("сервер ответил: " + head.substring(0, Math.min(80, head.length())));
            }
            return Arrays.copyOfRange(data, cut + 4, data.length);
        } finally {
            tls.close();
        }
    }
}
