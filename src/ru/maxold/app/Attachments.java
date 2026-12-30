package ru.maxold.app;

import java.util.*;

final class Attachments {
    static String first(Map<?,?> m, String... keys) {
        for (String key : keys) {
            Object value = m.get(key);
            if (value instanceof String && !((String)value).trim().isEmpty()) return (String)value;
        }
        return null;
    }

    static String type(Map<?,?> m) {
        String s = first(m,"_type","type");
        return s == null ? "" : s.toUpperCase(Locale.US);
    }

    static String label(Map<?,?> a) {
        String t = type(a);
        if ("PHOTO".equals(t)) return "Фото";
        if ("VIDEO".equals(t)) return "1".equals(String.valueOf(a.get("videoType"))) ? "Кружок" : "Видео";
        if ("AUDIO".equals(t)) return "Голосовое";
        if ("FILE".equals(t) || "DOCUMENT".equals(t)) return "Документ";
        if ("STICKER".equals(t)) return "Стикер";
        if ("SHARE".equals(t)) return "Ссылка";
        if ("POLL".equals(t)) return "Опрос";
        if ("LOCATION".equals(t)) return "Геопозиция";
        if ("CONTACT".equals(t)) return "Контакт";
        if ("CALL".equals(t)) return "Звонок";
        if ("INLINE_KEYBOARD".equals(t)) return "Кнопки бота";
        if ("CONTROL".equals(t)) return "Событие чата";
        if ("FORWARD".equals(t) || "REPOST".equals(t)) return "Пересланное";
        return t.isEmpty() ? "Неизвестный формат" : "Неизвестный формат · " + t;
    }

    static String describe(Map<?,?> a) {
        if("CONTROL".equals(type(a))&&"system".equals(a.get("event"))){
            String event=first(a,"shortMessage","message");
            if(event!=null)return event;
        }
        if("CALL".equals(type(a))){
            long ms=ChatTools.number(a.get("durationMs"));
            if(ms<=0)ms=ChatTools.number(a.get("duration"));
            String kind="VIDEO".equals(a.get("callType"))?"Видеозвонок":"Звонок";
            return kind+" · "+ChatExtras.duration(ms);
        }
        String detail = first(a,"title","name","text","question","address","phone","event");
        String url = first(a,"url","link");
        if ("SHARE".equals(type(a)) && url != null)
            detail = detail == null ? url : detail + "\n" + url;
        if ("LOCATION".equals(type(a)) && a.get("latitude") != null && a.get("longitude") != null)
            detail = a.get("latitude") + ", " + a.get("longitude");
        return label(a) + (detail == null ? "" : ": " + detail);
    }

    static Map<?,?> forwarded(Map<?,?> message) {
        if (!(message.get("link") instanceof Map)) return null;
        Map<?,?> link = (Map<?,?>) message.get("link");
        if (!"FORWARD".equals(link.get("type")) && !"REPOST".equals(link.get("type"))) return null;
        return link.get("message") instanceof Map ? (Map<?,?>)link.get("message") : null;
    }

    static String preview(Map<?,?> message) {
        Map<?,?> inner = forwarded(message);
        if (inner != null) {
            String text = first(inner,"text");
            if (text != null) return "Переслано: " + text.replace('\n',' ');
            message = inner;
        }
        if (message.get("attaches") instanceof List)
            for (Object a : (List<?>)message.get("attaches"))
                if (a instanceof Map) return (inner == null ? "" : "Переслано: ") + label((Map<?,?>)a);
        return inner == null ? "" : "Пересланное сообщение";
    }
}
