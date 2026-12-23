package ru.maxold.app;

import java.util.*;
import static ru.maxold.app.MaxPacket.map;

/** PUBLIC_SEARCH (60) и LINK_INFO (89), по Lovit-iOS и Komet. */
final class PublicSearch {
    static final class Hit {
        Map<?, ?> chat;
        String label;
    }

    static String term(String input) {
        return input.trim().replaceFirst("(?i)^(?:https?://)?(?:www\\.)?max\\.ru/", "")
                .replaceFirst("^@", "").split("[/?#]", -1)[0].trim();
    }

    static String phone(String input) {
        String s = input.trim().replaceAll("[\\s()\\-\\u00a0]", "");
        if (s.matches("8[0-9]{10}")) s = "7" + s.substring(1);
        if (s.matches("[0-9]{7,15}")) s = "+" + s;
        return s.matches("\\+[1-9][0-9]{6,14}") ? s : null;
    }

    private static Map<?, ?> object(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : Collections.emptyMap();
    }

    static void add(Map<Long, Hit> hits, Map<?, ?> item, long me) {
        Map<?, ?> chat = object(item.get("chat"));
        Map<?, ?> contact = object(item.get("contact"));
        if (contact.isEmpty()) contact = object(object(item.get("user")).get("contact"));
        if (contact.isEmpty()) contact = object(item.get("bot"));
        if (contact.containsKey("contact")) contact = object(contact.get("contact"));
        String kind;
        if (chat.isEmpty()) {
            long id = ChatTools.number(contact.get("id"));
            if (id <= 0 || me == 0 || id == me) return;
            Object name = contact.get("name");
            Object names = contact.get("names");
            if (names instanceof List && !((List<?>) names).isEmpty()) {
                Object first = object(((List<?>) names).get(0)).get("name");
                if (first == null) first = object(((List<?>) names).get(0)).get("firstName");
                if (first != null) name = first;
            }
            if (name == null) name = contact.get("link");
            Object options = contact.get("options");
            boolean bot = item.containsKey("bot") || "BOT".equals(contact.get("type"))
                    || (options instanceof Collection && ((Collection<?>) options).contains("BOT"));
            kind = bot ? "Бот" : "Профиль";
            chat = map("id", me ^ id, "type", "DIALOG", "title", name == null ? kind + " " + id : name,
                    "baseIconUrl", contact.get("baseUrl"), "link", contact.get("link"));
        } else {
            kind = "CHANNEL".equals(chat.get("type")) ? "Канал" :
                    "BOT".equals(chat.get("type")) ? "Бот" : "Группа";
        }
        long id = ChatTools.number(chat.get("id"));
        if (id == 0 || hits.containsKey(id)) return;
        Hit hit = new Hit();
        hit.chat = chat;
        String link = chat.get("link") == null ? "" : String.valueOf(chat.get("link"));
        hit.label = kind + (link.length() == 0 ? "" : " · @" + term(link));
        hits.put(id, hit);
    }

    static List<Hit> find(MainActivity ui, long me, String input) throws Exception {
        String q = term(input);
        Map<Long, Hit> hits = new LinkedHashMap<Long, Hit>();
        String number = phone(input);
        if (number != null) {
            try {
                Map<?,?> answer = ui.client().request(46,map("phone",number));
                add(hits,answer,me);
            } catch (MaxPacket.MaxError e) {
                if (!e.code.contains("not.found") && !e.code.contains("privacy")) throw e;
            }
            return new ArrayList<Hit>(hits.values());
        }
        Exception failure = null;
        boolean exact = !input.trim().equals(q) || q.toLowerCase(Locale.US).endsWith("bot");
        if (exact && q.matches("[a-zA-Z0-9_.-]+")) {
            try {
                add(hits, ui.client().request(89, map("link", "https://max.ru/" + q)), me);
            } catch (Exception e) { failure = e; }
        }
        try {
            Object result = ui.client().request(60, map("type", "ALL", "count", 20, "query", q)).get("result");
            if (result instanceof List) for (Object item : (List<?>) result) add(hits, object(item), me);
        } catch (Exception e) {
            if (hits.isEmpty()) throw e;
        }
        if (hits.isEmpty() && failure != null && !(failure instanceof MaxPacket.MaxError)) throw failure;
        return new ArrayList<Hit>(hits.values());
    }
}
