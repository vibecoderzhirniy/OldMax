package ru.maxold.app;

import java.io.*;
import java.net.URL;
import java.util.Arrays;

/** POST сырых байт по HTTPS с дополнительными заголовками. */
final class Raw {
    /** extraHeaders: каждая строка заканчивается на \r\n. */
    static synchronized byte[] post(MainActivity ui, String address, String type,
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
