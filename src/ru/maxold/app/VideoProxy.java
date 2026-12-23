package ru.maxold.app;

import java.io.*;
import java.net.*;

/** Локальный прокси 127.0.0.1: системный плеер не умеет TLS 1.3, поэтому видео тянем через наш MaxTls. */
final class VideoProxy {
    private static ServerSocket server;
    private static volatile String target;
    private static volatile String certificateError;

    static String error() { return certificateError; }
    private static MainActivity owner;

    static synchronized String start(MainActivity ui, String url) throws Exception {
        owner = ui;
        certificateError = null;
        target = url;
        if (server == null) {
            server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(new Runnable() {
                public void run() {
                    while (true) {
                        try {
                            final Socket s = server.accept();
                            new Thread(new Runnable() {
                                public void run() { serve(s); }
                            }).start();
                        } catch (IOException e) {
                            return;
                        }
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }
        return "http://127.0.0.1:" + server.getLocalPort() + "/video.mp4";
    }

    private static String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] end = {13, 10, 13, 10};
        int match = 0;
        while (b.size() < 16384) {
            int c = in.read();
            if (c < 0) break;
            b.write(c);
            match = c == end[match] ? match + 1 : (c == 13 ? 1 : 0);
            if (match == 4) break;
        }
        return b.toString("ISO-8859-1");
    }

    private static void serve(Socket s) {
        MaxTls tls = null;
        try {
            s.setSoTimeout(30000);
            String range = null;
            for (String line : readHeaders(s.getInputStream()).split("\r\n")) {
                if (line.toLowerCase().startsWith("range:")) range = line.substring(6).trim();
            }
            String address = target;
            for (int hop = 0; hop < 4; hop++) {
                URL u = new URL(address);
                if (!"https".equals(u.getProtocol())) throw new IOException("Видео требует HTTPS");
                tls = new MaxTls(owner, u.getHost(), u.getPort() < 0 ? 443 : u.getPort());
                StringBuilder q = new StringBuilder("GET " + u.getFile() + " HTTP/1.1\r\nHost: "
                        + u.getHost() + "\r\nConnection: close\r\n");
                if (range != null) q.append("Range: ").append(range).append("\r\n");
                tls.out().write((q + "\r\n").getBytes("US-ASCII"));
                tls.out().flush();
                String head = readHeaders(tls.in());
                if (head.indexOf("\r\n") < 0) break;
                String status = head.substring(0, head.indexOf("\r\n"));
                String location = null;
                for (String line : head.split("\r\n")) {
                    if (line.toLowerCase().startsWith("location:")) location = line.substring(9).trim();
                }
                if (location != null && (status.contains(" 301") || status.contains(" 302")
                        || status.contains(" 307") || status.contains(" 308"))) {
                    tls.close();
                    tls = null;
                    address = new URL(u,location).toString();
                    continue;
                }
                OutputStream o = s.getOutputStream();
                StringBuilder h = new StringBuilder(status + "\r\n");
                for (String line : head.split("\r\n")) {
                    String l = line.toLowerCase();
                    if (l.startsWith("content-type:") || l.startsWith("content-length:")
                            || l.startsWith("content-range:") || l.startsWith("accept-ranges:")) {
                        h.append(line).append("\r\n");
                    }
                }
                h.append("Connection: close\r\n\r\n");
                o.write(h.toString().getBytes("ISO-8859-1"));
                byte[] buf = new byte[16384];
                try {
                    int n;
                    while ((n = tls.in().read(buf)) > 0) o.write(buf, 0, n);
                } catch (IOException ignored) {
                    // плеер закрыл соединение при перемотке или сервер завершил передачу
                }
                o.flush();
                break;
            }
        } catch (Exception e) {
            String error = MaxTls.mediaError(e);
            if (error != null) certificateError = error;
        } finally {
            if (tls != null) tls.close();
            try { s.close(); } catch (IOException ignored) { }
        }
    }
}
