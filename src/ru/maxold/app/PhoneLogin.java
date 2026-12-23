package ru.maxold.app;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * Вход по номеру телефона, отдельно от остальных способов входа.
 * Всегда открывает своё чистое соединение как веб-клиент и использует собственный
 * постоянный deviceId, который не затирается входом по QR или token.txt.
 */
final class PhoneLogin {
    final MaxPacket conn;
    final String deviceId;
    private String phone, smsToken, trackId;

    PhoneLogin(MainActivity ui, SharedPreferences prefs) throws Exception {
        String id = prefs.getString("phoneDeviceId", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("phoneDeviceId", id).commit();
        }
        deviceId = id;
        // SMS приходят только веб-клиенту: как Android-клиент сервер код не отправляет
        conn = new MaxPacket(ui, id, true);
    }

    boolean alive() { return conn.alive; }

    void close() { conn.close(); }

    /** Запрашивает SMS. Возвращает безопасную сводку ответа (без токенов) для журнала. */
    String requestCode(String number) throws Exception {
        phone = number;
        Map<?, ?> r = conn.request(17, MaxPacket.map("phone", number, "type", "START_AUTH",
                "language", "ru"));
        Object raw = r.get("sms_token");
        if (raw == null) raw = r.get("token");
        if (raw == null) throw new IOException("нет sms_token, поля ответа: " + r.keySet());
        smsToken = String.valueOf(raw);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<?, ?> e : r.entrySet()) {
            if (String.valueOf(e.getKey()).toLowerCase().contains("token")) continue;
            sb.append(e.getKey()).append('=').append(e.getValue()).append(' ');
        }
        return sb.toString().trim();
    }

    void resend() throws Exception {
        conn.request(17, MaxPacket.map("phone", phone, "type", "RESEND", "language", "ru"));
    }

    Map<?, ?> confirm(String code) throws Exception {
        return conn.request(18, MaxPacket.map("token", smsToken, "verifyCode", code,
                "authTokenType", "CHECK_CODE"));
    }

    /** true, если у аккаунта есть пароль; подсказка попадёт в hint[0]. */
    boolean needsPassword(Map<?, ?> r, String[] hint) {
        Object challenge = r.get("passwordChallenge");
        if (!(challenge instanceof Map)) return false;
        Map<?, ?> c = (Map<?, ?>) challenge;
        trackId = String.valueOf(c.get("trackId"));
        hint[0] = c.get("hint") == null ? null : String.valueOf(c.get("hint"));
        return true;
    }

    Map<?, ?> password(String pwd) throws Exception {
        return conn.request(115, MaxPacket.map("trackId", trackId, "password", pwd));
    }
}
