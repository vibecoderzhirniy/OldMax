package ru.maxold.app;

import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;
import org.json.JSONArray;
import static ru.maxold.app.MaxPacket.map;

/** Вкладки, список чатов, переписка и отправка фото. Методы экрана вызываются в UI-потоке. */
final class Chats {
    private static final class Row {
        int kind;                 // 0 раздел, 1 чат, 2 сообщение
        String name, text, photo, time, avatar;
        boolean mine, animate;
        boolean audio;
        boolean group;
        int ticks;                // 0 нет, 1 отправлено, 2 прочитано
        Object msgId, fileId, videoId;
        String quote, reactions, fileName, attachToken;
        long fileSize;
        boolean fileAttach, videoAttach, circle, sticker;
        String direct, poster;
        List<Row> media;
        Map<?, ?> chat;
        int unread, senderColor;
        long voiceMs;
        byte[] wave;
    }

    private final MainActivity ui;
    private ChatAdmin admin, avatarTarget;
    private Object lastVisibleMessage;
    private List<?> chats;
    private final long me;
    private String myName = "Я", myPhone = "";
    private final Map<Long, String> names = new HashMap<>();
    private final Map<Long, String> avatars = new HashMap<>();
    private String myAvatar;
    private Map<?, ?> current;
    private ListView messages;

    // автообновление
    private final android.os.Handler poll = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean polling, listBusy, refreshPending;
    private volatile boolean busy;
    private List<?> loaded = Collections.emptyList();
    private boolean atStart;
    private Button older;
    private long newestMessageTime;
    private int ticks, tab, shown;
    private long lastTyping, typingUntil;
    private View emojiBox;
    private TextView topTitle;
    private String topTitleText = "";
    private TextView replyLabel;
    private Map<String, Object> replyLink;
    private String sig = "", query = "", markedKey = "";
    private List<Row> listRows;
    private BaseAdapter listAdapter;
    private boolean listContacts;
    private boolean unreadOnly;
    private TextView listTitle;
    private final android.content.SharedPreferences pins;

    private Chats(MainActivity ui, Map<?, ?> login) {
        this.ui = ui;
        List<?> c = (List<?>) login.get("chats");
        chats = c == null ? new ArrayList<Object>() : c;
        for (Object o : chats) {
            newestMessageTime = Math.max(newestMessageTime, ChatTools.lastTime((Map<?, ?>) o));
        }
        Map<?, ?> p = (Map<?, ?>) login.get("profile");
        Map<?, ?> contact = p == null ? null : (Map<?, ?>) p.get("contact");
        me = contact == null ? 0 : num(contact.get("id"));
        pins = ui.getSharedPreferences("pins_" + me, 0);
        if (contact != null) {
            List<?> n = (List<?>) contact.get("names");
            if (n != null && !n.isEmpty()) myName = String.valueOf(((Map<?, ?>) n.get(0)).get("name"));
            if (contact.get("baseUrl") != null) myAvatar = String.valueOf(contact.get("baseUrl"));
            if (contact.get("phone") != null) myPhone = "+" + contact.get("phone");
        }
    }

    static long num(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : Long.parseLong(String.valueOf(o));
    }

    static void open(final MainActivity ui, Map<?, ?> login) throws Exception {
        final Chats c = new Chats(ui, login);
        Set<Long> ids = new HashSet<>();
        for (Object o : c.chats) {
            long other = c.peer((Map<?, ?>) o);
            if (other != 0) ids.add(other);
        }
        c.loadNames(ids);
        ui.runOnUiThread(new Runnable() {
            public void run() {
                ui.chats = c;
                Skin.load(ui);
                try {
                    c.showMain(0);
                    ui.resumePolling();
                } catch (Throwable e) {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    TextView t = new TextView(ui);
                    t.setText("Ошибка экрана:\n" + sw);
                    ScrollView s = new ScrollView(ui);
                    s.addView(t);
                    ui.setContentView(s);
                }
            }
        });
    }

    private long peer(Map<?, ?> chat) {
        Map<?, ?> p = (Map<?, ?>) chat.get("participants");
        if (chat.get("title") != null || p == null) return 0;
        for (Object k : p.keySet()) if (num(k) != me) return num(k);
        return 0;
    }

    private void loadNames(Set<Long> ids) throws Exception {
        ids.removeAll(names.keySet());
        if (ids.isEmpty()) return;
        Map<?, ?> r = ui.client().request(32, map("contactIds", new ArrayList<>(ids)));
        List<?> list = (List<?>) r.get("contacts");
        if (list == null) return;
        for (Object o : list) {
            Map<?, ?> c = (Map<?, ?>) o;
            List<?> n = (List<?>) c.get("names");
            if (n != null && !n.isEmpty()) {
                names.put(num(c.get("id")), String.valueOf(((Map<?, ?>) n.get(0)).get("name")));
            }
            if (c.get("baseUrl") != null) {
                avatars.put(num(c.get("id")), String.valueOf(c.get("baseUrl")));
            }
        }
    }

    private String title(Map<?, ?> chat) {
        if (chat.get("title") != null) return String.valueOf(chat.get("title"));
        if (num(chat.get("id")) == 0) return "Избранное";
        String n = names.get(peer(chat));
        return n != null ? n : "Чат " + chat.get("id");
    }

    private String avatarOf(Map<?, ?> chat) {
        if (chat.get("baseIconUrl") != null) return String.valueOf(chat.get("baseIconUrl"));
        return avatars.get(peer(chat));
    }

    private String lastText(Map<?, ?> chat) {
        Map<?, ?> last = (Map<?, ?>) chat.get("lastMessage");
        return last == null || last.get("text") == null ? ""
                : String.valueOf(last.get("text")).replace('\n', ' ');
    }

    private String preview(Map<?, ?> chat) {
        Map<?, ?> last = (Map<?, ?>) chat.get("lastMessage");
        if (last == null) return "";
        String text = lastText(chat);
        if (text.length() == 0) text = Attachments.preview(last);
        Object sender = last.get("sender");
        if (text.length() > 0 && sender != null && num(sender) == me) text = "Вы: " + text;
        return text;
    }

    /** «Сегодня», «Вчера» или null для более старых дат. */
    private static String nearDay(Date when) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd");
        Calendar c = Calendar.getInstance();
        if (f.format(when).equals(f.format(c.getTime()))) return "Сегодня";
        c.add(Calendar.DAY_OF_MONTH, -1);
        return f.format(when).equals(f.format(c.getTime())) ? "Вчера" : null;
    }

    private static String listTime(Map<?, ?> chat) {
        Map<?, ?> last = (Map<?, ?>) chat.get("lastMessage");
        if (last == null || last.get("time") == null) return "";
        Date when = new Date(num(last.get("time")));
        String day = nearDay(when);
        if ("Вчера".equals(day)) return day;
        return new SimpleDateFormat(day == null ? "dd.MM" : "HH:mm").format(when);
    }

    private BaseAdapter adapter(final List<Row> rows) {
        return new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public int getViewTypeCount() { return 4; }
            public int getItemViewType(int i) { return rows.get(i).kind; }
            public boolean areAllItemsEnabled() { return false; }
            public boolean isEnabled(int i) { return rows.get(i).kind == 1 || rows.get(i).kind == 2; }
            public View getView(int i, View old, ViewGroup parent) {
                Row r = rows.get(i);
                if (r.kind == 0) {
                    TextView t = Skin.text(ui, "\u25be " + r.name, 13, Skin.BLUE);
                    t.setTypeface(Typeface.DEFAULT_BOLD);
                    t.setBackgroundDrawable(Skin.glossy(ui, Skin.GLASS, 0, 0xffa9c9e8));
                    Skin.pad(t, 4, 10);
                    return t;
                }
                if (r.kind == 3) {
                    TextView day = Skin.text(ui, r.name, 11, Skin.FADED);
                    day.setGravity(Gravity.CENTER);
                    Skin.pad(day, 6, 0);
                    return day;
                }
                if (r.kind == 2) return messageView(r);
                LinearLayout row = new LinearLayout(ui);
                    if (Skin.material) row.setBackgroundDrawable(Skin.shape(ui,R.drawable.m3_surface,Skin.ZEBRA));
                    else row.setBackgroundColor(i % 2 == 0 ? 0xffffffff : Skin.ZEBRA);
                Skin.pad(row, 6, 10);
                LinearLayout col = new LinearLayout(ui);
                col.setOrientation(LinearLayout.VERTICAL);
                if (r.kind == 1) {
                    TextView badge = Skin.text(ui, r.name.length() == 0 ? "?"
                            : r.name.substring(0, 1).toUpperCase(), 20, 0xffffffff);
                    badge.setGravity(Gravity.CENTER);
                    badge.setTypeface(Typeface.DEFAULT_BOLD);
                    int[] c = {0xffd2691c, 0xff3f9a52, 0xff3f78b5, 0xff9a52a8};
                    int base = c[(r.name.hashCode() & 0x7fffffff) % 4];
                    badge.setBackgroundDrawable(Skin.glossy(ui,
                            new int[] {base | 0x00404040, base, base & 0xffc0c0c0, base}, 6, 0xff557766));
                    LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(
                            Skin.dp(ui, 42), Skin.dp(ui, 42));
                    b.rightMargin = Skin.dp(ui, 10);
                    FrameLayout frame = new FrameLayout(ui);
                    frame.addView(badge, new FrameLayout.LayoutParams(-1, -1));
                    if (r.avatar != null) {
                        ImageView av = new ImageView(ui);
                        av.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        frame.addView(av, new FrameLayout.LayoutParams(-1, -1));
                        Photos.avatar(ui, r.avatar, av);
                    }
                    row.addView(frame, b);
                    TextView name = Skin.text(ui, r.name, 16, Skin.INK);
                    name.setTypeface(Typeface.DEFAULT_BOLD);
                    name.setSingleLine(true);
                    TextView last = Skin.text(ui, r.text, 13, Skin.FADED);
                    last.setSingleLine(true);
                    Emoji.set(last, r.text);
                    LinearLayout upper = new LinearLayout(ui);
                    upper.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                    upper.addView(Skin.text(ui, r.time == null ? "" : r.time, 11, Skin.FADED));
                    LinearLayout lower = new LinearLayout(ui);
                    lower.addView(last, new LinearLayout.LayoutParams(0, -2, 1));
                    if (r.unread > 0) {
                        TextView count = Skin.text(ui, r.unread > 99 ? "99+" : String.valueOf(r.unread),
                                11, 0xffffffff);
                        count.setTypeface(Typeface.DEFAULT_BOLD);
                        if (Skin.custom && !Skin.material) count.setTextColor(0xff101010);
                        count.setGravity(Gravity.CENTER);
                        count.setMinWidth(Skin.dp(ui, 20));
                        count.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
                        Skin.pad(count, 1, 5);
                        lower.addView(count);
                        last.setTypeface(Typeface.DEFAULT_BOLD);
                        last.setTextColor(Skin.INK);
                    }
                    col.addView(upper);
                    col.addView(lower);
                } else {
                    TextView head = Skin.text(ui, r.name + " (" + r.time + "):", 13,
                            r.mine ? Skin.BLUE : Skin.RED);
                    head.setTypeface(Typeface.DEFAULT_BOLD);
                    col.addView(head);
                    if (r.text.length() > 0) col.addView(Skin.text(ui, r.text, 15, Skin.INK));
                    if (r.photo != null) {
                                                if (r.audio) {
                            col.addView(new VoiceBubble(ui, r.photo, r.voiceMs, r.wave),
                                    new LinearLayout.LayoutParams(Skin.dp(ui, 170), Skin.dp(ui, 46)));
                        } else {
                            ImageView image = new ImageView(ui);
                            Photos.show(ui, r.photo, image);
                            col.addView(image, new LinearLayout.LayoutParams(
                                    Skin.dp(ui, 200), Skin.dp(ui, 200)));
                        }
                    }
                }
                row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                return row;
            }
        };
    

	}
    /** Сообщение в виде облачка с хвостиком. */
    private void renderMedia(LinearLayout bubble, final Row r, int screen) {
        if (r.photo != null) {
            if (r.audio) {
                bubble.addView(new VoiceBubble(ui, r.photo, r.voiceMs, r.wave),
                        new LinearLayout.LayoutParams(Skin.dp(ui, 170), Skin.dp(ui, 46)));
            } else {
                ImageView image = new ImageView(ui);
                if (manualPictures()) image.setImageResource(android.R.drawable.ic_menu_gallery);
                else Photos.show(ui, r.photo, image);
                final String url = r.photo;
                image.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { showPhoto(url); }
                });
                int side = Math.min(Skin.dp(ui, 200), screen * 55 / 100);
                bubble.addView(image, new LinearLayout.LayoutParams(side, side));
            }
        }
        final Row item = r;
        if (r.fileAttach) {
            Button file = Skin.button(ui, r.fileName + (r.fileSize > 0 ? " (" + sizeText(r.fileSize) + ")" : ""),
                    Skin.GLASS, 0xff5b8fc4, 12);
            file.setMaxWidth(screen * 60 / 100);
            file.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openFile(item); }
            });
            bubble.addView(file);
        }
        if (r.sticker && r.direct != null) {
            Button save = Skin.button(ui,"Скачать стикер",Skin.GLASS,0xff5b8fc4,12);
            save.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { saveMedia(item, false); }
            });
            bubble.addView(save);
        }
        if (r.videoAttach) {
            if (r.poster != null && !manualPictures()) {
                ImageView poster = new ImageView(ui);
                Photos.show(ui,r.poster,poster);
                poster.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { playVideo(item); }
                });
                int side = Math.min(Skin.dp(ui,160),screen/2);
                bubble.addView(poster,new LinearLayout.LayoutParams(side,r.circle ? side : side*9/16));
            }
            long sec = r.voiceMs / 1000;
            Button video = Skin.button(ui, (r.circle ? "Кружок " : "Видео ") + sec / 60 + ":"
                    + (sec % 60 < 10 ? "0" : "") + sec % 60, Skin.GLASS, 0xff5b8fc4, 13);
            video.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { playVideo(item); }
            });
            bubble.addView(video);
            Button save = Skin.button(ui,"Скачать",Skin.GLASS,0xff5b8fc4,12);
            save.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { saveMedia(item, true); }
            });
            bubble.addView(save);
        }
    }

    private View messageView(Row r) {
        int tw = Skin.material ? 0 : Bubble.tailWidth(ui), h = Skin.dp(ui, Skin.material ? 11 : 8), v = Skin.dp(ui, 5);
        int screen = ui.getResources().getDisplayMetrics().widthPixels;
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(row, 3, 6);
        // иначе кнопки внутри облачка не дают нажать на само сообщение
        row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (r.group && !r.mine) {
            TextView who = Skin.text(ui, r.name, 11, r.senderColor);
            who.setTypeface(Typeface.DEFAULT_BOLD);
            who.setPadding(tw + h, 0, 0, Skin.dp(ui, 1));
            row.addView(who);
        }
        LinearLayout bubble = new LinearLayout(ui);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setBackgroundDrawable(Skin.material ? Skin.shape(ui,
                r.mine ? R.drawable.m3_sent : R.drawable.m3_received,
                r.mine ? Skin.mix(Skin.primary,-1,76) : Skin.mix(Skin.secondary,-1,91)) : new Bubble(ui, r.mine));
        bubble.setPadding(h + (r.mine ? 0 : tw), v, h + (r.mine ? tw : 0), v + 1);
        if (r.quote != null) {
            TextView quote = Skin.text(ui, r.quote, 12, Skin.FADED);
            quote.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
            quote.setSingleLine(true);
            quote.setEllipsize(android.text.TextUtils.TruncateAt.END);
            quote.setMaxWidth(screen * 60 / 100);
            quote.setPadding(Skin.dp(ui, 4), 0, 0, Skin.dp(ui, 3));
            Emoji.set(quote, r.quote);
            bubble.addView(quote);
        }
        if (r.text != null && r.text.length() > 0) {
            TextView text = Skin.text(ui, r.text, 15, Skin.INK);
            text.setMaxWidth(screen * 70 / 100);
            Emoji.set(text, r.text);
            bubble.addView(text);
        }
        if (r.media != null) for (Row part : r.media) renderMedia(bubble,part,screen);
        if (r.reactions != null) {
            TextView reactions = Skin.text(ui, r.reactions, 12, Skin.INK);
            Emoji.set(reactions, r.reactions);
            reactions.setPadding(Skin.dp(ui, 2), Skin.dp(ui, 2), 0, 0);
            bubble.addView(reactions);
        }
        LinearLayout foot = new LinearLayout(ui);
        foot.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        foot.addView(Skin.text(ui, r.time, 10, Skin.FADED));
        if (r.mine && r.ticks > 0) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Skin.dp(ui, 17), Skin.dp(ui, 10));
            tp.leftMargin = Skin.dp(ui, 3);
            foot.addView(new TickView(ui, r.ticks == 2), tp);
        }
        bubble.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = r.mine ? Gravity.RIGHT : Gravity.LEFT;
        row.addView(bubble, lp);
        if (r.animate && ui.foreground) {
            r.animate = false;
            Motion.lift(bubble,ui.motion(),r.mine);
        }
        return row;
    }

    // ---------- автообновление ----------

    private final Runnable tick = new Runnable() {
        public void run() {
            if (!polling) return;
            ticks++;
            if (!ui.foreground) {
                if (ticks % 12 == 0) refreshList();     // в фоне реже: примерно раз в 48 секунд
            } else if (current != null) {
                history(current, true);
                if (ticks % 3 == 0) refreshList();
            } else if (listRows != null && tab < 2 && ticks % 3 == 0) {
                refreshList();
            }
            poll.postDelayed(this, 4000);
        }
    };

    /** События от сервера: «печатает» (129) и новое сообщение (128) в открытом чате. */
    private final MaxPacket.PushListener pushListener = new MaxPacket.PushListener() {
        public void onPush(int opcode, Map<?, ?> payload) {
            if (opcode == 128 && !ui.foreground) {
                // Сетевой поток ещё ждёт ответ. Обновляем список вне обработчика пакета.
                poll.post(new Runnable() {
                    public void run() {
                        if (!polling || !ui.notifyOn()) return;
                        if (listBusy) refreshPending = true;
                        else refreshList();
                    }
                });
                return;
            }
            final Map<?, ?> chat = current;
            if (chat == null) return;
            Object id = payload.get("chatId");
            if (id == null || !String.valueOf(id).equals(String.valueOf(chat.get("id")))) return;
            if (opcode == 129) {
                Object who = payload.get("userId");
                try {
                    if (who != null && num(who) == me) return;
                } catch (Exception ignored) {
                    // чужой формат: считаем, что печатает собеседник
                }
                typingUntil = System.currentTimeMillis() + 6000;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        refreshTitle();
                        poll.postDelayed(new Runnable() {
                            public void run() { refreshTitle(); }
                        }, 6200);
                    }
                });
            } else if (opcode == 128) {
                history(chat, true);
            }
        }
    };

    private void refreshTitle() {
        if (topTitle == null) return;
        topTitle.setText(System.currentTimeMillis() < typingUntil ? "печатает…" : topTitleText);
    }

    void startPolling() {
        MaxPacket.push = pushListener;
        if (polling) return;
        polling = true;
        poll.postDelayed(tick, 4000);
    }

    void stopPolling() {
        MaxPacket.push = null;
        polling = false;
        refreshPending = false;
        poll.removeCallbacks(tick);
    }

    /** Подтягивает свежий список чатов, не сбрасывая поиск и прокрутку. */
    private void refreshList() {
        if (listBusy) return;
        listBusy = true;
        new Thread(new Runnable() {
            public void run() {
                try {
                    Map<?, ?> r = ui.client().request(53,map("marker",System.currentTimeMillis(),"count",50));
                    final List<?> page = (List<?>) r.get("chats");
                    if (page == null || page.isEmpty()) return;
                    Set<Long> ids = new HashSet<>();
                    final Set<Object> received = new HashSet<Object>();
                    for (Object o : page) {
                        received.add(((Map<?,?>)o).get("id"));
                        long other = peer((Map<?, ?>) o);
                        if (other != 0) ids.add(other);
                    }
                    loadNames(ids);
                    ui.runOnUiThread(new Runnable() {
                        public void run() {
                            if (!polling) return;
                              List<Object> fresh = new ArrayList<Object>(page);
                              for (Object o : chats) {
                                  if (fresh.size() >= 100) break;
                                  if (!received.contains(((Map<?,?>)o).get("id"))) fresh.add(o);
                              }
                              announce(chats, fresh);
                            chats = fresh;
                            if (listRows != null && current == null && tab < 2) {
                                fillRows(listRows, listContacts, query);
                                listAdapter.notifyDataSetChanged();
                            }
                        }
                    });
                } catch (Exception e) {
                    // следующая попытка через несколько секунд
                    android.util.Log.d("OldMax", "проверка: " + e);
                } finally {
                    poll.post(new Runnable() {
                        public void run() {
                            listBusy = false;
                            if (polling && refreshPending) {
                                refreshPending = false;
                                refreshList();
                            }
                        }
                    });
                }
            }
        }).start();
    }

    /** Максимальное время прочтения среди остальных участников чата. */
    private long readByOthers(Map<?, ?> chat) {
        Map<?, ?> source = chat;
        for (Object o : chats) {
            Map<?, ?> c = (Map<?, ?>) o;
            if (String.valueOf(c.get("id")).equals(String.valueOf(chat.get("id")))) {
                source = c;
                break;
            }
        }
        Map<?, ?> p = (Map<?, ?>) source.get("participants");
        long best = 0;
        if (p != null) for (Map.Entry<?, ?> e : p.entrySet()) {
            try {
                if (num(e.getKey()) != me) best = Math.max(best, num(e.getValue()));
            } catch (Exception ignored) {
                // чужой формат, пропускаем
            }
        }
        return best;
    }

    /** Показывает плашку, если в другом чате появилось новое входящее сообщение. */
    private void announce(List<?> old, List<?> fresh) {
        long previousTime = newestMessageTime;
        for (Object o : fresh) {
            newestMessageTime = Math.max(newestMessageTime, ChatTools.lastTime((Map<?, ?>) o));
        }
        Map<String, String> before = new HashMap<>();
        for (Object o : old) {
            Map<?, ?> c = (Map<?, ?>) o;
            Map<?, ?> l = (Map<?, ?>) c.get("lastMessage");
            before.put(String.valueOf(c.get("id")), l == null ? "" : String.valueOf(l.get("id")));
        }
        for (Object o : fresh) {
            Map<?, ?> c = (Map<?, ?>) o;
            Map<?, ?> l = (Map<?, ?>) c.get("lastMessage");
            if (l == null || l.get("id") == null) continue;
            String id = String.valueOf(c.get("id")), was = before.get(id);
            if (was == null) {
                // В ограниченное окно чатов могут вернуться и старые переписки.
                if (ChatTools.lastTime(c) <= previousTime) continue;
            } else if (was.equals(String.valueOf(l.get("id")))) continue;
            if (l.get("sender") != null && num(l.get("sender")) == me) continue;
            if (ui.foreground && current != null && String.valueOf(current.get("id")).equals(id)) continue;
            String text = preview(c);
            banner(title(c), text.length() == 0 ? "Новое сообщение" : text);
            return;
        }
    }

    private void banner(String who, String text) {
        if (!ui.foreground) {
            android.util.Log.d("OldMax", "показываю уведомление");
            ui.notifyMessage(who, text);
            return;
        }
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
        Skin.pad(box, 6, 12);
        TextView a = Skin.text(ui, who, 13, 0xffffffff);
        a.setTypeface(Typeface.DEFAULT_BOLD);
        a.setSingleLine(true);
        a.setShadowLayer(1, 0, 1, 0xff2c6a14);
        TextView b = Skin.text(ui, text, 13, 0xff1d3a12);
        b.setSingleLine(true);
        b.setMaxWidth(ui.getResources().getDisplayMetrics().widthPixels * 70 / 100);
        box.addView(a);
        box.addView(b);
        Toast t = new Toast(ui);
        t.setView(box);
        t.setDuration(Toast.LENGTH_LONG);
        t.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, Skin.dp(ui, 40));
        t.show();
    }

    private ListView plainList() {
        ListView list = new ListView(ui);
        list.setDivider(null);
        list.setCacheColorHint(0);
          list.setBackgroundColor(Skin.material ? Skin.BG : 0xffffffff);
        return list;
    }

    private static final String[] TABS = {"Чаты", "Контакты", "Профиль", "Настройки"};

    void showMain(final int tab) {
        boolean returning = current != null;
        int previousTab = this.tab;
        admin = null;
        current = null;
        messages = null;
        loaded = Collections.emptyList();
        older = null;
        this.tab = tab;
        if (tab >= 2) listRows = null;
        LinearLayout root = new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Skin.BG);
        LinearLayout bar = Skin.bar(ui, "OldMax", null, null, tab < 2 ? "+" : null,
                new View.OnClickListener() {
                    public void onClick(View v) { newChatMenu(); }
                });
        listTitle = (TextView) bar.getChildAt(1);
        root.addView(bar);
        LinearLayout tabs = new LinearLayout(ui);
        Skin.pad(tabs, 4, 4);
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            Button b = Skin.button(ui, TABS[i], i == tab ? Skin.GREEN : Skin.GLASS,
                    i == tab ? 0xff3f8a2a : 0xff5b8fc4, 11);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showMain(n); }
            });
            LinearLayout.LayoutParams tabSize = new LinearLayout.LayoutParams(0,-2,1);
            if (Skin.material) {
                b.setPadding(1,0,1,0);
                tabSize.setMargins(1,0,1,0);
            }
            tabs.addView(b,tabSize);
        }
        root.addView(tabs);
        root.addView(tab < 2 ? chatList(tab == 1) : tab == 2 ? profile() : settings(),
                new LinearLayout.LayoutParams(-1, 0, 1));
        ui.setContentView(root);
        if (returning) Motion.screen(root,ui.motion(),-1,true);
        else if (previousTab != tab) {
            Motion.screen(root.getChildAt(2),ui.motion(),tab > previousTab ? 1 : -1,false);
            Motion.tab(tabs.getChildAt(tab),ui.motion());
        }
    }

    private void fillRows(List<Row> rows, boolean contactsOnly, String query) {
        String[] types = {"DIALOG", "CHAT", "CHANNEL"};
        String[] titles = {"Личные", "Группы", "Каналы"};
        String q = query.trim().toLowerCase();
        rows.clear();
        int total = 0;
        for (int t = contactsOnly ? 0 : -1; t < (contactsOnly ? 1 : 3); t++) {
            List<Row> part = new ArrayList<>();
            for (Object o : chats) {
                Map<?, ?> chat = (Map<?, ?>) o;
                String type = String.valueOf(chat.get("type"));
                boolean pinned = !contactsOnly && pins.getBoolean(String.valueOf(chat.get("id")), false);
                boolean match = pinned ? t == -1 : t >= 0 && (type.equals(types[t])
                        || (t == 0 && !type.equals("CHAT") && !type.equals("CHANNEL")));
                if (!match) continue;
                Object n = chat.get("newMessages");
                int unread = n instanceof Number ? ((Number) n).intValue() : ChatTools.unread(chat);
                total += Math.max(0, unread);
                if (!contactsOnly && unreadOnly && unread <= 0) continue;
                String name = title(chat);
                if (q.length() > 0 && !name.toLowerCase().contains(q)) continue;
                Row r = new Row();
                r.kind = 1;
                r.chat = chat;
                r.name = name;
                r.avatar = avatarOf(chat);
                r.text = contactsOnly ? "" : preview(chat);
                if (!contactsOnly) {
                    r.time = listTime(chat);
                    r.unread = unread;
                }
                part.add(r);
            }
            if (contactsOnly) Collections.sort(part, new Comparator<Row>() {
                public int compare(Row a, Row b) { return a.name.compareToIgnoreCase(b.name); }
            });
            else Collections.sort(part, new Comparator<Row>() {
                public int compare(Row a, Row b) {
                    long x = ChatTools.lastTime(a.chat), y = ChatTools.lastTime(b.chat);
                    return x == y ? 0 : x > y ? -1 : 1;
                }
            });
            if (part.isEmpty()) continue;
            Row head = new Row();
            head.name = (t < 0 ? "Закреплённые" : titles[t]) + " " + part.size();
            rows.add(head);
            rows.addAll(part);
        }
        if (!contactsOnly) listTitle.setText(total > 0 ? "OldMax (" + total + ")" : "OldMax");
        if (rows.isEmpty()) {
            Row empty = new Row();
            empty.kind = 3;
            empty.name = !q.isEmpty() ? "Ничего не найдено" :
                    !contactsOnly && unreadOnly ? "Всё прочитано" : "Список пуст";
            rows.add(empty);
        }
    }

    private View chatList(final boolean contactsOnly) {
        final List<Row> rows = new ArrayList<>();
        fillRows(rows, contactsOnly, "");
        final BaseAdapter adapter = adapter(rows);
        listRows = rows;
        listAdapter = adapter;
        listContacts = contactsOnly;
        query = "";
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText search = new EditText(ui);
        search.setSingleLine(true);
        search.setHint("Имя или номер");
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        final Button global = Skin.button(ui, "Искать в MAX", Skin.GLASS, 0xff5b8fc4, 11);
        global.setVisibility(View.GONE);
        final Button filter = Skin.button(ui, unreadOnly ? "Все" : "Непрочитанные",
                Skin.GLASS, 0xff5b8fc4, 11);
        global.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { searchPublic(search.getText().toString()); }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent event) {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
                global.performClick();
                return true;
            }
        });
        search.setTextColor(Skin.INK);
        search.setBackgroundDrawable(Skin.field(ui));
        Skin.pad(search, 6, 10);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                query = s.toString();
                boolean typed = query.trim().length() > 0;
                global.setVisibility(typed ? View.VISIBLE : View.GONE);
                filter.setVisibility(typed ? View.GONE : View.VISIBLE);
                fillRows(rows, contactsOnly, query);
                adapter.notifyDataSetChanged();
            }
        });
        ListView list = plainList();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                if (rows.get(i).chat != null) showChat(rows.get(i).chat);
            }
        });
        LinearLayout tools = new LinearLayout(ui);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(global);
        if (!contactsOnly) {
            filter.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    unreadOnly = !unreadOnly;
                    filter.setText(unreadOnly ? "Все" : "Непрочитанные");
                    fillRows(rows, false, query);
                    adapter.notifyDataSetChanged();
                    list.setSelection(0);
                }
            });
            tools.addView(filter);
            list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
                public boolean onItemLongClick(AdapterView<?> a, View v, int i, long id) {
                    final Row row = rows.get(i);
                    if (row.chat == null) return false;
                    final String key = String.valueOf(row.chat.get("id"));
                    final boolean pinned = pins.getBoolean(key, false);
                    new android.app.AlertDialog.Builder(ui).setTitle(row.name)
                        .setItems(new String[]{pinned ? "Открепить" : "Закрепить"},
                            new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d, int index) {
                                    pins.edit().putBoolean(key, !pinned).apply();
                                    fillRows(rows, false, query);
                                    adapter.notifyDataSetChanged();
                                    if (!pinned) list.setSelection(0);
                                }
                            }).show();
                    return true;
                }
            });
        }
        box.addView(tools);
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        return box;
    }

    private void newChatMenu() {
        new android.app.AlertDialog.Builder(ui).setTitle("Новый чат")
            .setItems(new String[]{"Найти по номеру", "Создать группу", "Создать канал", "Открыть приглашение"},
            new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d,int index) { newChatDialog(index); }
            }).show();
    }

    private void newChatDialog(final int action) {
        final boolean phone = action == 0;
        final boolean invite = action == 3;
        LinearLayout form = new LinearLayout(ui);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setBackgroundColor(Skin.BG);
        Skin.pad(form,8,10);
        final EditText field = new EditText(ui);
        field.setSingleLine(true);
        field.setHint(phone ? "+7 900 000 00 00" : invite ? "https://max.ru/join/…" : "Название");
        if (phone) field.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        form.addView(field);
        form.addView(Skin.text(ui,invite ? "Вставьте ссылку. Перед вступлением появится подтверждение."
                : phone ? "Введите номер с кодом страны. Контакт не будет добавлен."
                : "Сначала только вы. Других участников можно пригласить по ссылке.",12,Skin.INK));
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(ui)
                .setTitle(invite ? "Приглашение" : phone ? "Поиск по номеру" : action == 1 ? "Новая группа" : "Новый канал")
                .setView(form).setPositiveButton(invite ? "Открыть" : phone ? "Найти" : "Создать",null)
                .setNegativeButton("Отмена",null).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final String value = field.getText().toString().trim();
                if (invite) {
                    if (!value.matches("(?:https://)?max\\.ru/join/[A-Za-z0-9_-]+")) {
                        field.setError("Нужна ссылка max.ru/join/…");
                        return;
                    }
                    dialog.dismiss();
                    openInvite(value.startsWith("https://") ? value : "https://" + value, false, null);
                    return;
                }
                if (phone && PublicSearch.phone(value) == null) {
                    field.setError("Проверьте номер и код страны");
                    return;
                }
                if (value.length() == 0) { field.setError("Введите название"); return; }
                dialog.dismiss();
                if (phone) searchPublic(value);
                else createChat(value,action == 2);
            }
        });
    }

    private void createChat(final String title, final boolean channel) {
        final android.app.ProgressDialog progress = android.app.ProgressDialog.show(ui,
                title,channel ? "Создаю канал…" : "Создаю группу…",true,false);
        new Thread(new Runnable() {
            public void run() {
                Map<?,?> created = null;
                String problem = "Нет подтверждения от MAX. Проверьте список чатов перед повтором.";
                try {
                    Map<String,Object> control = map("_type","CONTROL","event","new",
                            "chatType",channel ? "CHANNEL" : "CHAT","title",title,
                            "userIds",new ArrayList<Long>());
                    Map<?,?> result = ui.client().request(64,map("message",map("cid",System.currentTimeMillis(),
                            "attaches",Collections.singletonList(control)),"notify",false));
                    if (result.get("chat") instanceof Map) created = (Map<?,?>)result.get("chat");
                } catch (MaxPacket.MaxError e) {
                    problem = "MAX отклонил создание (" + e.code + ").";
                } catch (Exception ignored) { }
                final Map<?,?> chat = created;
                final String error = problem;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        if (ui.isFinishing()) return;
                        progress.dismiss();
                        if (chat == null || chat.get("id") == null) {
                            new android.app.AlertDialog.Builder(ui).setMessage(error).setPositiveButton("ОК",null).show();
                            refreshList();
                            return;
                        }
                        openMemberChat(chat);
                        showInvite(chat);
                    }
                });
            }
        }).start();
    }

    private static final String COMMUNITY = "https://max.ru/join/_Wuuo1fBsAoG3ZgVUe2L7U4HEzdiXeXRcdSEX5aZCz8";

    private void openMemberChat(Map<?,?> chat) {
        List<Object> updated = new ArrayList<Object>();
        updated.add(chat);
        for (Object o : chats) if (!chat.get("id").equals(((Map<?,?>)o).get("id"))) updated.add(o);
        chats = updated;
        unreadOnly = false;
        showChat(chat);
    }

    private void openInvite(final String url, final boolean join, final Map<?,?> preview) {
        if (!join) for (Object o : chats) {
            Map<?,?> local = (Map<?,?>)o;
            if (url.equals(local.get("link"))) { showChat(local); return; }
        }
        final android.app.ProgressDialog progress = android.app.ProgressDialog.show(ui, "MAX",
                join ? "Вступаю в чат…" : "Проверяю приглашение…",true,!join);
        new Thread(new Runnable() {
            public void run() {
                Map<?,?> found = null;
                try {
                    Map<?,?> response = ui.client().request(join ? 57 : 89,map("link",url));
                    if (response.get("chat") instanceof Map) found = (Map<?,?>)response.get("chat");
                    else if (join) found = preview;
                } catch (Exception ignored) { }
                final Map<?,?> chat = found;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        if (!progress.isShowing() || ui.isFinishing()) return;
                        progress.dismiss();
                        if (chat == null || chat.get("id") == null) {
                            new android.app.AlertDialog.Builder(ui).setTitle("Приглашение")
                                .setMessage(join ? "MAX не подтвердил вступление. Проверьте список чатов."
                                        : "Не удалось открыть приглашение. Проверьте ссылку и подключение.")
                                .setPositiveButton("Копировать",new android.content.DialogInterface.OnClickListener() {
                                    public void onClick(android.content.DialogInterface d,int which) { copyInvite(url); }
                                }).setNegativeButton("Закрыть",null).show();
                            return;
                        }
                        if (join) { openMemberChat(chat); return; }
                        for (Object o : chats) {
                            Map<?,?> local = (Map<?,?>)o;
                            if (chat.get("id").equals(local.get("id"))) { showChat(local); return; }
                        }
                        new android.app.AlertDialog.Builder(ui).setTitle(title(chat))
                            .setMessage("Вступить в этот чат?")
                            .setPositiveButton("Вступить",new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d,int which) {
                                    openInvite(url,true,chat);
                                }
                            }).setNegativeButton("Отмена",null).show();
                    }
                });
            }
        }).start();
    }

    private void copyInvite(String link) {
        ((android.text.ClipboardManager)ui.getSystemService(android.content.Context.CLIPBOARD_SERVICE))
                .setText(link);
        toast("Ссылка скопирована");
    }

    private void showInvite(final Map<?,?> chat) {
        final Object id = chat.get("id");
        new Thread(new Runnable() {
            public void run() {
                String raw = Attachments.first(chat,"link","inviteLink");
                try {
                    Map<?,?> result = ui.client().request(48,map("chatIds",Collections.singletonList(id)));
                    Object list = result.get("chats");
                    if (list instanceof List) for (Object item : (List<?>)list) {
                        Map<?,?> info = (Map<?,?>)item;
                        if (!id.equals(info.get("id"))) continue;
                        String fresh = Attachments.first(info,"link","inviteLink");
                        if (fresh != null) raw = fresh;
                    }
                } catch (Exception ignored) { }
                final String link = raw == null ? null : raw.startsWith("https://") ? raw :
                        "https://max.ru/" + raw.replaceFirst("^(?:max\\.ru/|@|/)","");
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        if (current != chat || ui.isFinishing()) return;
                        android.app.AlertDialog.Builder popup = new android.app.AlertDialog.Builder(ui)
                                .setTitle(title(chat)).setNegativeButton("Закрыть",null);
                        if (link == null) popup.setMessage("Ссылка пока недоступна. Попробуйте позже через меню чата.");
                        else popup.setMessage(link).setPositiveButton("Копировать",new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d,int which) {
                                copyInvite(link);
                            }
                        });
                        popup.show();
                    }
                });
            }
        }).start();
    }

    private void searchPublic(final String input) {
        if (input.trim().matches("(?:https://)?max\\.ru/join/[A-Za-z0-9_-]+")) {
            String url = input.trim();
            openInvite(url.startsWith("https://") ? url : "https://" + url,false,null);
            return;
        }
        if (PublicSearch.term(input).length() == 0) { toast("Введите название или @имя"); return; }
        final boolean byPhone = PublicSearch.phone(input) != null;
        if (!byPhone && input.trim().startsWith("+")) { toast("Проверьте номер и код страны"); return; }
        final android.app.ProgressDialog wait = android.app.ProgressDialog.show(ui, byPhone ? "Поиск по номеру" : "Каналы и боты",
                "Поиск в MAX…", true, true);
        new Thread(new Runnable() {
            public void run() {
                final List<Row> rows = new ArrayList<Row>();
                boolean failed = false;
                try {
                    for (PublicSearch.Hit hit : PublicSearch.find(ui, me, input)) {
                        Row row = new Row();
                        row.kind = 1;
                        row.chat = hit.chat;
                        row.name = hit.chat.get("title") == null ? hit.label : String.valueOf(hit.chat.get("title"));
                        row.avatar = (String) hit.chat.get("baseIconUrl");
                        row.text = hit.label;
                        rows.add(row);
                    }
                } catch (Exception e) {
                    android.util.Log.w("OldMax", "Поиск: " + (e instanceof MaxPacket.MaxError ?
                            ((MaxPacket.MaxError)e).code : e.getClass().getSimpleName()));
                    failed = true;
                }
                final boolean error = failed;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        if (!wait.isShowing() || ui.isFinishing()) return;
                        wait.dismiss();
                        android.app.AlertDialog.Builder result = new android.app.AlertDialog.Builder(ui)
                                .setTitle("Поиск в MAX").setNegativeButton("Закрыть", null);
                        if (rows.isEmpty()) {
                            result.setMessage(error ? "Не удалось выполнить поиск. Попробуйте позже."
                                    : byPhone ? "Профиль не найден или пользователь запретил поиск по номеру."
                                    : "Ничего не найдено. Для бота попробуйте точное @имя или ссылку max.ru.");
                        } else result.setAdapter(adapter(rows), new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int index) {
                                showChat(rows.get(index).chat);
                            }
                        });
                        result.show();
                    }
                });
            }
        }).start();
    }

    private View profile() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        Skin.pad(box, 20, 16);
        TextView avatar = Skin.text(ui, myName.substring(0, 1).toUpperCase(), 40, 0xffffffff);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
        FrameLayout frame = new FrameLayout(ui);
        frame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
        if (myAvatar != null) {
            ImageView av = new ImageView(ui);
            av.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(av, new FrameLayout.LayoutParams(-1, -1));
            Photos.avatar(ui, myAvatar, av);
        }
        box.addView(frame, new LinearLayout.LayoutParams(Skin.dp(ui, 90), Skin.dp(ui, 90)));
        TextView name = Skin.text(ui, myName, 20, Skin.INK);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        box.addView(name);
        box.addView(Skin.text(ui, myPhone + "\nID " + me, 14, Skin.FADED));
        return box;
    }

    private boolean manualPictures() {
        return ui.getSharedPreferences("appearance",0).getBoolean("manualPictures",false);
    }

    private View settings() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(box, 12, 12);
        final Button anim = Skin.button(ui, "Анимации: " + Motion.LABELS[ui.motion()],
                Skin.GLASS, 0xff5b8fc4, 14);
        anim.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(ui).setTitle("Анимации")
                    .setSingleChoiceItems(new String[]{"Выключены","Лёгкие · слабый телефон","Плавные · обычный телефон"},
                        ui.motion(),new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d,int index) {
                                ui.setMotion(index);
                                anim.setText("Анимации: " + Motion.LABELS[index]);
                                d.dismiss();
                                Motion.lift(anim,index,false);
                            }
                        }).show();
            }
        });
        Button cache = Skin.button(ui, "Очистить кэш картинок", Skin.GLASS, 0xff5b8fc4, 14);
        cache.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Photos.clear();
                toast("Кэш очищен");
            }
        });
        Button out = Skin.button(ui, "Выйти из аккаунта", Skin.WHITE, 0xff999999, 14);
        out.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { ui.logout(); }
        });
        Button colors = Skin.button(ui, "Цвета оформления", Skin.GLASS, 0xff5b8fc4, 14);
        colors.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new ThemeEditor(ui).show(new Runnable() {
                    public void run() { showMain(3); }
                });
            }
        });
        final android.content.SharedPreferences appearance = ui.getSharedPreferences("appearance",0);
        Button style = Skin.button(ui, Skin.material ? "Стиль: M3 Expressive" : "Стиль: Aero",
                Skin.GREEN,0xff3f8a2a,14);
        style.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(ui).setTitle("Оформление")
                    .setSingleChoiceItems(new String[]{"Aero","Material 3 Expressive"},Skin.material ? 1 : 0,
                        new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int index) {
                                appearance.edit().putBoolean("material",index == 1).apply();
                                Skin.load(ui);
                                d.dismiss();
                                showMain(3);
                            }
                        }).show();
            }
        });
        box.addView(style);
        box.addView(colors);
        final Button manual = Skin.button(ui,manualPictures() ? "Фото: по нажатию" : "Фото: автоматически",
                Skin.GLASS,0xff5b8fc4,14);
        manual.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                appearance.edit().putBoolean("manualPictures",!manualPictures()).apply();
                manual.setText(manualPictures() ? "Фото: по нажатию" : "Фото: автоматически");
            }
        });
        box.addView(manual);
        box.addView(anim);
        final Button notes = Skin.button(ui, "Уведомления: " + (ui.notifyOn() ? "вкл" : "выкл"),
                Skin.GLASS, 0xff5b8fc4, 14);
        notes.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ui.setNotify(!ui.notifyOn());
                notes.setText("Уведомления: " + (ui.notifyOn() ? "вкл" : "выкл"));
            }
        });
        box.addView(notes);
        box.addView(Skin.text(ui, "В фоне приложение проверяет сообщения примерно раз в минуту. "
                + "Это расходует заряд, поэтому по умолчанию выключено.", 11, Skin.FADED));
        box.addView(cache);
        box.addView(out);
        if (Skin.material) for (int i = 0; i < box.getChildCount(); i++) {
            View child = box.getChildAt(i);
            if (child instanceof Button) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
                p.bottomMargin = Skin.dp(ui,5);
                child.setLayoutParams(p);
            }
        }

        TextView thanks = Skin.text(ui, "Благодарности", 16, Skin.INK);
        thanks.setTypeface(Typeface.DEFAULT_BOLD);
        Skin.pad(thanks, 14, 0);
        box.addView(thanks);
        TextView credits = Skin.text(ui,
                "Computershik73 \u2014 автор Lovit, неофициального клиента MAX для iOS 6. "
                + "Именно он вдохновил OldMax:\n"
                + "https://github.com/Computershik73/Lovit-iOS\n\n"
                + "Команда Komet \u2014 открытый клиент MAX, по которому разобран протокол:\n"
                + "https://github.com/KometTeam/Komet\n\n"
                + "Claude (Anthropic) \u2014 ИИ, который писал этот код вместе с вами ;)\n\n"
                + "ChatGPT / Codex (OpenAI) — помощь в разработке OldMax, настройке интерфейса и тестировании на старых Android.",
                13, Skin.INK);
        credits.setLinkTextColor(Skin.BLUE);
        android.text.util.Linkify.addLinks(credits, android.text.util.Linkify.WEB_URLS);
        box.addView(credits);

        // плашка с каналом автора
        LinearLayout author = new LinearLayout(ui);
        author.setOrientation(LinearLayout.VERTICAL);
        author.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
        Skin.pad(author, 8, 12);
        TextView authorTitle = Skin.text(ui, "Автор проекта", 12, 0xffffffff);
        authorTitle.setShadowLayer(1, 0, 1, 0xff2c6a14);
        TextView authorLink = Skin.text(ui, "Telegram-канал: vibecoderzhirniy", 15, 0xffffffff);
        authorLink.setTypeface(Typeface.DEFAULT_BOLD);
        authorLink.setShadowLayer(1, 0, 1, 0xff2c6a14);
        author.addView(authorTitle);
        author.addView(authorLink);
        author.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    ui.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/vibecoderzhirniy")));
                } catch (Exception e) {
                    toast("Не удалось открыть ссылку: https://t.me/vibecoderzhirniy");
                }
            }
        });
        LinearLayout.LayoutParams authorParams = new LinearLayout.LayoutParams(-1, -2);
        authorParams.topMargin = Skin.dp(ui, 12);
        box.addView(author, authorParams);
        Button community = Skin.button(ui,"Чат OldMax в MAX",Skin.GLASS,0xff5b8fc4,15);
        community.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openInvite(COMMUNITY,false,null); }
        });
        community.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { copyInvite(COMMUNITY); return true; }
        });
        LinearLayout.LayoutParams communityParams = new LinearLayout.LayoutParams(-1,-2);
        communityParams.topMargin = Skin.dp(ui,6);
        box.addView(community,communityParams);
        box.addView(Skin.text(ui, "\nOldMax 0.1 для Android 2.3+\nНеофициальный клиент MAX", 12, Skin.FADED));
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        return scroll;
    }

    private void showChat(final Map<?, ?> chat) {
        current = chat;
        lastVisibleMessage = null;
        admin = ("CHAT".equals(chat.get("type")) || "CHANNEL".equals(chat.get("type")))
                ? new ChatAdmin(ui,this,chat,me) : null;
        replyLink = null;
        long unread = ChatTools.number(chat.get("newMessages"));
        if (unread <= 0) unread = ChatTools.unread(chat);
        openingUnread = unread;
        firstUnread = null;
        atStart = false;
        loaded = Collections.emptyList();
        sig = "";
        shown = 0;
        final Object chatId = chat.get("id");
        LinearLayout root = new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Skin.BG);
        LinearLayout topBar = Skin.bar(ui, title(chat), "\u2039", new View.OnClickListener() {
            public void onClick(View v) { showMain(0); }
        }, "•••", new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(ui).setItems(
                    admin == null ?
                    new String[]{"Поиск в переписке", "К последнему сообщению", "Обновить"} :
                    new String[]{"Поиск в переписке", "К последнему сообщению", "Обновить", "Ссылка на чат", "Управление и участники"},
                    new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface dialog, int which) {
                            if (which == 0) searchMessages();
                            else if (which == 1) messages.setSelection(Math.max(0, messages.getCount() - 1));
                            else if (which == 3) showInvite(chat);
                            else if (which == 4 && admin != null) admin.open();
                            else history(chat);
                        }
                    }).show();
            }
        });
        topTitle = (TextView) topBar.getChildAt(1);
        if (admin != null) topTitle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (admin != null) admin.open(); }
        });
        topTitleText = title(chat);
        typingUntil = 0;
        root.addView(topBar);
        messages = plainList();
        if (Skin.material) messages.setBackgroundColor(Skin.BG);
        else messages.setBackgroundDrawable(Bubble.stripes());
        messages.setStackFromBottom(true);
        messages.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> a, View v, int i, long id) {
                Object o = a.getItemAtPosition(i);
                if (!(o instanceof Row) || ((Row) o).kind != 2) return false;
                showActions((Row) o);
                return true;
            }
        });
        messages.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                Object o = a.getItemAtPosition(i);
                if (o instanceof Row && ((Row) o).kind == 2) showActions((Row) o);
            }
        });
        FrameLayout thread = new FrameLayout(ui);
        thread.addView(messages, new FrameLayout.LayoutParams(-1, -1));
        final Button down = Skin.button(ui, "Вниз ↓", Skin.GLASS, 0xff5b8fc4, 12);
        down.setVisibility(View.GONE);
        down.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { messages.setSelection(messages.getCount() - 1); }
        });
        thread.addView(down, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT));
        older = Skin.button(ui, "Раньше", Skin.GLASS, 0xff5b8fc4, 12);
        older.setVisibility(View.GONE);
        older.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { history(chat, false, true); }
        });
        thread.addView(older, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT));
        messages.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int state) { }
            public void onScroll(AbsListView v, int first, int count, int total) {
                if (v != messages || older == null) return;
                down.setVisibility(first + count < total ? View.VISIBLE : View.GONE);
                older.setVisibility(first == 0 && total > 0 && !atStart ? View.VISIBLE : View.GONE);
            }
        });
        root.addView(thread, new LinearLayout.LayoutParams(-1, 0, 1));
        final EditText input = new EditText(ui);
        input.setHint("Сообщение");
        input.setTextColor(Skin.INK);
        input.setBackgroundDrawable(Skin.field(ui));
        Skin.pad(input, 6, 8);
        Button attach = Skin.button(ui, "+", Skin.GLASS, 0xff5b8fc4, 16);
        final Button send = Skin.button(ui, "Отпр.", Skin.GREEN, 0xff3f8a2a, 13);
        LinearLayout panel = new LinearLayout(ui);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackgroundDrawable(Skin.glossy(ui, Skin.GLASS, 0, 0xffa9c9e8));
        Skin.pad(panel, 4, 4);
        panel.addView(attach);
        panel.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(send);

final Button voice = Skin.button(ui, "Mic", Skin.GLASS, 0xff5b8fc4, 16);
final VoiceRecorder recorder = new VoiceRecorder();
voice.setOnTouchListener(new View.OnTouchListener() {
    private boolean active;
    private float startX;
    private long started;
    private final Runnable timer = new Runnable() {
        public void run() {
            if (!active) return;
            long seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000;
            topTitle.setText(String.format(Locale.US, "%d:%02d  ← отмена", seconds / 60, seconds % 60));
            poll.postDelayed(this, 1000);
        }
    };
    public boolean onTouch(View v, android.view.MotionEvent e) {
        if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
            try {
                recorder.start();
                active = true;
                started = android.os.SystemClock.elapsedRealtime();
                startX = e.getRawX();
                timer.run();
            } catch (Throwable ex) {
                toast("Ошибка записи: " + ex.getMessage());
                ex.printStackTrace();
            }
        } else if (active && (e.getAction() == android.view.MotionEvent.ACTION_UP
                || e.getAction() == android.view.MotionEvent.ACTION_CANCEL
                || startX - e.getRawX() >= Skin.dp(ui, 55))) {
            active = false;
            poll.removeCallbacks(timer);
            refreshTitle();
            boolean discard = e.getAction() != android.view.MotionEvent.ACTION_UP
                    || startX - e.getRawX() >= Skin.dp(ui, 55) || current != chat || !ui.foreground;
            try {
                byte[] ogg = recorder.stop(discard);
                if (discard) toast("Запись отменена");
                if (ogg != null && ogg.length > 0)
                    uploadVoice(chatId, ogg, recorder.getDurationMs(), recorder.getWave());
            } catch (Throwable ex) {
                toast("Ошибка: " + ex.getMessage());
                ex.printStackTrace();
            }
        }
        return true;
    }
});
panel.addView(voice);
        replyLabel = Skin.text(ui, "", 12, Skin.INK);
        replyLabel.setBackgroundDrawable(Skin.glossy(ui, Skin.GLASS, 0, 0xffa9c9e8));
        replyLabel.setSingleLine(true);
        replyLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Skin.pad(replyLabel, 4, 8);
        replyLabel.setVisibility(View.GONE);
        replyLabel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { clearReply(); }
        });
        root.addView(replyLabel);
        final android.content.SharedPreferences drafts = ui.getSharedPreferences("drafts", 0);
        final String draftKey = String.valueOf(chatId);
        String draft = drafts.getString(draftKey, "");
        input.setText(Emoji.apply(ui, draft, (int) (input.getTextSize() * 1.2f)));
        input.setSelection(input.length());
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                long now = System.currentTimeMillis();
                if (s.length() == 0 || now - lastTyping < 4000) return;
                lastTyping = now;
                new Thread(new Runnable() {
                    public void run() {
                        try { ui.client().request(65, map("chatId", chatId, "type", "TEXT")); }
                        catch (Exception ignored) { }
                    }
                }).start();
            }
            public void afterTextChanged(android.text.Editable s) {
                if (s.length() == 0) drafts.edit().remove(draftKey).commit();
                else drafts.edit().putString(draftKey, s.toString()).commit();
            }
        });
        root.addView(panel);
        emojiBox = EmojiPanel.build(ui, input, me);
        emojiBox.setVisibility(View.GONE);
        root.addView(emojiBox);
        input.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { emojiBox.setVisibility(View.GONE); }
        });
        ui.setContentView(root);

        attach.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chooseAttachment();
            }
        });
        attach.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { toggleEmoji(); return true; }
        });
        send.setOnClickListener(new View.OnClickListener() {
            long cid;
            String pending;
            Map<String,Object> pendingLink;
            public void onClick(View v) {
                final String text = input.getText().toString().trim();
                if (text.length() == 0) return;
                final Map<String,Object> link = replyLink;
                if (!text.equals(pending) || pendingLink != link) cid = System.currentTimeMillis();
                pending = text;
                pendingLink = link;
                final Map<String,Object> message = map("text",text,"cid",cid,
                        "elements",new ArrayList<>(),"attaches",new ArrayList<>());
                if (link != null) message.put("link",link);
                send.setEnabled(false);
                send.setText("…");
                new Thread(new Runnable() {
                    public void run() {
                        boolean ok = false;
                        try {
                            ui.client().request(64,map("chatId",chatId,"notify",true,"message",message));
                            ok = true;
                        } catch (Exception ignored) { }
                        final boolean sent = ok;
                        ui.runOnUiThread(new Runnable() {
                            public void run() {
                                send.setEnabled(true);
                                if (!sent) {
                                    send.setText("Ещё раз");
                                    toast("Отправка не подтверждена. Проверьте чат перед повтором.");
                                    return;
                                }
                                pending = null;
                                send.setText("Отпр.");
                                if (current == chat && input.getWindowToken() != null) {
                                    if (text.equals(input.getText().toString().trim())) input.setText("");
                                    if (replyLink == link) clearReply();
                                    history(chat);
                                } else if (text.equals(drafts.getString(draftKey,"").trim())) {
                                    drafts.edit().remove(draftKey).apply();
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        Motion.screen(root,ui.motion(),1,true);
        history(chat);
    }

    private void toggleEmoji() {
        if (emojiBox == null) return;
        if (emojiBox.getVisibility() == View.VISIBLE) {
            emojiBox.setVisibility(View.GONE);
            return;
        }
        android.view.inputmethod.InputMethodManager keyboard = (android.view.inputmethod.InputMethodManager)
                ui.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        keyboard.hideSoftInputFromWindow(emojiBox.getWindowToken(), 0);
        emojiBox.setVisibility(View.VISIBLE);
        Motion.lift(emojiBox,ui.motion(),false);
    }

    private void searchMessages() {
        final ListView target = messages;
        final EditText field = new EditText(ui);
        field.setSingleLine(true);
        field.setHint("Текст сообщения");
        new android.app.AlertDialog.Builder(ui).setTitle("Поиск по загруженным сообщениям")
            .setView(field).setNegativeButton("Отмена", null)
            .setPositiveButton("Найти", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int which) {
                    if (target != messages) return;
                    String q = field.getText().toString().trim().toLowerCase();
                    if (q.length() == 0) return;
                    final List<Object> ids = new ArrayList<Object>();
                    List<String> hits = new ArrayList<String>();
                    for (int i = target.getCount() - 1; i >= 0; i--) {
                        Row row = (Row) target.getItemAtPosition(i);
                        if (row.msgId == null || row.text == null) continue;
                        int at = row.text.toLowerCase().indexOf(q);
                        if (at < 0) continue;
                        ids.add(row.msgId);
                        int start = Math.min(row.text.length(), Math.max(0, at - 24));
                        hits.add(row.name + " · " + row.time + "\n" + row.text.substring(start,
                                Math.min(row.text.length(), start + 96)).replace('\n', ' '));
                    }
                    if (ids.isEmpty()) { toast("Ничего не найдено"); return; }
                    new android.app.AlertDialog.Builder(ui).setTitle("Найдено: " + ids.size())
                        .setItems(hits.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int index) {
                                if (target != messages) return;
                                for (int i = 0; i < target.getCount(); i++) {
                                    Row row = (Row) target.getItemAtPosition(i);
                                    if (ids.get(index).equals(row.msgId)) {
                                        target.setSelectionFromTop(i, target.getHeight() / 4);
                                        return;
                                    }
                                }
                                toast("Сообщение больше не доступно");
                            }
                        }).show();
                }
            }).show();
    }

    private void post(final Object chatId, final String text, final String photoToken,
                      final String audioToken) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    List<Object> attaches = new ArrayList<>();
                    if (photoToken != null) attaches.add(map("_type", "PHOTO", "photoToken", photoToken));
                    if (audioToken != null) attaches.add(map("_type", "AUDIO", "token", audioToken));
                    Map<String, Object> message = map("text", text, "cid", System.currentTimeMillis(),
                            "elements", new ArrayList<>(), "attaches", attaches);
                    Map<String, Object> link = replyLink;
                    if (link != null) {
                        message.put("link", link);
                        replyLink = null;
                    }
                    ui.client().request(64, map("chatId", chatId, "notify", true, "message", message));
                    if (link != null) ui.runOnUiThread(new Runnable() {
                        public void run() { clearReply(); }
                    });
                    if (current != null) history(current);
                } catch (Exception e) {
                    toast(String.valueOf(e.getMessage()));
                }
            }
        }).start();
    }

        /** Загружает OGG голосовое через multipart и отправляет AUDIO по audioId. */
        /** Загружает OGG сырыми байтами и отправляет AUDIO с audioId и token. */
    private void uploadVoice(final Object chatId, final byte[] ogg,
                             final int durationMs, final byte[] wave) {
        new Thread(new Runnable() {
            public void run() {
                String step = "проверка файла";
                try {
                    if (ogg == null || ogg.length < 64 || ogg[0] != 'O' || ogg[1] != 'g'
                            || ogg[2] != 'g' || ogg[3] != 'S') {
                        throw new IOException("Некорректный OGG-файл");
                    }
                    if (durationMs <= 0) throw new IOException("Не определена длительность записи");
                    if (wave == null || wave.length != 80)
                        throw new IOException("Waveform должен содержать 80 байт");

                    step = "запрос 82 (слот загрузки)";
                    Map<?, ?> slot = null;
                    Object[][] variants = {
                            {"count", (short) 1, "type", (short) 2, "uploaderType", (short) 1},
                            {"count", 1, "type", (short) 2, "uploaderType", (short) 1},
                            {"count", 1, "type", (short) 2},
                            {"count", 1}};
                    for (int i = 0; i < variants.length && slot == null; i++) {
                        try {
                            slot = ui.client().request(82, map(variants[i]));
                        } catch (MaxPacket.MaxError e) {
                            if (i == variants.length - 1) throw e;
                        }
                    }
                    Object urlValue = findField(slot, "url");
                    String url = urlValue == null ? "" : String.valueOf(urlValue);
                    if (url.length() == 0 || "null".equals(url)) {
                        throw new IOException("MAX не вернул URL загрузки аудио: " + slot);
                    }
                    Object idValue = findField(slot, "videoId");
                    if (idValue == null) idValue = findField(slot, "audioId");
                    Object tokenValue = findField(slot, "token");

                    step = "загрузка файла";
                    byte[] answer = Raw.post(ui, url, "application/octet-stream",
                            "Content-Disposition: attachment; filename=voice.ogg\r\n"
                                    + "Content-Range: bytes 0-" + (ogg.length - 1) + "/" + ogg.length + "\r\n",
                            ogg);
                    String responseText = new String(answer, "UTF-8").trim();
                    if (responseText.startsWith("{")) {
                        JSONObject response = new JSONObject(responseText);
                        if (idValue == null) idValue = findJsonField(response, "audioId");
                        if (idValue == null) idValue = findJsonField(response, "videoId");
                        if (tokenValue == null) tokenValue = findJsonField(response, "token");
                    }
                    if (idValue == null) {
                        throw new IOException("Не найден audioId/videoId. Ответ загрузки: "
                                + responseText + "; слот: " + slot);
                    }
                    long audioId = idValue instanceof Number
                            ? ((Number) idValue).longValue() : Long.parseLong(String.valueOf(idValue));

                    step = "сообщение 64";
                    Map<String, Object> attach = map("_type", "AUDIO", "audioId", audioId);
                    if (tokenValue != null) attach.put("token", String.valueOf(tokenValue));
                    attach.put("duration", durationMs);
                    attach.put("wave", wave);
                    List<Object> attaches = new ArrayList<Object>();
                    attaches.add(attach);
                    Map<String, Object> message = map("text", "", "cid", System.currentTimeMillis(),
                            "elements", new ArrayList<Object>(), "attaches", attaches);
                    for (int attempt = 0; ; attempt++) {
                        try {
                            ui.client().request(64, map("chatId", chatId, "notify", true,
                                    "message", message));
                            break;
                        } catch (MaxPacket.MaxError e) {
                            String text = String.valueOf(e.getMessage());
                            boolean notReady = text.contains("not.ready")
                                    || text.contains("not.processed") || text.contains("not.found");
                            if (!notReady || attempt >= 8) throw e;
                            step = "сообщение 64, ждём обработку (" + (attempt + 1) + ")";
                            Thread.sleep(2000);
                        }
                    }
                    if (current != null) history(current);
                    toast("Голосовое отправлено");
                } catch (Exception e) {
                    toast("Голосовое [" + step + "]: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }).start();
    }
    // ---------- действия с сообщениями ----------

    private static String sizeText(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1048576) return (b / 1024) + " КБ";
        return (b / 104858) / 10.0 + " МБ";
    }

    private void showActions(final Row row) {
        if (current == null || row.msgId == null) return;
        final boolean plain = row.text != null && row.text.length() > 0 && !row.text.startsWith("[");
        final android.app.Dialog dialog = new android.app.Dialog(ui);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Skin.BG);
        Skin.pad(box, 8, 8);

        // быстрые реакции
        final Object chatId = current.get("id");
        LinearLayout quick = new LinearLayout(ui);
        for (final String code : new String[] {"\uD83D\uDC4D", "\u2764", "\uD83D\uDE02",
                "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDD25"}) {
            TextView t = Skin.text(ui, "", 24, Skin.INK);
            Emoji.set(t, code);
            t.setGravity(Gravity.CENTER);
            Skin.pad(t, 8, 0);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dialog.dismiss();
                    run(null, 178, map("chatId", chatId, "messageId", row.msgId,
                            "reaction", map("reactionType", "EMOJI", "id", code)));
                }
            });
            quick.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(quick);

        action(box, dialog, "Ответить", new Runnable() {
            public void run() { startReply(row); }
        });
        if (plain) action(box, dialog, "Копировать", new Runnable() {
            public void run() {
                ((android.text.ClipboardManager) ui.getSystemService(
                        android.content.Context.CLIPBOARD_SERVICE)).setText(row.text);
                toast("Скопировано");
            }
        });
        action(box, dialog, "Переслать", new Runnable() {
            public void run() { chooseForward(row); }
        });
        if (row.mine && plain && row.media == null) {
            action(box, dialog, "Изменить", new Runnable() {
                public void run() { editMessage(row); }
            });
        }
        if (row.reactions != null) action(box, dialog, "Убрать мою реакцию", new Runnable() {
            public void run() {
                Chats.this.run(null, 179, map("chatId", chatId, "messageId", row.msgId));
            }
        });
        if (plain) {
            android.text.SpannableString links = new android.text.SpannableString(row.text);
            android.text.util.Linkify.addLinks(links, android.text.util.Linkify.WEB_URLS
                    | android.text.util.Linkify.PHONE_NUMBERS);
            for (android.text.style.URLSpan span : links.getSpans(0, links.length(),
                    android.text.style.URLSpan.class)) {
                final String url = span.getURL();
                action(box, dialog, url.startsWith("tel:") ? "Позвонить: " + url.substring(4)
                        : "Открыть: " + url, new Runnable() {
                    public void run() {
                        try {
                            ui.startActivity(new Intent(url.startsWith("tel:") ? Intent.ACTION_DIAL
                                    : Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Exception e) {
                            toast("Нечем открыть");
                        }
                    }
                });
            }
        }
        action(box, dialog, "Удалить", new Runnable() {
            public void run() { confirmDelete(row); }
        });

        ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        dialog.setContentView(scroll, new ViewGroup.LayoutParams(
                ui.getResources().getDisplayMetrics().widthPixels * 85 / 100, -2));
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private void action(LinearLayout box, final android.app.Dialog dialog, String label,
                        final Runnable what) {
        Button b = Skin.button(ui, label, Skin.GLASS, 0xff5b8fc4, 14);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dialog.dismiss();
                what.run();
            }
        });
        box.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Фото на весь экран, нажатие закрывает. */
    private void showPhoto(String url) {
        final android.app.Dialog dialog = new android.app.Dialog(ui,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ZoomImage image = new ZoomImage(ui);
        image.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.setContentView(image, new ViewGroup.LayoutParams(-1, -1));
        Photos.show(ui, url, image);
        dialog.show();
    }

    private void startReply(Row row) {
        replyLink = map("type", "REPLY", "messageId", row.msgId);
        String q = row.text == null ? "" : row.text;
        if (q.length() > 50) q = q.substring(0, 50) + "...";
        if (replyLabel != null) {
            replyLabel.setText("Ответ: " + q + "  (нажмите, чтобы отменить)");
            replyLabel.setVisibility(View.VISIBLE);
            Motion.lift(replyLabel,ui.motion(),false);
        }
    }

    private void clearReply() {
        replyLink = null;
        if (replyLabel != null) replyLabel.setVisibility(View.GONE);
    }

    /** Запрос в фоне; после успеха обновляет переписку. */
    private void run(final String doing, final int opcode, final Map<String, Object> payload) {
        final Map<?, ?> chat = current;
        new Thread(new Runnable() {
            public void run() {
                try {
                    ui.client().request(opcode, payload);
                    sig = "";
                    if (chat != null && current == chat) history(chat);
                    if (doing != null) toast(doing);
                } catch (Exception e) {
                    toast(String.valueOf(e.getMessage()));
                }
            }
        }).start();
    }

    private void chooseForward(final Row row) {
        final Object sourceId = current.get("id");
        final List<Object> targets = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (Object o : chats) {
            targets.add(((Map<?, ?>) o).get("id"));
            labels.add(title((Map<?, ?>) o));
        }
        new android.app.AlertDialog.Builder(ui).setTitle("Переслать в…")
                .setItems(labels.toArray(new CharSequence[0]), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        run("Переслано", 64, map("chatId", targets.get(which), "notify", true,
                                "message", map("cid", System.currentTimeMillis(),
                                        "elements", new ArrayList<Object>(), "attaches", new ArrayList<Object>(),
                                        "link", map("type", "FORWARD", "messageId", row.msgId,
                                                "chatId", sourceId))));
                    }
                }).show();
    }

    private void editMessage(final Row row) {
        final Object chatId = current.get("id");
        final EditText box = new EditText(ui);
        box.setText(row.text);
        new android.app.AlertDialog.Builder(ui).setTitle("Изменить").setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        String text = box.getText().toString().trim();
                        if (text.length() == 0) return;
                        run("Изменено", 67, map("chatId", chatId, "messageId", row.msgId, "text", text,
                                "elements", new ArrayList<Object>(), "attachments", new ArrayList<Object>()));
                    }
                }).show();
    }

    private void confirmDelete(final Row row) {
        final Object chatId = current.get("id");
        new android.app.AlertDialog.Builder(ui).setTitle("Удалить сообщение?")
                .setItems(new CharSequence[] {"Удалить у всех", "Удалить только у меня"},
                        new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int which) {
                                List<Object> ids = new ArrayList<>();
                                ids.add(row.msgId);
                                run("Удалено", 66, map("chatId", chatId, "messageIds", ids,
                                        "forMe", Boolean.valueOf(which == 1)));
                            }
                        }).show();
    }

    // ---------- файлы и видео ----------

    private void chooseAttachment() {
        new android.app.AlertDialog.Builder(ui).setItems(new CharSequence[] {"Фото из галереи", "Файл", "Смайлики"},
                new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            ui.startActivityForResult(new Intent(Intent.ACTION_PICK,
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI), 77);
                        } else if (which == 2) {
                            toggleEmoji();
                        } else {
                            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                            i.setType("*/*");
                            i.addCategory(Intent.CATEGORY_OPENABLE);
                            try {
                                ui.startActivityForResult(Intent.createChooser(i, "Файл"), 78);
                            } catch (Exception e) {
                                toast("Нет приложения для выбора файлов");
                            }
                        }
                    }
                }).show();
    }

    /** Отправка файла: слот загрузки (87), сырые байты, сообщение с вложением FILE. */
    void pickedFile(final Uri uri) {
        final Map<?, ?> chat = current;
        if (chat == null || uri == null) return;
        toast("Отправляю файл...");
        new Thread(new Runnable() {
            public void run() {
                String step = "чтение файла";
                try {
                    String name = null;
                    android.database.Cursor cur = null;
                    try {
                        cur = ui.getContentResolver().query(uri,
                                new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
                        if (cur != null && cur.moveToFirst()) name = cur.getString(0);
                    } catch (Exception ignored) {
                        // у file:// нет колонок
                    } finally {
                        if (cur != null) cur.close();
                    }
                    if (name == null) name = uri.getLastPathSegment() == null ? "file" : uri.getLastPathSegment();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    InputStream in = ui.getContentResolver().openInputStream(uri);
                    byte[] tmp = new byte[8192];
                    int n;
                    while ((n = in.read(tmp)) > 0) {
                        buf.write(tmp, 0, n);
                        if (buf.size() > 8000000) throw new IOException("файл больше 8 МБ");
                    }
                    in.close();
                    byte[] data = buf.toByteArray();

                    step = "запрос 87 (слот загрузки)";
                    Map<?, ?> slot = ui.client().request(87, map("count", 1));
                    Object url = findField(slot, "url"), id = findField(slot, "fileId");
                    Object token = findField(slot, "token");
                    if (url == null || id == null) throw new IOException("ответ сервера: " + slot);

                    step = "загрузка файла";
                    String safe = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20");
                    Raw.post(ui, String.valueOf(url), "application/octet-stream",
                            "Content-Disposition: attachment; filename=\"" + safe + "\"\r\n"
                                    + "Content-Range: bytes 0-" + (data.length - 1) + "/" + data.length + "\r\n",
                            data);

                    step = "сообщение 64";
                    Map<String, Object> attach = map("_type", "FILE", "fileId", id);
                    if (token != null) attach.put("token", String.valueOf(token));
                    List<Object> attaches = new ArrayList<>();
                    attaches.add(attach);
                    Map<String, Object> message = map("text", "", "cid", System.currentTimeMillis(),
                            "elements", new ArrayList<Object>(), "attaches", attaches);
                    for (int attempt = 0; ; attempt++) {
                        try {
                            ui.client().request(64, map("chatId", chat.get("id"), "notify", true,
                                    "message", message));
                            break;
                        } catch (MaxPacket.MaxError e) {
                            String text = String.valueOf(e.getMessage());
                            boolean wait = text.contains("not.ready") || text.contains("not.found");
                            if (!wait || attempt >= 8) throw e;
                            Thread.sleep(2000);
                        }
                    }
                    sig = "";
                    if (current == chat) history(chat);
                    toast("Файл отправлен");
                } catch (Exception e) {
                    toast("Файл [" + step + "]: " + e.getMessage());
                }
            }
        }).start();
    }

    private void openFile(final Row row) {
        final Object chatId = current == null ? null : current.get("id");
        toast("Скачиваю файл...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    Object url = row.direct;
                    if (url == null) {
                        Map<String,Object> request = map("fileId",row.fileId,"chatId",chatId,"messageId",row.msgId);
                        if (row.attachToken != null) request.put("token", row.attachToken);
                        url = findField(ui.client().request(88,request),"url");
                    }
                    if (url == null) throw new IOException("Нет ссылки на документ");
                    File f = MediaDownload.save(ui,String.valueOf(url),row.fileName,row.fileSize);
                    String name = f.getName();
                    int dot = name.lastIndexOf('.');
                    String mime = dot > 0 ? android.webkit.MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase()) : null;
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(Uri.fromFile(f), mime == null ? "*/*" : mime);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        ui.startActivity(i);
                    } catch (Exception e) {
                        toast("Сохранено: " + f.getPath());
                    }
                } catch (Exception e) {
                    toast("Файл: " + e.getMessage());
                }
            }
        }).start();
    }

    private static String pickVideoUrl(Map<?, ?> r) {
        String[] order = {"MP4_480", "MP4_360", "MP4_720", "MP4_240", "MP4_144", "MP4_1080"};
        for (String k : order) if (r.get(k) != null) return String.valueOf(r.get(k));
        for (Map.Entry<?, ?> e : r.entrySet()) {
            if (String.valueOf(e.getKey()).toUpperCase().startsWith("MP4") && e.getValue() != null) {
                return String.valueOf(e.getValue());
            }
        }
        Object u = findField(r, "url");
        return u == null ? null : String.valueOf(u);
    }

    private String videoLink(Row row, Object chatId) throws Exception {
        if (row.videoId == null) return row.direct;
        Map<String,Object> q = map("videoId",row.videoId,"chatId",chatId,"messageId",row.msgId);
        if (row.attachToken != null) q.put("token",row.attachToken);
        String url = pickVideoUrl(ui.client().request(83,q));
        if (url == null) url = row.direct;
        if (url == null) throw new IOException("Нет ссылки на видео");
        return url;
    }

    private void saveMedia(final Row row, final boolean video) {
        final Object chatId = current.get("id");
        toast("Скачиваю…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    String link = video ? videoLink(row,chatId) : row.direct;
                    String path = new java.net.URL(link).getPath().toLowerCase(Locale.US);
                    String ext = video ? ".mp4" : path.endsWith(".png") ? ".png" :
                            path.endsWith(".json") ? ".json" : path.endsWith(".jpg") ? ".jpg" : ".webp";
                    File f = MediaDownload.save(ui,link,"OldMax_" + row.msgId + ext,0);
                    toast("Сохранено: " + f.getPath());
                } catch (Exception ex) {
                    String error = MaxTls.mediaError(ex);
                    toast(error != null ? error : "Загрузка: " + ex.getMessage());
                }
            }
        }).start();
    }

    private void playVideo(final Row row) {
        final Object chatId = current == null ? null : current.get("id");
        toast("Загружаю видео...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    String url = videoLink(row,chatId);
                    final String local = VideoProxy.start(ui, url);
                    ui.runOnUiThread(new Runnable() {
                        public void run() { showVideo(local); }
                    });
                } catch (Exception e) {
                    toast("Видео: " + e.getMessage());
                }
            }
        }).start();
    }

    private void showVideo(String local) {
        final android.app.Dialog dialog = new android.app.Dialog(ui,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        final android.widget.VideoView video = new android.widget.VideoView(ui);
        FrameLayout frame = new FrameLayout(ui);
        frame.setBackgroundColor(0xff000000);
        frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        video.setMediaController(new android.widget.MediaController(ui));
        video.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
            public void onPrepared(android.media.MediaPlayer mp) { video.start(); }
        });
        video.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
            public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                String error = VideoProxy.error();
                toast(error != null ? error : "Не удалось воспроизвести видео на этом устройстве (" + what + "/" + extra + ")");
                dialog.dismiss();
                return true;
            }
        });
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) { video.stopPlayback(); }
        });
        dialog.setContentView(frame);
        video.setVideoURI(Uri.parse(local));
        dialog.show();
    }

    private static Object findField(Object value, String wanted) {
        if (value instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) value;
            for (Object k : m.keySet()) {
                if (wanted.equalsIgnoreCase(String.valueOf(k))) return m.get(k);
            }
            for (Object v : m.values()) {
                Object found = findField(v, wanted);
                if (found != null) return found;
            }
        } else if (value instanceof List) {
            for (Object v : (List<?>) value) {
                Object found = findField(v, wanted);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Object findJsonField(Object value, String wanted) throws Exception {
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            java.util.Iterator<String> it = object.keys();
            while (it.hasNext()) {
                String key = it.next();
                Object child = object.get(key);
                if (wanted.equalsIgnoreCase(key)) return child;
                Object found = findJsonField(child, wanted);
                if (found != null) return found;
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                Object found = findJsonField(array.get(i), wanted);
                if (found != null) return found;
            }
        }
        return null;
    }

    void picked(final Uri uri) {
        final Map<?, ?> chat = current;
        if (chat == null) return;
        toast("Отправляю фото...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    post(chat.get("id"), "", uploadPhoto(uri), null);
                } catch (Exception e) {
                    toast("Фото: " + e.getMessage());
                }
            }
        }).start();
    }

    boolean active(ChatAdmin source) {
        return source == admin && current != null && !ui.isFinishing();
    }

    void chatUpdated(ChatAdmin source, Map<?,?> chat) {
        if (!active(source)) return;
        topTitleText = title(chat);
        refreshTitle();
        List<Object> updated = new ArrayList<Object>(chats);
        for (int i=0; i<updated.size(); i++) {
            if (chat.get("id").equals(((Map<?,?>)updated.get(i)).get("id"))) {
                updated.set(i,chat);
                break;
            }
        }
        chats = updated;
    }

    void chooseAvatar(ChatAdmin source) {
        if (!active(source)) return;
        avatarTarget = source;
        try {
            ui.startActivityForResult(new Intent(Intent.ACTION_PICK,MediaStore.Images.Media.EXTERNAL_CONTENT_URI),79);
        } catch (Exception e) {
            avatarTarget = null;
            toast("Не удалось открыть галерею");
        }
    }

    void avatarPicked(Uri uri) {
        ChatAdmin target = avatarTarget;
        avatarTarget = null;
        if (target != null && active(target)) target.avatar(uri);
    }

    String uploadPhoto(Uri uri) throws Exception {
        byte[] jpeg = shrink(uri);
        Map<?, ?> r = ui.client().request(80, map("count", 1));
        String boundary = "----OldMax" + System.currentTimeMillis();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; "
                + "filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").getBytes("US-ASCII"));
        b.write(jpeg);
        b.write(("\r\n--" + boundary + "--\r\n").getBytes("US-ASCII"));
        byte[] answer = Photos.post(ui, String.valueOf(r.get("url")),
                "multipart/form-data; boundary=" + boundary, b.toByteArray());
        JSONObject photos = new JSONObject(new String(answer, "UTF-8")).getJSONObject("photos");
        String key = (String) photos.keys().next();
        return photos.getJSONObject(key).getString("token");
    }

    private byte[] shrink(Uri uri) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream input = ui.getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("Не удалось открыть фото");
        try { BitmapFactory.decodeStream(input,null,o); } finally { input.close(); }
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Формат не поддерживается");
        o.inSampleSize = 1;
        long budget = Math.min(1400000L,Runtime.getRuntime().maxMemory()/24);
        while (Math.max(o.outWidth,o.outHeight)/o.inSampleSize > 1280 ||
                (long)(o.outWidth/o.inSampleSize)*(o.outHeight/o.inSampleSize) > budget) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        input = ui.getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("Не удалось открыть фото");
        Bitmap bmp;
        try { bmp = BitmapFactory.decodeStream(input,null,o); } finally { input.close(); }
        if (bmp == null) throw new IOException("Формат не поддерживается");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!bmp.compress(Bitmap.CompressFormat.JPEG,85,out)) throw new IOException("Ошибка сжатия фото");
            return out.toByteArray();
        } finally { bmp.recycle(); }
    }

    private void toast(final String s) {
        ui.runOnUiThread(new Runnable() {
            public void run() { Toast.makeText(ui, s, Toast.LENGTH_LONG).show(); }
        });
    }

    private void history(Map<?, ?> chat) { history(chat, false); }

    private void history(final Map<?, ?> chat, final boolean quiet) {
        history(chat, quiet, false);
    }

    private static void addMedia(Row row, Map<?, ?> message, int depth) {
        if (depth > 3) return;
        Map<?, ?> inner = Attachments.forwarded(message);
        if (inner != null) {
            String text = Attachments.first(inner, "text");
            if (text != null && !text.equals(row.text)) append(row, text);
            addMedia(row,inner,depth+1);
        }
        if (!(message.get("attaches") instanceof List)) return;
        for (Object raw : (List<?>)message.get("attaches")) {
            if (!(raw instanceof Map)) continue;
            Map<?, ?> a = (Map<?, ?>)raw;
            String type = Attachments.type(a);
            Row part = new Row();
            part.msgId = row.msgId;
            part.voiceMs = ChatTools.number(a.get("duration"));
            part.direct = Attachments.first(a,"url");
            part.attachToken = Attachments.first(a,"token","videoToken","fileToken");
            if ("PHOTO".equals(type) || "STICKER".equals(type)) {
                part.sticker = "STICKER".equals(type);
                part.photo = part.sticker ? Attachments.first(a,"previewUrl","thumbnail","url","baseUrl")
                        : Attachments.first(a,"baseUrl","url","previewUrl","thumbnail");
                if (part.sticker) {
                    part.direct = Attachments.first(a,"url","baseUrl","previewUrl","thumbnail","lottieUrl");
                    if (part.photo == null) append(row,"Стикер без превью");
                }
            } else if ("AUDIO".equals(type)) {
                part.photo = Attachments.first(a,"url","baseUrl");
                part.audio = true;
                Object w = a.get("wave");
                part.wave = w instanceof byte[] ? (byte[])w : null;
            } else if ("FILE".equals(type) || "DOCUMENT".equals(type)) {
                part.fileId = a.get("fileId");
                part.fileName = Attachments.first(a,"name","fileName");
                if (part.fileName == null) part.fileName = "Документ";
                part.fileSize = ChatTools.number(a.get("size"));
                part.fileAttach = part.fileId != null || part.direct != null;
            } else if ("VIDEO".equals(type)) {
                part.videoId = a.get("videoId");
                part.videoAttach = part.videoId != null || part.direct != null;
                part.circle = "1".equals(String.valueOf(a.get("videoType")));
                part.poster = Attachments.first(a,"previewUrl","thumbnail");
            } else if (("REPOST".equals(type) || "FORWARD".equals(type)) && a.get("message") instanceof Map) {
                Map<?,?> nested = (Map<?,?>)a.get("message");
                row.quote = "Пересланное";
                String text = Attachments.first(nested,"text");
                if (text != null) append(row,text);
                addMedia(row,nested,depth+1);
                continue;
            }
            if (part.photo == null && !part.videoAttach && !part.fileAttach && !(part.sticker && part.direct != null)) {
                if (!part.sticker) append(row,Attachments.describe(a));
                continue;
            }
            if (row.media == null) row.media = new ArrayList<Row>();
            row.media.add(part);
        }
    }

    private static void append(Row row, String text) {
        row.text = row.text.length() == 0 ? text : row.text + "\n" + text;
    }

    private long openingUnread;
    private Object firstUnread;

    private static long messageTime(Object item) {
        return ChatTools.number(((Map<?, ?>) item).get("time"));
    }

    private void history(final Map<?, ?> chat, final boolean quiet, final boolean earlier) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            poll.post(new Runnable() {
                public void run() { history(chat, quiet, earlier); }
            });
            return;
        }
        if (current != chat || (earlier && loaded.isEmpty())) return;
        if (busy && !quiet) {
            poll.postDelayed(new Runnable() {
                public void run() { history(chat, false, earlier); }
            }, 300);
            return;
        }
        if (busy) return;
        busy = true;
        final List<?> previous = loaded;
        final ListView target = messages;
        final long from = earlier ? messageTime(previous.get(0)) - 1 : System.currentTimeMillis();
        if (earlier) older.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    Map<?, ?> r = ui.client().request(49, map("chatId", chat.get("id"),
                            "from", from, "forward", 0, "backward", 30,
                            "getMessages", true));
                    List<?> list = (List<?>) r.get("messages");
                    if (list == null) list = new ArrayList<Object>();
                    final boolean shortPage = list.size() < 30;
                    // При обычном обновлении заменяем хвост истории, включая удалённые сообщения.
                    long boundary = Long.MAX_VALUE;
                    for (Object item : list) boundary = Math.min(boundary, messageTime(item));
                    final List<Object> page = new ArrayList<Object>();
                    Set<Object> seen = new HashSet<Object>();
                    for (Object item : list) {
                        Object id = ((Map<?, ?>) item).get("id");
                        if (id == null || seen.add(id)) page.add(item);
                    }
                    for (Object item : previous) {
                        if (!earlier && (shortPage || messageTime(item) >= boundary)) continue;
                        Object id = ((Map<?, ?>) item).get("id");
                        if (id == null || seen.add(id)) page.add(item);
                    }
                    Collections.sort(page, new Comparator<Object>() {
                        public int compare(Object a, Object b) {
                            long x = messageTime(a), y = messageTime(b);
                            return x == y ? 0 : x < y ? -1 : 1;
                        }
                    });
                    if (page.size() > 300) page.subList(0, page.size() - 300).clear();
                    list = page;
                    Set<Long> ids = new HashSet<>();
                    for (Object o : list) {
                        Object s = ((Map<?, ?>) o).get("sender");
                        if (s != null) ids.add(num(s));
                    }
                    ids.remove(me);
                    loadNames(ids);
                    String chatType = String.valueOf(chat.get("type"));
                    boolean group = "CHAT".equals(chatType);
                    long othersRead = readByOthers(chat);
                    Object lastIncoming = null;
                    SimpleDateFormat fmt = new SimpleDateFormat("HH:mm");
                    SimpleDateFormat dayFmt = new SimpleDateFormat("d MMMM yyyy", new Locale("ru"));
                    final List<Row> rows = new ArrayList<>();
                    StringBuilder signature = new StringBuilder().append(list.size());
                    String lastDay = "";
                    for (Object o : list) {
                        Map<?, ?> m = (Map<?, ?>) o;
                        long s = m.get("sender") == null ? 0 : num(m.get("sender"));
                        Date when = new Date(num(m.get("time")));
                        String day = dayFmt.format(when);
                        if (!day.equals(lastDay)) {
                            Row d = new Row();
                            d.kind = 3;
                            String near = nearDay(when);
                            d.name = near == null ? day : near;
                            rows.add(d);
                            lastDay = day;
                        }
                        Row row = new Row();
                        row.kind = 2;
                        row.group = group;
                        row.senderColor = ChatTools.nameColor(s);
                        row.mine = s == me;
                        if (s == me && !"CHANNEL".equals(chatType)) {
                            row.ticks = num(m.get("time")) <= othersRead ? 2 : 1;
                        }
                        if (s != me && m.get("id") != null) lastIncoming = m.get("id");
                        row.name = s == me ? myName : names.containsKey(s) ? names.get(s) : title(chat);
                        row.msgId = m.get("id");
                        Object linkObj = m.get("link");
                        if (linkObj instanceof Map) {
                            Map<?, ?> link = (Map<?, ?>) linkObj;
                            Object inner = link.get("message");
                            String innerText = inner instanceof Map && ((Map<?, ?>) inner).get("text") != null
                                    ? String.valueOf(((Map<?, ?>) inner).get("text")) : "";
                            if ("FORWARD".equals(String.valueOf(link.get("type")))) {
                                row.quote = "Пересланное" + (innerText.length() > 0 ? ": " + innerText : "");
                            } else if (innerText.length() > 0) {
                                row.quote = "Ответ: " + innerText;
                            }
                        }
                        Object info = m.get("reactionInfo");
                        if (info instanceof Map && ((Map<?, ?>) info).get("counters") instanceof List) {
                            StringBuilder sb = new StringBuilder();
                            for (Object cobj : (List<?>) ((Map<?, ?>) info).get("counters")) {
                                if (!(cobj instanceof Map)) continue;
                                Map<?, ?> cm = (Map<?, ?>) cobj;
                                sb.append(cm.get("reaction")).append(' ').append(cm.get("count")).append("  ");
                            }
                            if (sb.length() > 0) row.reactions = sb.toString().trim();
                        }
                        row.time = fmt.format(when);
                        row.text = m.get("text") == null ? "" : String.valueOf(m.get("text"));
                        if (Attachments.forwarded(m) != null) row.quote = "Пересланное";
                        addMedia(row,m,0);
                        if (row.text.isEmpty() && row.media == null && row.quote == null)
                            row.text = "Сообщение без текста";
                        signature.append(':').append(Attachments.preview(m));
                        signature.append(':').append(m.get("id")).append(row.text.hashCode()).append(row.ticks).append(row.reactions);
                        rows.add(row);
                    }
                    // отмечаем входящие прочитанными, чтобы у собеседника появились синие галочки
                    String key = chat.get("id") + ":" + lastIncoming;
                    if (!earlier && current == chat && ui.foreground && lastIncoming != null && !key.equals(markedKey)) {
                        markedKey = key;
                        try {
                            ui.client().request(50, map("type", "READ_MESSAGE", "chatId", chat.get("id"),
                                    "messageId", lastIncoming, "mark", System.currentTimeMillis()));
                        } catch (Exception ignored) {
                            // не критично, попробуем при следующем новом сообщении
                        }
                    }
                    final String newSig = signature.toString();
                    ui.runOnUiThread(new Runnable() {
                        public void run() {
                            if (messages != target || current != chat) return;
                            if (firstUnread == null && openingUnread > 0) {
                                long left = openingUnread;
                                for (int i = rows.size()-1; i >= 0; i--) {
                                    Row row = rows.get(i);
                                    if (row.kind == 2 && !row.mine && --left == 0) {
                                        firstUnread = row.msgId;
                                        break;
                                    }
                                }
                            }
                            if (firstUnread != null) for (int i = 0; i < rows.size(); i++) {
                                if (firstUnread.equals(rows.get(i).msgId)) {
                                    Row divider = new Row();
                                    divider.kind = 3;
                                    divider.name = "Непрочитанные сообщения";
                                    rows.add(i,divider);
                                    break;
                                }
                            }
                            loaded = page;
                            if (shortPage || page.size() >= 300 || (earlier && page.size() <= previous.size())) {
                                atStart = true;
                                older.setVisibility(View.GONE);
                                if (earlier) toast(page.size() >= 300 ? "Лимит просмотра: 300 сообщений" : "Начало переписки");
                            }
                            if (newSig.equals(sig)) return;
                            sig = newSig;
                            boolean atEnd = !earlier && (messages.getAdapter() == null
                                    || messages.getLastVisiblePosition() >= shown - 1);
                            int pos = messages.getFirstVisiblePosition();
                            View first = messages.getChildAt(0);
                            int top = first == null ? 0 : first.getTop();
                            if (!atEnd && first != null) {
                                Row anchor = (Row) messages.getItemAtPosition(pos);
                                if (anchor.kind == 3 && messages.getChildCount() > 1) {
                                    anchor = (Row) messages.getItemAtPosition(++pos);
                                    top = messages.getChildAt(1).getTop();
                                }
                                if (anchor.msgId != null) for (int i = 0; i < rows.size(); i++) {
                                    if (anchor.msgId.equals(rows.get(i).msgId)) { pos = i; break; }
                                }
                            }
                            if (!rows.isEmpty()) {
                                Row latest = rows.get(rows.size()-1);
                                latest.animate = !earlier && atEnd && lastVisibleMessage != null
                                        && !lastVisibleMessage.equals(latest.msgId);
                                lastVisibleMessage = latest.msgId;
                            }
                            messages.setAdapter(adapter(rows));
                            shown = rows.size();
                            if (atEnd) messages.setSelection(rows.size() - 1);
                            else messages.setSelectionFromTop(pos, top);
                        }
                    });
                } catch (Exception e) {
                    if (!quiet) toast(String.valueOf(e.getMessage()));
                } finally {
                    poll.post(new Runnable() {
                        public void run() {
                            busy = false;
                            if (earlier && messages == target && older != null) older.setEnabled(true);
                        }
                    });
                }
            }
        }).start();
    }
boolean back() {
    if (current == null) return false;
    if (emojiBox != null && emojiBox.getVisibility() == View.VISIBLE) {
        emojiBox.setVisibility(View.GONE);
        return true;
    }
    showMain(0);
    return true;
}





}
