package ru.maxold.app;

import java.io.*;
import java.net.URL;
import java.util.Locale;

final class MediaDownload {
    private static String line(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        while (s.length() < 8192) {
            int c = in.read();
            if (c < 0) throw new EOFException("Неполный ответ");
            if (c == 10) return s.toString().trim();
            if (c != 13) s.append((char)c);
        }
        throw new IOException("Слишком длинный заголовок");
    }

    static long copy(InputStream in, OutputStream out, long expected, long limit) throws IOException {
        if (!line(in).contains(" 200 ")) throw new IOException("Сервер не отдал файл");
        long length = -1;
        boolean chunks = false;
        for (int i = 0; ; i++) {
            if (i > 100) throw new IOException("Слишком много заголовков");
            String s = line(in).toLowerCase(Locale.US);
            if (s.length() == 0) break;
            if (s.startsWith("content-length:")) length = Long.parseLong(s.substring(15).trim());
            if (s.startsWith("transfer-encoding:") && s.contains("chunked")) chunks = true;
        }
        byte[] buffer = new byte[16384];
        long total = 0;
        do {
            long left = chunks ? Long.parseLong(line(in).split(";",2)[0].trim(),16)
                    : length >= 0 ? length : expected > 0 ? expected : Long.MAX_VALUE;
            if (chunks && left == 0) break;
            if (left < 0 || (left != Long.MAX_VALUE && left > limit - total))
                throw new IOException("Файл слишком большой");
            while (left > 0) {
                int n = in.read(buffer,0,(int)Math.min(buffer.length,left));
                if (n < 0) {
                    if (!chunks && length < 0 && expected <= 0) break;
                    throw new EOFException("Загрузка прервана");
                }
                total += n;
                if (total > limit) throw new IOException("Файл слишком большой");
                out.write(buffer,0,n);
                left -= n;
            }
            if (chunks && line(in).length() != 0) throw new IOException("Ошибка передачи");
        } while (chunks);
        if (total == 0 || (expected > 0 && expected != total)) throw new IOException("Неполный файл");
        return total;
    }

    static void fetch(MainActivity ui, String address, File f, long expected, long limit) throws Exception {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol()) || address.contains("\r") || address.contains("\n"))
            throw new IOException("Нужна ссылка HTTPS");
        MaxTls tls = new MaxTls(ui, url.getHost(), url.getPort() < 0 ? 443 : url.getPort());
        try {
            tls.out().write(("GET " + url.getFile() + " HTTP/1.0\r\nHost: " + url.getHost()
                    + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            tls.out().flush();
            FileOutputStream out = new FileOutputStream(f);
            try { copy(new BufferedInputStream(tls.in()),out,expected,limit); }
            finally { out.close(); }
        } finally { tls.close(); }
    }

    static File save(MainActivity ui, String address, String name, long size) throws Exception {
        File dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Нет доступа к Загрузкам");
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.length() == 0 || name.startsWith(".")) name = "OldMax_" + name;
        File tmp = File.createTempFile("oldmax-", ".part", dir);
        try {
            fetch(ui,address,tmp,size,Long.MAX_VALUE);
            synchronized (MediaDownload.class) {
                File dest = new File(dir,name);
                for (int i = 1; dest.exists(); i++) dest = new File(dir,i + "_" + name);
                if (!tmp.renameTo(dest)) throw new IOException("Не удалось сохранить файл");
                return dest;
            }
        } finally { tmp.delete(); }
    }
}
