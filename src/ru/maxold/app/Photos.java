package ru.maxold.app;

import android.graphics.*;
import android.widget.ImageView;
import java.io.*;
import java.net.URL;
import java.util.*;

/** Загрузка картинок по HTTPS через наш TLS. */
final class Photos {
    // Main thread only. Keep the most recent previews when a long album fills the cache.
    private static final Map<String, Bitmap> cache = new LinkedHashMap<String, Bitmap>(16,.75f,true);
    private static final Map<String,List<java.lang.ref.WeakReference<ImageView>>> pendingPhotos=new HashMap<>();
    private static int cacheBytes;
    private static int bytes(Bitmap image){return image.getRowBytes()*image.getHeight();}
    private static void remember(MainActivity ui,String key,Bitmap image){
        Bitmap old=cache.put(key,image);
        cacheBytes+=bytes(image)-(old==null?0:bytes(old));
        int max=Micro.lowMemory(ui)?512*1024:3*1024*1024;
        Iterator<Bitmap> it=cache.values().iterator();
        while((cacheBytes>max||cache.size()>24)&&it.hasNext()){
            cacheBytes-=bytes(it.next());it.remove();
        }
    }

    private static final Map<String, Bitmap> small = new LinkedHashMap<String, Bitmap>(16, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 80; }
    };
    private static final Map<String,List<java.lang.ref.WeakReference<ImageView>>> avatarWaiters=new HashMap<>();
    private static final java.util.concurrent.ExecutorService avatars =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    static void avatar(final MainActivity ui, final String url, final ImageView view) {
        Bitmap ready = small.get(url);
        if (ready != null) { view.setImageBitmap(ready); return; }
        if(ui.offlineMode)return;
        java.lang.ref.WeakReference<ImageView> waiter=new java.lang.ref.WeakReference<>(view);
        List<java.lang.ref.WeakReference<ImageView>> pending=avatarWaiters.get(url);if(pending!=null){pending.add(waiter);return;}
        ArrayList<java.lang.ref.WeakReference<ImageView>> first=new ArrayList<>();first.add(waiter);avatarWaiters.put(url,first);
        avatars.execute(new Runnable() {
            public void run() {
                try {
                    Bitmap b = load(ui, url, 96);
                    int side = Math.max(b.getWidth(), b.getHeight());
                    if (side > 96) b = Bitmap.createScaledBitmap(b, b.getWidth() * 96 / side,
                            b.getHeight() * 96 / side, true);
                    final Bitmap got = b;
                    ui.runOnUiThread(new Runnable() {
                        public void run() { if(Micro.lowMemory(ui)&&small.size()>=24)small.remove(small.keySet().iterator().next());small.put(url, got);List<java.lang.ref.WeakReference<ImageView>> waiting=avatarWaiters.remove(url);if(waiting!=null)for(java.lang.ref.WeakReference<ImageView> ref:waiting){ImageView target=ref.get();if(target!=null)target.setImageBitmap(got);} }
                    });
                } catch (Throwable ignored) {ui.runOnUiThread(()->avatarWaiters.remove(url));}
            }
        });
    }

    static void show(MainActivity ui,String url,ImageView view){
        show(ui,url,view,false);
    }

    static void show(MainActivity ui,String url,ImageView view,boolean album){
        boolean full=view instanceof ZoomImage;
        boolean low=Micro.lowMemory(ui);
        int max=full?(low?640:1280):album?(low?144:256):(low?240:480);
        String key=max+"|"+url;
        Bitmap ready=full?null:cache.get(key);
        if(ready!=null){view.setImageBitmap(ready);return;}
        view.setImageResource(android.R.drawable.ic_menu_gallery);
        if(ui.offlineMode)return;
        java.lang.ref.WeakReference<ImageView> target=new java.lang.ref.WeakReference<>(view);
        List<java.lang.ref.WeakReference<ImageView>> pending=pendingPhotos.get(key);
        if(pending!=null){pending.add(target);return;}
        List<java.lang.ref.WeakReference<ImageView>> waiters=new ArrayList<>();
        waiters.add(target);pendingPhotos.put(key,waiters);
        images.execute(()->{
            Bitmap result=null;
            String message=null;
            try{result=load(ui,url,max);}
            catch(Throwable error){message=error.getMessage();}
            final Bitmap image=result;
            final String failure=message;
            ui.runOnUiThread(()->{
                if(pendingPhotos.get(key)!=waiters)return;
                pendingPhotos.remove(key);
                if(image==null){
                    if(full&&target.get()!=null)android.widget.Toast.makeText(ui,"Картинка: "+failure,0).show();
                    return;
                }
                if(!full)remember(ui,key,image);
                for(java.lang.ref.WeakReference<ImageView> ref:waiters){
                    ImageView dest=ref.get();
                    if(dest!=null)dest.setImageBitmap(image);
                }
            });
        });
    }

    private static final java.util.concurrent.ExecutorService images =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    static void clear() { cache.clear();cacheBytes=0;pendingPhotos.clear();small.clear(); }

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
