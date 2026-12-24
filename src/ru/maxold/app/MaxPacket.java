package ru.maxold.app;

import java.io.*;
import java.util.*;

/** Одно соединение с MAX: запросы, MessagePack и LZ4. */
final class MaxPacket {
    private final MaxTls tls;
    private final DataInputStream in;
    private int seq;
    volatile boolean alive = true;

    MaxPacket(MainActivity ui, String deviceId, boolean web) throws Exception {
        tls = new MaxTls(ui, "api2.oneme.ru", 443);
        in = new DataInputStream(tls.in());
        Map<String, Object> ua = web ? map(
                "deviceType", "WEB", "pushDeviceType", "WEBPUSH", "appVersion", "26.11.9",
                "deviceName", "Chrome", "osVersion", "Windows", "screen", "1080x1920 1.0x",
                "headerUserAgent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0",
                "timezone", TimeZone.getDefault().getID(), "locale", "ru", "deviceLocale", "ru")
                : map(
                "deviceType", "ANDROID", "appVersion", "26.41.0", "osVersion", "Android 14",
                "timezone", TimeZone.getDefault().getID(), "screen", "xxhdpi 440dpi 1080x2340",
                "pushDeviceType", "GCM", "arch", "arm64-v8a", "locale", "ru",
                "buildNumber", 6931, "deviceName", "Google Pixel 7", "deviceLocale", "ru");
        request(6, map("clientSessionId", 1, "deviceId", deviceId, "userAgent", ua));
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    synchronized Map<?, ?> request(int opcode, Map<String, Object> payload) throws IOException {
        if (!alive) throw new IOException("Соединение закрыто");
        try {
            int mySeq = seq++ & 0xffff;
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            pack(new DataOutputStream(body), payload);
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(frame);
            o.writeByte(11);   // версия протокола MAX (было 10)
            o.writeByte(0);
            o.writeShort(mySeq);
            o.writeShort(opcode);
            o.writeInt(body.size());
            body.writeTo(o);
            tls.out().write(frame.toByteArray());
            tls.out().flush();

            while (true) {
                in.readUnsignedByte();
                int cmd = in.readUnsignedByte();
                int rseq = in.readUnsignedShort();
                int rop = in.readUnsignedShort();
                int packed = in.readInt();
                byte[] data = new byte[packed & 0xffffff];
                in.readFully(data);
                // пропускаем уведомления сервера, ждём ответ на свой запрос
                if (cmd == 0) {
                    deliverPush(rop, data, packed);   // уведомления сервера: печатает, новое сообщение
                    continue;
                }
                if (rseq != mySeq || rop != opcode) continue;
                if ((packed >>> 24) != 0) data = lz4(data);
                Object v = data.length == 0 ? null
                        : unpack(new DataInputStream(new ByteArrayInputStream(data)));
                Map<?, ?> m = v instanceof Map ? (Map<?, ?>) v : new HashMap<Object, Object>();
                if (cmd != 1) {
    throw new MaxError(m, opcode);
}
                return m;
            }
        } catch (MaxError e) {
            throw e;
        } catch (IOException e) {
            close();
            throw e;
        }
    }
    interface PushListener { void onPush(int opcode, Map<?, ?> payload); }
    static volatile PushListener push;

    private static void deliverPush(int opcode, byte[] raw, int packed) {
        PushListener l = push;
        if (l == null) return;
        try {
            byte[] d = (packed >>> 24) != 0 ? lz4(raw) : raw;
            if (d.length == 0) return;
            Object v = unpack(new DataInputStream(new ByteArrayInputStream(d)));
            if (v instanceof Map) l.onPush(opcode, (Map<?, ?>) v);
        } catch (Throwable ignored) {
            // любое непонятное событие просто пропускаем
        }
    }

static final class MaxError extends IOException {

    final String code;
    final int opcode;

    MaxError(Map<?, ?> m) {
        this(m, -1);
    }

    MaxError(Map<?, ?> m, int opcode) {

        super(buildMessage(m, opcode));

        this.opcode = opcode;

        Object raw = m == null
                ? null
                : m.get("error");

        this.code = raw == null
                ? "UNKNOWN_ERROR"
                : String.valueOf(raw);
    }

    private static String buildMessage(
            Map<?, ?> m,
            int opcode) {

        String code = "UNKNOWN_ERROR";

        if (m != null && m.get("error") != null) {
            code = String.valueOf(m.get("error"));
        }

        if (opcode >= 0) {
            return "Запрос " + opcode
                    + ": [" + code + "]";
        }

        return "[" + code + "]";
    }
}

    void close() {
        alive = false;
        tls.close();
    }

    static void pack(DataOutputStream o, Object v) throws IOException {
        // MessagePack nil must be encoded as nil, not the text "null".
        if (v == null) {
            o.writeByte(0xc0);
        } else if (v instanceof byte[]) {
            // Binary values (for example AUDIO.wave) must use MessagePack bin types.
            byte[] b = (byte[]) v;
            if (b.length <= 255) {
                o.writeByte(0xc4); // bin8
                o.writeByte(b.length);
            } else if (b.length <= 65535) {
                o.writeByte(0xc5); // bin16
                o.writeShort(b.length);
            } else {
                o.writeByte(0xc6); // bin32
                o.writeInt(b.length);
            }
            o.write(b);
        } else if (v instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) v;
            o.writeByte(0xde);
            o.writeShort(m.size());
            for (Map.Entry<?, ?> e : m.entrySet()) {
                pack(o, e.getKey());
                pack(o, e.getValue());
            }
        } else if (v instanceof List) {
            List<?> l = (List<?>) v;
            o.writeByte(0xdc);
            o.writeShort(l.size());
            for (Object x : l) pack(o, x);
        } else if (v instanceof Boolean) {
            o.writeByte((Boolean) v ? 0xc3 : 0xc2);
        } else if (v instanceof Byte) {
            byte number = (Byte) v;
            if (number < -32) o.writeByte(0xd0);
            o.writeByte(number);
        } else if (v instanceof Short) {
            o.writeByte(0xd1);          // int16
            o.writeShort((Short) v);
        } else if (v instanceof Integer) {
            o.writeByte(0xd2);
            o.writeInt((Integer) v);
        } else if (v instanceof Double) {
            o.writeByte(0xcb);
            o.writeDouble((Double)v);
        } else if (v instanceof Long) {
            o.writeByte(0xd3);
            o.writeLong((Long) v);
        } else {
            byte[] s = String.valueOf(v).getBytes("UTF-8");
            if(s.length>65535){o.writeByte(0xdb);o.writeInt(s.length);}
            else {o.writeByte(0xda);o.writeShort(s.length);}
            o.write(s);
        }
    }

    static Object unpack(DataInputStream i) throws IOException {
        int t = i.readUnsignedByte();
        if (t < 0x80) return (long) t;
        if (t >= 0xe0) return (long) (byte) t;
        if (t <= 0x8f) return readMap(i, t & 15);
        if (t <= 0x9f) return readList(i, t & 15);
        if (t <= 0xbf) return str(i, t & 31);
        switch (t) {
            case 0xc0: return null;
            case 0xc2: return false;
            case 0xc3: return true;
            case 0xc4: return bytes(i, i.readUnsignedByte());
            case 0xc5: return bytes(i, i.readUnsignedShort());
            case 0xc6: return bytes(i, i.readInt());
            case 0xc7: return ext(i, i.readUnsignedByte());
            case 0xc8: return ext(i, i.readUnsignedShort());
            case 0xc9: return ext(i, i.readInt());
            case 0xca: return (double) i.readFloat();
            case 0xcb: return i.readDouble();
            case 0xcc: return (long) i.readUnsignedByte();
            case 0xcd: return (long) i.readUnsignedShort();
            case 0xce: return i.readInt() & 0xffffffffL;
            case 0xcf: case 0xd3: return i.readLong();
            case 0xd0: return (long) i.readByte();
            case 0xd1: return (long) i.readShort();
            case 0xd2: return (long) i.readInt();
            case 0xd4: return ext(i, 1);
            case 0xd5: return ext(i, 2);
            case 0xd6: return ext(i, 4);
            case 0xd7: return ext(i, 8);
            case 0xd8: return ext(i, 16);
            case 0xd9: return str(i, i.readUnsignedByte());
            case 0xda: return str(i, i.readUnsignedShort());
            case 0xdb: return str(i, i.readInt());
            case 0xdc: return readList(i, i.readUnsignedShort());
            case 0xdd: return readList(i, i.readInt());
            case 0xde: return readMap(i, i.readUnsignedShort());
            case 0xdf: return readMap(i, i.readInt());
            default: throw new IOException("MessagePack: тип " + t);
        }
    }

    private static byte[] bytes(DataInputStream i, int n) throws IOException {
        byte[] b = new byte[n];
        i.readFully(b);
        return b;
    }

    private static byte[] ext(DataInputStream i, int n) throws IOException {
        i.readByte();
        return bytes(i, n);
    }

    private static String str(DataInputStream i, int n) throws IOException {
        return new String(bytes(i, n), "UTF-8");
    }

    private static Map<Object, Object> readMap(DataInputStream i, int n) throws IOException {
        Map<Object, Object> m = new LinkedHashMap<Object, Object>();
        while (n-- > 0) {
            Object k = unpack(i);
            m.put(k, unpack(i));
        }
        return m;
    }

    private static List<Object> readList(DataInputStream i, int n) throws IOException {
        List<Object> l = new ArrayList<Object>();
        while (n-- > 0) l.add(unpack(i));
        return l;
    }

    /** LZ4, блочный формат. */
    private static byte[] lz4(byte[] s) throws IOException {
        byte[] d = new byte[s.length * 4 + 64];
        int p = 0, n = 0;
        while (p < s.length) {
            int token = s[p++] & 255;
            int lit = token >>> 4;
            if (lit == 15) {
                int b;
                do { b = s[p++] & 255; lit += b; } while (b == 255);
            }
            d = grow(d, n + lit);
            System.arraycopy(s, p, d, n, lit);
            p += lit;
            n += lit;
            if (p >= s.length) break;
            int off = (s[p++] & 255) | (s[p++] & 255) << 8;
            int len = token & 15;
            if (len == 15) {
                int b;
                do { b = s[p++] & 255; len += b; } while (b == 255);
            }
            len += 4;
            if (off == 0 || off > n) throw new IOException("Неизвестный формат сжатия");
            d = grow(d, n + len);
            for (int k = 0; k < len; k++, n++) d[n] = d[n - off];
        }
        byte[] out = new byte[n];
        System.arraycopy(d, 0, out, 0, n);
        return out;
    }

    private static byte[] grow(byte[] d, int need) {
        if (need <= d.length) return d;
        byte[] x = new byte[Math.max(need, d.length * 2)];
        System.arraycopy(d, 0, x, 0, d.length);
        return x;
    }
}
