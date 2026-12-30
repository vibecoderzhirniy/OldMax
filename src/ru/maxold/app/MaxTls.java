package ru.maxold.app;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.security.cert.*;
import java.util.*;
import org.bouncycastle.tls.*;
import org.bouncycastle.tls.crypto.TlsCertificate;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;

/** TLS 1.3 на Bouncy Castle. Отдельная проверка цепочек для медиасерверов. */
final class MaxTls {
    private Socket socket;
    private TlsClientProtocol protocol;

    MaxTls(MainActivity ui, String host, int port) throws Exception {
        this(ui, host, port, true);
    }

    /** check=false только для публичных запросов без секретов (проверка обновлений). */
    MaxTls(final MainActivity ui, final String host, int port, final boolean check) throws Exception {
        this(ui,host,port,check,false);
    }

    MaxTls(final MainActivity ui, final String host,int port,final boolean check,final boolean call) throws Exception {
        if(ui.offlineMode)throw new IOException("Включён офлайн-режим");
        final List<X509Certificate> roots = check ? loadRoots(ui) : null;
        try {
            socket = open(ui, host, port);
            socket.setSoTimeout(call?35000:15000);
            protocol = new TlsClientProtocol(socket.getInputStream(), socket.getOutputStream());
            protocol.connect(new DefaultTlsClient(new BcTlsCrypto(random())) {
                @Override
                protected ProtocolVersion[] getSupportedVersions() {
                    return call?new ProtocolVersion[]{ProtocolVersion.TLSv13,ProtocolVersion.TLSv12}:ProtocolVersion.TLSv13.only();
                }

                @Override
                protected Vector getSNIServerNames() {
                    Vector<ServerName> v = new Vector<ServerName>();
                    v.add(new ServerName(NameType.host_name, host.getBytes()));
                    return v;
                }

                public TlsAuthentication getAuthentication() {
                    return new ServerOnlyTlsAuthentication() {
                        public void notifyServerCertificate(TlsServerCertificate sc) throws IOException {
                            try {
                                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                                TlsCertificate[] list = sc.getCertificate().getCertificateList();
                                if(check&&LegacyTrust.check(ui,host,list))return;
                                X509Certificate[] chain = new X509Certificate[list.length];
                                for (int i = 0; i < list.length; i++) {
                                    chain[i] = (X509Certificate) cf.generateCertificate(
                                            new ByteArrayInputStream(list[i].getEncoded()));
                                }
                                if (!check) return;
                                if ("api2.oneme.ru".equalsIgnoreCase(host)) verify(chain,roots);
                                else MediaTrust.check(ui,chain,roots);
                                if (!hostMatches(chain[0], host)) {
                                    throw new CertificateException("Имя хоста не совпадает");
                                }
                            } catch (Exception e) {
                                ui.print("Сертификат отклонён: " + host + " (" + e.getClass().getSimpleName()
                                        + "): " + e.getMessage());
                                if (e instanceof CertificateExpiredException
                                        || e instanceof CertificateNotYetValidException) {
                                    ui.print("ОШИБКА: проверьте дату и время на телефоне");
                                }
                                throw new TlsFatalAlert(AlertDescription.bad_certificate, e);
                            }
                        }
                    };
                }
            });
        } catch (Exception e) {
            if (socket != null) socket.close();
            throw e;
        }
    }

    /**
     * Соединяется с сервером. DNS пробуем трижды, затем берём адрес прошлого удачного входа.
     * Подмена адреса безопасна: сертификат всё равно проверяется по имени хоста.
     */
    private static Socket open(MainActivity ui, String host, int port) throws Exception {
        android.content.SharedPreferences saved = ui.getSharedPreferences("net", 0);
        ui.print("Ищем адрес " + host + "…");
        InetAddress[] list = resolve(ui, host);
        if (list == null) {
            String ip = saved.getString(host, null);
            if (ip == null) {
                throw new IOException("Не найден адрес " + host + ". Проверьте интернет: "
                        + "переключите Wi-Fi/мобильную сеть, отключите VPN или перезагрузите телефон");
            }
            list = new InetAddress[] {InetAddress.getByName(ip)};
        }
        IOException last = null;
        for (InetAddress address : list) {
            ui.print("Подключаемся к " + address.getHostAddress() + "…");
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(address, port), 10000);
                ui.print("Связь есть, проверяем защиту (TLS)…");
                saved.edit().putString(host, address.getHostAddress()).commit();
                return s;
            } catch (IOException e) {
                last = e;
                ui.print("Не вышло: " + e.getMessage());
                s.close();
            }
        }
        throw new IOException("Нет связи с " + host + ": "
                + (last == null ? "нет адресов" : last.getMessage()));
    }

    /** Сначала DNS телефона (не дольше 5 с), затем прямой запрос к публичным DNS. */
    private static InetAddress[] resolve(MainActivity ui, final String host) throws Exception {
        final InetAddress[][] found = new InetAddress[1][];
        Thread system = new Thread(new Runnable() {
            public void run() {
                try {
                    found[0] = InetAddress.getAllByName(host);
                } catch (Exception ignored) {
                    // ниже спросим другие DNS
                }
            }
        });
        system.setDaemon(true);
        system.start();
        system.join(5000);
        if (found[0] != null) return found[0];
        for (String server : new String[] {"77.88.8.8", "8.8.8.8", "1.1.1.1"}) {
            ui.print("DNS телефона молчит, спрашиваем " + server + "…");
            try {
                InetAddress[] list = askDns(host, server);
                if (list.length > 0) return list;
            } catch (Exception e) {
                ui.print("Не вышло: " + e.getMessage());
            }
        }
        return null;
    }

    /** Простой DNS-запрос типа A по UDP. */
    private static InetAddress[] askDns(String host, String server) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(bytes);
        int id = new Random().nextInt(65536);
        o.writeShort(id);
        o.writeShort(0x0100);
        o.writeShort(1);
        o.writeShort(0);
        o.writeShort(0);
        o.writeShort(0);
        for (String label : host.split("\\.")) {
            o.writeByte(label.length());
            o.writeBytes(label);
        }
        o.writeByte(0);
        o.writeShort(1);
        o.writeShort(1);
        byte[] query = bytes.toByteArray();

        byte[] buf = new byte[1500];
        DatagramPacket answer = new DatagramPacket(buf, buf.length);
        DatagramSocket udp = new DatagramSocket();
        try {
            udp.setSoTimeout(4000);
            udp.connect(InetAddress.getByName(server), 53);
            udp.send(new DatagramPacket(query, query.length));
            udp.receive(answer);
        } finally {
            udp.close();
        }

        DataInputStream in = new DataInputStream(
                new ByteArrayInputStream(buf, 0, answer.getLength()));
        if (in.readUnsignedShort() != id) throw new IOException("чужой ответ DNS");
        in.readUnsignedShort();
        in.readUnsignedShort();
        int count = in.readUnsignedShort();
        in.skipBytes(query.length - 8); // остаток заголовка и наш вопрос
        List<InetAddress> out = new ArrayList<InetAddress>();
        for (int i = 0; i < count; i++) {
            int n = in.readUnsignedByte();
            while (n != 0 && n < 0xc0) {
                in.skipBytes(n);
                n = in.readUnsignedByte();
            }
            if (n >= 0xc0) in.readUnsignedByte();
            int type = in.readUnsignedShort();
            in.skipBytes(6); // класс и TTL
            byte[] data = new byte[in.readUnsignedShort()];
            in.readFully(data);
            if (type == 1 && data.length == 4) out.add(InetAddress.getByAddress(host, data));
        }
        return out.toArray(new InetAddress[out.size()]);
    }

    InputStream in() { return protocol.getInputStream(); }
    OutputStream out() { return protocol.getOutputStream(); }

    void close() {
        try { protocol.close(); } catch (IOException ignored) { }
        try { socket.close(); } catch (IOException ignored) { }
    }

    /** На старых Android SecureRandom бывал слабым, поэтому подмешиваем /dev/urandom. */
    private static SecureRandom random() throws IOException {
        byte[] seed = new byte[48];
        DataInputStream in = new DataInputStream(new FileInputStream("/dev/urandom"));
        try { in.readFully(seed); } finally { in.close(); }
        SecureRandom r = new SecureRandom();
        r.setSeed(seed);
        return r;
    }

    private static List<X509Certificate> loadRoots(MainActivity ui) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<X509Certificate> out = new ArrayList<X509Certificate>();
        for (String name : new String[]{"Russian_Trusted_Root_CA.cer","isrgrootx1.pem","root-yr.pem"}) {
            InputStream in = ui.getAssets().open(name);
            try {
                out.add((X509Certificate) cf.generateCertificate(in));
            } finally {
                in.close();
            }
        }
        ui.print("Корневых сертификатов в assets: " + out.size());
        return out;
    }

    private static void verify(X509Certificate[] chain, List<X509Certificate> roots) throws Exception {
        X509Certificate cur = chain[0];
        cur.checkValidity();
        for (int depth = 0; depth <= chain.length; depth++) {
            for (X509Certificate r : roots) {
                if (Arrays.equals(r.getEncoded(), cur.getEncoded())) return;
                if (cur.getIssuerX500Principal().equals(r.getSubjectX500Principal())) {
                    r.checkValidity();
                    cur.verify(r.getPublicKey());
                    return;
                }
            }
            X509Certificate next = null;
            for (X509Certificate c : chain) {
                if (c != cur && cur.getIssuerX500Principal().equals(c.getSubjectX500Principal())) next = c;
            }
            if (next == null || next.getBasicConstraints() < 0) break;
            next.checkValidity();
            cur.verify(next.getPublicKey());
            cur = next;
        }
        throw new CertificateException("Цепочка не ведёт к нашему корню");
    }

    private static boolean hostMatches(X509Certificate cert, String host) throws Exception {
        host = host.toLowerCase(Locale.US);
        Collection<List<?>> sans = cert.getSubjectAlternativeNames();
        if (sans == null) return false;
        for (List<?> e : sans) {
            if ((Integer) e.get(0) != 2) continue;
            String n = String.valueOf(e.get(1)).toLowerCase(Locale.US);
            if (n.equals(host)) return true;
            int dot = host.indexOf('.');
            if (n.startsWith("*.") && dot > 0 && host.substring(dot).equals(n.substring(1))) return true;
        }
        return false;
    }

    static String mediaError(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateExpiredException || cause instanceof CertificateNotYetValidException)
                return "Проверьте дату и время телефона. Сертификат вне срока действия.";
            if (cause instanceof CertificateException || String.valueOf(cause.getMessage()).contains("bad_certificate"))
                return "Не удалось проверить сертификат медиасервера. Проверьте дату и сеть.";
            if (cause == cause.getCause()) break;
        }
        return null;
    }
}
