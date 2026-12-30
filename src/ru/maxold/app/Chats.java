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
import static ru.maxold.app.MaxPacket.map;

/** Вкладки, список чатов, переписка и отправка фото. Методы экрана вызываются в UI-потоке. */
final class Chats {
    private static final class Row {
        int kind;                 // 0 раздел, 1 чат, 2 сообщение
        String name, text, photo, time, avatar, conference;
        boolean mine, animate;
        boolean audio;
        boolean group;
        int ticks;                // 0 нет, 1 отправлено, 2 прочитано
        long stickerId;
        Object quoteId;
        Map<?,?> interactive;
        Object msgId, fileId, videoId;
        String quote, reactions, fileName, attachToken, role;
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
    ChatExtras extras,picker;
    private final LocalStore store;
    private boolean archive,offline,draining;
    private volatile boolean closed;
    private volatile long sending;
    private TextView outbox,pinnedBar;
    private Button channelSound;
    private long pinnedId;
    private ChatAdmin admin, avatarTarget;
    private Object lastVisibleMessage;
    private List<?> chats;
    final long me;
    private String myName = "Я", myPhone = "";
    private final Map<Long, String> names = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<Long, String> avatars = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String,Long> serverMute=new java.util.concurrent.ConcurrentHashMap<>();
    private String myAvatar;
    private Map<?, ?> current;
    private ListView messages;

    // автообновление
    private final android.os.Handler poll = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean polling, listBusy, refreshPending;
    private ListView manualRefresh;
    private volatile boolean busy;
    private List<?> loaded = Collections.emptyList();
    private boolean atStart;
    private Button older;
    private long newestMessageTime;
    private int ticks, tab, shown;
    private long lastTyping, typingUntil;
    private View emojiBox;
    private TextView topTitle,topStatus;
    private View presenceDot;
    private String topTitleText = "";
    private TextView replyLabel;
    Map<String, Object> replyLink;
    private String sig = "", query = "", markedKey = "";
    private List<Row> listRows;
    private BaseAdapter listAdapter;
    private boolean listContacts;
    private boolean unreadOnly;
    private int folder;
    private final Map<Long,Long> onlineUntil=new java.util.concurrent.ConcurrentHashMap<>();
    private TextView listTitle;
    final android.content.SharedPreferences pins;

    private Chats(MainActivity ui, Map<?, ?> login) {
        this.ui = ui;
        store=LocalStore.get(ui);
        List<?> c = (List<?>) login.get("chats");
        chats = c == null ? new ArrayList<Object>() : c;
        for (Object o : chats) {
            newestMessageTime = Math.max(newestMessageTime, ChatTools.lastTime((Map<?, ?>) o));
        }
        Map<?, ?> p = (Map<?, ?>) login.get("profile");
        Map<?, ?> contact = p == null ? null : (Map<?, ?>) p.get("contact");
        me = contact == null ? 0 : num(contact.get("id"));
        pins = ui.getSharedPreferences("pins_" + me, 0);
        applyMuteSettings(ChatExtras.obj(login.get("settings")));
        for(Map.Entry<?,?> item:ChatExtras.obj(login.get("presence")).entrySet())updatePresence(ChatTools.number(item.getKey()),ChatExtras.obj(item.getValue()));
        applyMuteSettings(ChatExtras.obj(ChatExtras.obj(login.get("config")).get("user")));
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
        c.loadMuteSettings();
        c.store.activate(c.me,ui.sessionToken());
        c.snapshot(c.chats);
        c.present();
    }

    static void cached(MainActivity ui, Map<?,?> data){
        Chats c=new Chats(ui,data);
        for(Map.Entry<?,?> item:ChatExtras.obj(data.get("names")).entrySet())
            c.names.put(num(item.getKey()),String.valueOf(item.getValue()));
        c.offline=true;
        c.present();
    }

    private void present(){
        final Chats c=this;
        ui.runOnUiThread(new Runnable() {
            public void run() {
                ui.chats = c;
                Skin.load(ui);
                try {
                    c.showMain(0);
                    c.notification(ui.getIntent());
                    c.drain();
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

    long peer(Map<?, ?> chat) {
        Map<?, ?> p = (Map<?, ?>) chat.get("participants");
        if (chat.get("title") != null || p == null) return 0;
        for (Object k : p.keySet()) if (num(k) != me) return num(k);
        return 0;
    }

    private void loadNames(Set<Long> ids) throws Exception {
        ids.removeAll(names.keySet());
        fetchContacts(ids);
    }
    void loadStoryAvatars(Set<Long> ids) throws Exception{ids.removeAll(avatars.keySet());ids.remove(me);fetchContacts(ids);}
    private void fetchContacts(Set<Long> ids) throws Exception {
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

    String title(Map<?, ?> chat) {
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
        SimpleDateFormat f = DisplayTime.format("yyyyMMdd");
        Calendar c = Calendar.getInstance(DisplayTime.zone());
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
        return DisplayTime.format(day == null ? "dd.MM" : "HH:mm").format(when);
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
                    if(Aero.active()){Aero.glass(t,R.drawable.aero_blue);t.setTextColor(Skin.INK);}
                    if(Skin.modern){t.setBackgroundDrawable(Flat.header(ui));t.setText(r.name.toUpperCase(new java.util.Locale("ru")));t.setTextSize(12);}
                    Skin.pad(t, 4, 10);
                    return t;
                }
                if (r.kind == 3) {
                    TextView day = Skin.text(ui, r.name, 11, Skin.FADED);
                    day.setGravity(Gravity.CENTER);
                    if(Aero.active()){
                        FrameLayout line=new FrameLayout(ui);
                        Skin.pad(line,4,0);Aero.glass(day,R.drawable.aero_day);
                        day.setTextColor(-1);Skin.pad(day,3,12);
                        line.addView(day,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));return line;
                    }
                    Skin.pad(day, 6, 0);
                    return day;
                }
                if (r.kind == 2) return messageView(r);
                LinearLayout row = new LinearLayout(ui);
                    if(Skin.metro)row.setBackgroundColor(Skin.BG);
                    else if (Skin.material) row.setBackgroundDrawable(Skin.shape(ui,R.drawable.m3_surface,Skin.ZEBRA));
                    else row.setBackgroundColor(Skin.dark ? (i % 2 == 0 ? Skin.BG : Skin.ZEBRA) : i % 2 == 0 ? 0xffffffff : Skin.ZEBRA);
                if(Skin.modern)row.setBackgroundDrawable(Flat.row(ui));
                if(Aero.active())Aero.glass(row,R.drawable.aero_row);
                Skin.pad(row, Micro.rowPad(ui), 10);
                LinearLayout col = new LinearLayout(ui);
                col.setOrientation(LinearLayout.VERTICAL);
                if (r.kind == 1) {
                    TextView badge = Skin.text(ui, r.name.length() == 0 ? "?"
                            : r.name.substring(0, 1).toUpperCase(), 20, 0xffffffff);
                    badge.setGravity(Gravity.CENTER);
                    badge.setTypeface(Typeface.DEFAULT_BOLD);
                    int[] c = {0xffd2691c, 0xff3f9a52, 0xff3f78b5, 0xff9a52a8};
                    int base = c[(r.name.hashCode() & 0x7fffffff) % 4];
                    badge.setBackgroundDrawable(Skin.avatar(ui, base));
                    LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(
                            Skin.dp(ui, Skin.modern?(Flat.holo()?46:50):42), Skin.dp(ui, Skin.modern?(Flat.holo()?46:50):42));
                    b.rightMargin = Skin.dp(ui, 10);
                    FrameLayout frame = new FrameLayout(ui);
                    if(Aero.active()){Aero.glass(frame,R.drawable.aero_avatar);int inset=Skin.dp(ui,3);frame.setPadding(inset,inset,inset,inset);}
                    frame.addView(badge, new FrameLayout.LayoutParams(-1, -1));
                    frame.setOnLongClickListener(v->{peek(r.chat,false);return true;});
                    frame.setOnClickListener(v->showChat(r.chat));
                    if (!ui.offlineMode && r.avatar != null) {
                        ImageView av = Skin.modern&&!Flat.holo()?new AvatarImage(ui):new ImageView(ui);
                        av.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        frame.addView(av, new FrameLayout.LayoutParams(-1, -1));
                        Photos.avatar(ui, r.avatar, av);
                    }
                    if(Skin.modern&&!Flat.holo()&&isOnline(peer(r.chat))){View dot=new View(ui);dot.setBackgroundDrawable(Flat.box(ui,Skin.accent,8,Skin.BG));FrameLayout.LayoutParams dotSize=new FrameLayout.LayoutParams(Skin.dp(ui,10),Skin.dp(ui,10),Gravity.RIGHT|Gravity.BOTTOM);frame.addView(dot,dotSize);}
                    row.addView(frame, b);
                    TextView name = Skin.text(ui, r.name, 16, Skin.INK);
                    name.setTypeface(Typeface.DEFAULT_BOLD);
                    name.setSingleLine(true);
                    TextView last = Skin.text(ui, Micro.preview(ui,r.text), Flat.holo()?13:14, r.text.startsWith("Черновик:")?Skin.RED:Skin.FADED);
                    last.setSingleLine(true);
                    Emoji.set(last, Micro.preview(ui,r.text));
                    LinearLayout upper = new LinearLayout(ui);
                    upper.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                    upper.addView(Skin.text(ui, r.time == null ? "" : r.time, Skin.metro?12:11, Skin.FADED));
                    LinearLayout lower = new LinearLayout(ui);
                    lower.addView(last, new LinearLayout.LayoutParams(0, -2, 1));
                    if (r.unread > 0) {
                        TextView count = Skin.text(ui, r.unread > 99 ? "99+" : String.valueOf(r.unread),
                                11, 0xffffffff);
                        count.setTypeface(Typeface.DEFAULT_BOLD);
                        if (Skin.custom && !Skin.material && !Skin.metro) count.setTextColor(0xff101010);
                        count.setGravity(Gravity.CENTER);
                        count.setMinWidth(Skin.dp(ui, 20));
                        count.setBackgroundDrawable(Skin.modern?Flat.box(ui,muted(String.valueOf(r.chat.get("id")))?0xff3d5064:Skin.accent,Flat.holo()?2:12,0):Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
                        if(Aero.active()){Aero.glass(count,R.drawable.aero_amber);count.setTextColor(Aero.ink(Skin.accent,Skin.dark));count.setShadowLayer(1.5f,0,1.5f,0xb33d1400);}
                        if(Flat.holo()&&!muted(String.valueOf(r.chat.get("id"))))count.setTextColor(0xff002434);
                        Skin.pad(count, 1, 5);
                        lower.addView(count);
                        last.setTypeface(Typeface.DEFAULT_BOLD);
                        if(!r.text.startsWith("Черновик:"))last.setTextColor(Skin.INK);
                    }
                    col.addView(upper);
                    col.addView(lower);
                } else {
                    TextView head = Skin.text(ui, r.name + " (" + r.time + "):", 13,
                            r.mine ? Skin.BLUE : Skin.RED);
                    head.setTypeface(Typeface.DEFAULT_BOLD);
                    col.addView(head);
                    if (r.text.length() > 0) col.addView(Skin.text(ui, r.text, 15, Skin.metro&&r.mine?Metro.onAccent():Skin.INK));
                    if (r.photo != null) {
                                                if (r.audio) {
                            col.addView(new VoiceBubble(ui, r.photo, r.voiceMs, r.wave),
                                    new LinearLayout.LayoutParams(Skin.dp(ui, Skin.modern?202:170), Skin.dp(ui, 46)));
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
    private void renderMedia(LinearLayout bubble, final Row r, int screen, Row parent, boolean standaloneCircle) {
        if(r.interactive!=null && extras!=null)extras.render(bubble,r.interactive,r.msgId,screen*60/100);
        if (r.photo != null) {
            if (r.audio) {
                bubble.addView(new VoiceBubble(ui, r.photo, r.voiceMs, r.wave),
                        new LinearLayout.LayoutParams(Skin.dp(ui, Skin.modern?202:170), Skin.dp(ui, 46)));
            } else {
                ImageView image = new ImageView(ui);
                if (ui.offlineMode || manualPictures()) image.setImageResource(android.R.drawable.ic_menu_gallery);
                else Photos.show(ui, r.photo, image);
                final String url = r.photo;
                image.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { showPhoto(url); }
                });
                if(r.stickerId!=0)image.setOnLongClickListener(view->{
                    if(extras!=null)new StickerPicker(extras).fromSticker(r.stickerId);
                    return true;
                });
                int side = Math.min(Skin.dp(ui, r.sticker?150:200), screen * 55 / 100);
                if(Aero.active()&&!r.sticker){Aero.glass(image,R.drawable.aero_photo);Skin.pad(image,2,2);}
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
            if(r.circle){
                Object chatId=current==null?null:current.get("id");
                int small=Math.min(Skin.dp(ui,180),screen*55/100),large=Math.min(Skin.dp(ui,270),screen*75/100);
                CircleBase.Source source=()->VideoProxy.start(ui,videoLink(r,chatId));
                String poster=manualPictures()?null:r.poster;
                int background=standaloneCircle?Skin.CHAT:parent.mine?Skin.OUT:Skin.IN;
                View circle=android.os.Build.VERSION.SDK_INT>=14?
                    new InlineCircle(ui,poster,r.voiceMs,small,large,background,source):
                    new SurfaceCircle(ui,poster,r.voiceMs,small,large,background,source);
                circle.setOnLongClickListener(v->{showActions(parent);return true;});
                bubble.addView(circle,new LinearLayout.LayoutParams(small,small));
                return;
            }
            if (r.poster != null && !manualPictures()) {
                ImageView poster=new ImageView(ui);
                Photos.show(ui,r.poster,poster);
                poster.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { playVideo(item); }
                });
                int side = Math.min(Skin.dp(ui,160),screen*50/100);
                bubble.addView(poster,new LinearLayout.LayoutParams(side,side*9/16));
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

    private View messageView(final Row r) {
        int tw = Flat.holo()?Skin.dp(ui,5):Skin.metro?Skin.dp(ui,7):Skin.material||Skin.modern ? 0 : Bubble.tailWidth(ui), h = Skin.dp(ui, Flat.holo()?7:Skin.material||Skin.modern||Aero.active()?11:8), v = Skin.dp(ui, 5);
        int screen = Math.min(Skin.dp(ui,600),ui.getResources().getDisplayMetrics().widthPixels);
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(row, 3, 6);
        // иначе кнопки внутри облачка не дают нажать на само сообщение
        row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (r.group && !r.mine) {
            TextView who = Skin.text(ui, r.name+(r.role==null?"":" · "+r.role), 11, Skin.metro?Skin.mix(r.senderColor,-1,45):r.senderColor);
            who.setTypeface(Typeface.DEFAULT_BOLD);
            who.setPadding(tw + h, 0, 0, Skin.dp(ui, 1));
            row.addView(who);
        }
        LinearLayout bubble;
        int messageInk=Skin.metro&&r.mine?Metro.onAccent():Skin.INK;
        int detail=Skin.metro&&r.mine?Metro.onAccent():Skin.FADED;
        if(Aero.active()){
            bubble=(LinearLayout)ui.getLayoutInflater().inflate(r.mine?R.layout.item_message_out:R.layout.item_message_in,row,false);
            int radius=AppearanceProfiles.radius(ui,0);
            if(!Skin.dark&&radius==15&&(!r.mine||Skin.BAR==Aero.BLUE))Aero.shine(bubble.getBackground());
            else bubble.setBackgroundDrawable(Aero.bubble(ui,r.mine,Skin.dark,Skin.BAR,radius));
            if(r.mine){messageInk=Aero.ink(Skin.BAR,Skin.dark);detail=messageInk==-1?0xffe6f4ff:0xff153754;}
        }else{
            bubble=new LinearLayout(ui);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackgroundDrawable(Skin.modern?Flat.bubble(ui,r.mine):Skin.metro?Metro.bubble(ui,r.mine):Skin.material ? Flat.materialBubble(ui,r.mine) : new Bubble(ui, r.mine));
        }
        bubble.setPadding(h + (r.mine ? 0 : tw), v, h + (r.mine ? tw : 0), v + 1);
        if (r.quote != null) {
            TextView quote = Skin.text(ui, r.quote, 12, detail);
            quote.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
            quote.setSingleLine(true);
            quote.setEllipsize(android.text.TextUtils.TruncateAt.END);
            quote.setMaxWidth(screen * 60 / 100);
            quote.setPadding(Skin.dp(ui, 4), 0, 0, Skin.dp(ui, 3));
            if(Flat.holo()||Aero.active()){quote.setBackgroundDrawable(Flat.reply(ui));Skin.pad(quote,4,8);}
            Emoji.set(quote, r.quote);
            if(r.quoteId!=null)quote.setOnClickListener(tapped->jump(r.quoteId));
            bubble.addView(quote);
        }
        if (r.text != null && r.text.length() > 0) {
            TextView text = Skin.text(ui, r.text, 15, messageInk);
            if(Aero.active()&&r.mine&&messageInk==-1)text.setShadowLayer(1,0,1,0x99002b59);
            text.setTextSize(Micro.size(ui,r.text));
            text.setMaxWidth(screen * 70 / 100);
            Emoji.set(text, r.text);
            bubble.addView(text);
        }
        String invitation=r.conference==null?ChatExtras.normalizeConference(r.text):r.conference;
        if(extras!=null && invitation!=null){
            ChatExtras target=extras;
            bubble.addView(target.button("Конференция · вход и QR",()->target.showConference(invitation,false)));
        }
        boolean standaloneCircle=Skin.modern && r.media!=null && r.media.size()==1 && r.media.get(0).circle &&
            (r.text==null||r.text.isEmpty()) && r.quote==null && r.reactions==null && (current==null||ChatWallpaper.prefs(ui).getInt(wallpaperKey(current)+"mode",0)==0);
        if(standaloneCircle){bubble.setBackgroundColor(Color.TRANSPARENT);bubble.setPadding(0,0,0,0);}
        boolean overlayTime=false;
        if(r.media!=null&&!r.media.isEmpty()){
            boolean photos=r.media.size()<=10;
            for(Row part:r.media)if(part.photo==null||part.audio||part.sticker)photos=false;
            overlayTime=Aero.active()&&photos&&r.reactions==null;
            if(photos&&r.media.size()>1){
                int tile=Math.min(Skin.dp(ui,124),screen*34/100);
                LinearLayout line=null;
                for(int i=0;i<r.media.size();i++){
                    Row part=r.media.get(i);
                    if(i%2==0){
                        line=new LinearLayout(ui);
                        bubble.addView(line,new LinearLayout.LayoutParams(2*tile+4,tile+2));
                    }
                    ImageView photo=new ImageView(ui);photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    if(manualPictures()||ui.offlineMode)photo.setImageResource(android.R.drawable.ic_menu_gallery);
                    else Photos.show(ui,part.photo,photo,true);
                    boolean lastSingle=i%2==0&&i==r.media.size()-1;
                    LinearLayout.LayoutParams square=new LinearLayout.LayoutParams(lastSingle?2*tile+2:tile,tile);
                    square.setMargins(1,1,1,1);
                    if(Aero.active()){Aero.glass(photo,R.drawable.aero_photo);Skin.pad(photo,2,2);}
                    line.addView(photo,square);photo.setOnClickListener(tapped->showPhoto(part.photo));
                }
            }else for(Row part:r.media)renderMedia(bubble,part,screen,r,standaloneCircle);
        }
        if (r.reactions != null) {
            TextView reactions = Skin.text(ui, r.reactions, 12, messageInk);
            Emoji.set(reactions, r.reactions);
            reactions.setPadding(Skin.dp(ui, 2), Skin.dp(ui, 2), 0, 0);
            bubble.addView(reactions);
        }
        LinearLayout foot = new LinearLayout(ui);
        foot.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        boolean mediaTime=Aero.active()&&r.media!=null&&!r.media.isEmpty();
        foot.addView(Skin.text(ui,r.time,11,mediaTime?-1:detail));
        if (r.mine && r.ticks > 0) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Skin.dp(ui, 17), Skin.dp(ui, 10));
            tp.leftMargin = Skin.dp(ui, 3);
            foot.addView(new TickView(ui, r.ticks == 2), tp);
        }
        if(standaloneCircle||mediaTime){
            LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(-2,-2);footer.gravity=Gravity.RIGHT;footer.topMargin=overlayTime?-Skin.dp(ui,25):Skin.dp(ui,3);
            if(overlayTime){footer.bottomMargin=Skin.dp(ui,5);footer.rightMargin=Skin.dp(ui,5);}
            foot.setBackgroundDrawable(Flat.box(ui,mediaTime?0xaa001428:r.mine?Skin.OUT:Skin.CARD,12,0));Skin.pad(foot,3,7);bubble.addView(foot,footer);
        }else bubble.addView(foot, new LinearLayout.LayoutParams(-1, -2));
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
            if(ticks%3==0)drain();
            if (!ui.foreground) {
                if (ticks % 12 == 0) refreshList();     // в фоне реже: примерно раз в 48 секунд
            } else if (current != null) {
                refreshStatus(System.currentTimeMillis()<typingUntil);
                history(current, true);
                if (ticks % 3 == 0) refreshList();
            } else if (listRows != null && tab < 2 && ticks % 3 == 0) {
                refreshList();
            }
            poll.postDelayed(this, 4000);
        }
    };

    /** События от сервера: «печатает» (129) и новое сообщение (128) в открытом чате. */
    private final LinkedHashSet<String> seenCalls=new LinkedHashSet<>();
    static final class GroupInvite {
        final String session,vcp;
        final long caller;
        final long expires=android.os.SystemClock.elapsedRealtime()+90000;
        GroupInvite(String session,String vcp,long caller){this.session=session;this.vcp=vcp;this.caller=caller;}
        boolean valid(){return android.os.SystemClock.elapsedRealtime()<expires;}
    }
    private Button groupBanner;
    private Map<?,?> groupInfo;
    void updateGroupBanner(Map<?,?> updated){
        if(groupBanner==null||current==null||!current.get("id").equals(updated.get("id")))return;
        groupInfo=updated;
        updateGroupBanner();
    }
    private void updateGroupBanner(){
        if(groupBanner==null||current==null)return;
        Map<?,?> latest=groupInfo==null?current:groupInfo;
        int people=ChatExtras.list(ChatExtras.obj(latest.get("videoConversation")).get("previewParticipantIds")).size();
        boolean ringing=invite(ChatTools.number(current.get("id")))!=null;
        boolean offered=ringing||ChatExtras.hasCall(latest);
        groupBanner.setText(people>0||ringing?"Войти в звонок группы":"Открыть звонок группы");
        groupBanner.setVisibility(offered?View.VISIBLE:View.GONE);
    }
    private final Map<Long,GroupInvite> groupCalls=new HashMap<>();
    private final Runnable expireInvites=()->{
        Iterator<GroupInvite> it=groupCalls.values().iterator();
        while(it.hasNext())if(!it.next().valid())it.remove();
        updateGroupBanner();
    };
    void forgetInvite(String session){
        Iterator<GroupInvite> it=groupCalls.values().iterator();
        while(it.hasNext())if(it.next().session.equals(session))it.remove();
        updateGroupBanner();
    }
    GroupInvite invite(long id){
        GroupInvite entry=groupCalls.get(id);
        return entry!=null&&entry.valid()?entry:null;
    }
    private void incomingCall(String session,long caller,boolean video,String vcp,long chatId){
        if(closed || !polling || caller==me || caller==0 || session.isEmpty() || !seenCalls.add(session))return;
        if(seenCalls.size()>32)seenCalls.remove(seenCalls.iterator().next());
        if(chatId!=0&&CallSupport.available()&&!vcp.isEmpty()){
            for(Object item:chats){
                Map<?,?> group=ChatExtras.obj(item);
                if(ChatTools.number(group.get("id"))!=chatId||!"CHAT".equals(group.get("type")))continue;
                GroupInvite call=new GroupInvite(session,vcp,caller);
                groupCalls.put(chatId,call);
                updateGroupBanner();
                poll.postDelayed(expireInvites,90000);
                try{
                    Class.forName(CallSupport.engine()).getMethod("ringGroup",MainActivity.class,String.class,
                        String.class,long.class,String.class,boolean.class)
                        .invoke(null,ui,session,vcp,caller,title(group),muted(String.valueOf(chatId)));
                    return;
                }catch(Throwable ignored){break;}
            }
        }
        String id="";
        for(Object item:chats){
            Map<?,?> c=ChatExtras.obj(item);
            if(peer(c)==caller){id=String.valueOf(c.get("id"));break;}
        }
        String label=android.os.Build.VERSION.SDK_INT<11?"На Android 2.3 звонки пока не работают":video?"Входящий видеозвонок":"Входящий звонок";
        String name=person(caller);
        boolean silent=muted(id);
        if(android.os.Build.VERSION.SDK_INT>=11 && (CallSupport.available()||(!video&&CallSupport.legacy(ui))) && !vcp.isEmpty() && (ui.foreground||ui.notifyOn())){
            try{
                Class.forName(CallSupport.engine()).getMethod("ring",MainActivity.class,String.class,
                    String.class,long.class,String.class,boolean.class,boolean.class)
                    .invoke(null,ui,session,vcp,caller,name,video,silent);
                return;
            }catch(ClassNotFoundException legacy){}catch(Exception invalid){}
        }
        if(ui.foreground){
            if(!silent)banner(name,label+" · ответьте в MAX");
        } else if(ui.notifyOn())ui.notifyMessage(name,label+" · ответьте в MAX",id,me,silent);
    }

    private void updatePresence(long id,Map<?,?> presence){if(id<=0)return;if(ChatTools.number(presence.get("status"))==1||Boolean.TRUE.equals(presence.get("online")))onlineUntil.put(id,System.currentTimeMillis()+90000);else onlineUntil.remove(id);}
    private boolean isOnline(long id){Long expires=onlineUntil.get(id);return expires!=null&&expires>System.currentTimeMillis();}
    private final MaxPacket.PushListener pushListener = new MaxPacket.PushListener() {
        public void onPush(int opcode, Map<?, ?> payload) {
            if(opcode==132){updatePresence(ChatTools.number(payload.get("userId")),ChatExtras.obj(payload.get("presence")));return;}
            if(opcode==135){
                Map<?,?> updated=ChatExtras.obj(payload.get("chat"));
                poll.post(()->{if(!closed)updateGroupBanner(updated);});
            }
            if(opcode==137){
                String session=ChatExtras.str(payload.get(payload.get("conversationId")==null?"vcId":"conversationId"));
                long caller=ChatTools.number(payload.get(payload.get("callerId")==null?"suid":"callerId"));
                boolean video="VIDEO".equals(payload.get("type")) || Boolean.TRUE.equals(payload.get("iv"));
                poll.post(()->incomingCall(session,caller,video,ChatExtras.str(payload.get("vcp")),ChatTools.number(payload.get("chatId"))));
                return;
            }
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
        boolean typing=System.currentTimeMillis()<typingUntil;
        topTitle.setText(typing&&topStatus==null?"печатает…":topTitleText);
        refreshStatus(typing);
    }
    private void refreshStatus(boolean typing){
        if(topStatus==null||current==null)return;
        long other=peer(current);
        boolean online=other>0&&isOnline(other);
        presenceDot.setVisibility(online?View.VISIBLE:View.GONE);
        String status=typing?"печатает…":online?"в сети":num(current.get("id"))==0?"Личные заметки":
                "CHANNEL".equals(current.get("type"))?"Канал":other==0?"Группа":"";
        if(!status.equals(topStatus.getText().toString()))topStatus.setText(status);
        topStatus.setVisibility(status.length()>0?View.VISIBLE:View.GONE);
    }
    private void chatHeader(LinearLayout bar,Map<?,?> chat){
        boolean glass=Aero.active();
        Button back=(Button)bar.getChildAt(0),more=(Button)bar.getChildAt(2);
        bar.removeView(topTitle);
        if(glass){
            Aero.icon(back,"chevron-left","Назад",R.drawable.aero_lens);
            Aero.icon(more,"ellipsis","Меню",R.drawable.aero_lens);
        }else{
            Flat.actionIcon(back,"chevron-left","Назад",false,false,Skin.INK);
            back.setLayoutParams(new LinearLayout.LayoutParams(Skin.dp(ui,28),Skin.dp(ui,44)));
        }
        Skin.pad(bar,4,glass?4:0);
        FrameLayout avatar=new FrameLayout(ui);
        if(glass){Aero.glass(avatar,R.drawable.aero_avatar);Skin.pad(avatar,3,3);}
        String url=avatarOf(chat);
        if(url!=null&&!ui.offlineMode){
            ImageView image=new ImageView(ui);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.addView(image,new FrameLayout.LayoutParams(-1,-1));Photos.avatar(ui,url,image);
        }else{
            String name=title(chat);
            TextView initial=Skin.text(ui,name.length()==0?"?":name.substring(0,1),17,-1);
            initial.setGravity(Gravity.CENTER);initial.setBackgroundDrawable(Flat.box(ui,0xff2376ad,glass?7:2,0));
            if(num(chat.get("id"))==0){initial.setText("");initial.setCompoundDrawables(Lucide.icon(ui,"bookmark",-1,20),null,null,null);initial.setPadding(Skin.dp(ui,glass?6:9),0,0,0);}
            avatar.addView(initial,new FrameLayout.LayoutParams(-1,-1));
        }
        presenceDot=new View(ui);presenceDot.setBackgroundDrawable(Flat.box(ui,0xff4ade80,6,Skin.BAR));
        avatar.addView(presenceDot,new FrameLayout.LayoutParams(Skin.dp(ui,10),Skin.dp(ui,10),Gravity.RIGHT|Gravity.BOTTOM));
        avatar.setOnClickListener(v->chatProfile(chat));
        bar.addView(avatar,1,new LinearLayout.LayoutParams(Skin.dp(ui,38),Skin.dp(ui,38)));
        LinearLayout caption=new LinearLayout(ui);caption.setOrientation(1);Skin.pad(caption,0,6);
        topTitle.setTextSize(16);topTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caption.addView(topTitle,new LinearLayout.LayoutParams(-1,-2));
        topStatus=Skin.text(ui,"",12,glass?Aero.ink(Skin.BAR,Skin.dark):Skin.dark?Skin.accent:0xff007ca6);
        topStatus.setSingleLine(true);topStatus.setGravity(glass?Gravity.CENTER:Gravity.LEFT);
        caption.addView(topStatus);caption.setOnClickListener(v->chatProfile(chat));
        bar.addView(caption,2,new LinearLayout.LayoutParams(0,-2,1));
        if(glass&&num(chat.get("id"))!=0){
            Button call=new Button(ui);Aero.icon(call,"handset","Звонки MAX",R.drawable.aero_lens);
            call.setOnClickListener(v->extras.callMenu());bar.addView(call,3);
        }
        refreshStatus(false);
    }

    void startPolling() {
        MaxPacket.push = pushListener;
        if (polling || ui.offlineMode) return;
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
                    if (closed || ui.offlineMode || page == null || page.isEmpty()) return;
                    Set<Long> ids = new HashSet<>();
                    final Set<Object> received = new HashSet<Object>();
                    for (Object o : page) {
                        received.add(((Map<?,?>)o).get("id"));
                        long other = peer((Map<?, ?>) o);
                        if (other != 0) ids.add(other);
                    }
                    loadNames(ids);
                    snapshot(page);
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
                            offline=false;
                            if(current!=null)for(Object item:fresh)if(current.get("id").equals(ChatExtras.obj(item).get("id"))){
                                updatePin(ChatExtras.obj(item));updateGroupBanner(ChatExtras.obj(item));break;
                            }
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
        return participantRead(source);
    }

    private long participantRead(Map<?,?> source){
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
            boolean muted=muted(id);
            if(!ui.foreground){if(!muted||pins.getBoolean("banner"+id,false))ui.notifyMessage(title(c),text.isEmpty()?"Новое сообщение":text,id,me,muted); }
            else if(!muted||pins.getBoolean("banner"+id,false)){banner(title(c),text.isEmpty()?"Новое сообщение":text);return;}
        }
    }

    private void banner(String who, String text) {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
        Skin.pad(box, 6, 12);
        TextView a = Skin.text(ui, who, 13, 0xffffffff);
        a.setTypeface(Typeface.DEFAULT_BOLD);
        a.setSingleLine(true);
        a.setShadowLayer(1, 0, 1, 0xff2c6a14);
        TextView b = Skin.text(ui, text, 13, Skin.modern?-1:Skin.metro||Skin.dark?Skin.INK:0xff1d3a12);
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
          list.setBackgroundColor(Skin.material || Skin.metro || Skin.modern || Skin.dark ? Skin.BG : 0xffffffff);
        return list;
    }

    private static final String[] TABS = {"Чаты", "Контакты", "Профиль", "Настройки"};

    boolean canSwipe(){return current==null && !closed;}
    private Metro.Bar commands;
    private LinearLayout searchTools;
    private int pivotIndex;
    private void pivotTo(int i){
        if(i<0||i>4)return;
        unreadOnly=i==1;archive=false;
        showMain(i<2?0:i-1);
    }
    void swipeTab(int step){
        if(Skin.metro){if(canSwipe())pivotTo(pivotIndex+step);return;}
        int next=tab+step;
        if(canSwipe() && next>=0 && next<TABS.length)showMain(next);
    }
    void showMain(final int tab) {
        boolean returning = current != null;
        int previousTab = this.tab;
        admin = null;
        current = null;topTitle=topStatus=null;presenceDot=null;
        if(extras!=null)extras.stopGPS();
        extras=null;groupBanner=null;groupInfo=null;
        outbox=pinnedBar=null;
        messages = null;
        loaded = Collections.emptyList();
        older = null;
        this.tab = tab;
        if (tab >= 2) listRows = null;
        LinearLayout root = Aero.active()?(LinearLayout)ui.getLayoutInflater().inflate(R.layout.aero_chats,null):new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);
        if(Aero.active())Aero.glass(root,R.drawable.aero_screen);
        else if(Flat.holo())root.setBackgroundResource(Skin.dark?R.drawable.holo_screen:R.drawable.holo_screen_light);
        else root.setBackgroundColor(Skin.BG);
        commands=null;searchTools=null;
        if(Skin.metro){
            int before=pivotIndex;
            pivotIndex=tab==0?(unreadOnly?1:0):tab+1;
            listTitle=Metro.heading(ui,TABS[tab].toLowerCase(new Locale("ru")),32);
            root.addView(listTitle);
            root.addView(Metro.pivot(ui,pivotIndex,before,this::pivotTo));
            View content=tab<2?chatList(tab==1):tab==2?profile():settings();
            root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
            Button find=Metro.action(ui,()->{
                if(searchTools==null)return;
                boolean display=searchTools.getVisibility()!=View.VISIBLE;
                searchTools.setVisibility(display?View.VISIBLE:View.GONE);
                EditText q=(EditText)searchTools.getChildAt(0);
                if(display){q.requestFocus();((android.view.inputmethod.InputMethodManager)ui.getSystemService("input_method")).showSoftInput(q,0);}
                else q.setText("");
            });
            commands=new Metro.Bar(ui,tab<2?new Button[]{find,Metro.action(ui,this::newChatMenu)}:new Button[]{Metro.action(ui,()->pivotTo(0))},
                tab<2?new String[]{"поиск","создать"}:new String[]{"чаты"},tab<2?"s+":"h",
                new String[]{"профиль","настройки"},n->pivotTo(3+n));
            root.addView(commands);ui.showChatsView(root);
            if(returning)Motion.screen(root,ui.motion(),-1,true);
            else if(before!=pivotIndex)Motion.screen(content,ui.motion(),before<pivotIndex?1:-1,false);
            return;
        }
        LinearLayout bar = Skin.bar(ui, "OldMax", Skin.modern&&!Flat.holo()?"≡":null, v->drawer(), tab < 2 ? "+" : null,
                new View.OnClickListener() {
                    public void onClick(View v) { newChatMenu(); }
                });
        listTitle = (TextView) bar.getChildAt(1);
        if(Skin.modern&&Flat.holo()){bar.getChildAt(0).setOnClickListener(v->drawer());bar.getChildAt(0).setContentDescription("Меню");}
        if(Skin.metro && tab>0)listTitle.setText(TABS[tab].toLowerCase(new Locale("ru")));
        if(Aero.active())((FrameLayout)root.findViewById(R.id.aero_header_slot)).addView(bar);else root.addView(bar);
        LinearLayout tabs = new LinearLayout(ui);
        if(!Flat.holo())Skin.pad(tabs, 4, 4);
        if(Aero.active())Aero.glass(tabs,R.drawable.aero_card);
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            Button b = Skin.button(ui, TABS[i], i == tab ? Skin.GREEN : Skin.GLASS,
                    i == tab ? 0xff3f8a2a : 0xff5b8fc4, 11);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showMain(n); }
            });
            LinearLayout.LayoutParams tabSize = new LinearLayout.LayoutParams(0,-2,1);
            if(Skin.metro){
                b.setText(TABS[i].toLowerCase(new Locale("ru")));
                b.setTextColor(i==tab?Skin.INK:Skin.FADED);
                b.setTextSize(ui.getResources().getDisplayMetrics().widthPixels>=Skin.dp(ui,400)?16:12);
                b.setBackgroundColor(Skin.BG);
                b.setPadding(0,0,0,Skin.dp(ui,3));
                if(i==tab){
                    android.graphics.drawable.LayerDrawable line=new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{Skin.flat(Skin.accent),Skin.flat(Skin.BG)});
                    line.setLayerInset(1,0,0,0,Skin.dp(ui,2));b.setBackgroundDrawable(line);
                }
            }else if(Flat.holo()){
                Flat.holoTab(b,i==tab,false,i>0);
            }else if(Skin.modern){
                b.setTextColor(i==tab?Skin.accent:Skin.FADED);
                b.setBackgroundDrawable(Flat.tab(ui,i==tab));
                b.setPadding(0,0,0,Skin.dp(ui,2));
            }else if (Skin.material) {
                b.setPadding(1,0,1,0);
                tabSize.setMargins(1,0,1,0);
            }
            if(Aero.active()){Aero.button(b,i==tab);b.setTextSize(11);b.setPadding(1,0,1,0);tabSize.setMargins(1,0,1,0);}
            tabs.addView(b,tabSize);
        }
        View content=tab<2?chatList(tab==1):tab==2?profile():settings();
        if(Aero.active()){
            ((FrameLayout)root.findViewById(R.id.aero_tabs_slot)).addView(tabs);
            ((FrameLayout)root.findViewById(R.id.aero_player_slot)).addView(VoicePlay.mini(ui));
            ((FrameLayout)root.findViewById(R.id.aero_content_slot)).addView(content,new FrameLayout.LayoutParams(-1,-1));
        }else{root.addView(tabs);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));root.addView(VoicePlay.mini(ui),2);}
        ui.showChatsView(root);
        if (returning) Motion.screen(root,ui.motion(),-1,true);
        else if (previousTab != tab) {
            Motion.screen(root.getChildAt(3),ui.motion(),tab > previousTab ? 1 : -1,false);
            Motion.tab(tabs.getChildAt(tab),ui.motion());
        }
    }

    private void drawer(){
        android.app.Dialog dialog=new android.app.Dialog(ui);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);LinearLayout box=new LinearLayout(ui);box.setOrientation(1);box.setBackgroundColor(Skin.BG);Skin.pad(box,12,12);
        LinearLayout header=new LinearLayout(ui);header.setOrientation(1);header.setBackgroundColor(Skin.CARD);Skin.pad(header,10,12);ImageView avatar=new AvatarImage(ui);if(myAvatar!=null)Photos.avatar(ui,myAvatar,avatar);header.addView(avatar,new LinearLayout.LayoutParams(Skin.dp(ui,64),Skin.dp(ui,64)));header.addView(Skin.text(ui,myName,17,Skin.INK));header.addView(Skin.text(ui,myPhone,13,Skin.FADED));box.addView(header);
        String[] labels={"Чаты","Избранное","Контакты","Архив","Настройки","Светлая / тёмная тема"};for(int i=0;i<labels.length;i++){final int index=i;Button item=Skin.button(ui,labels[i],Skin.GLASS,0,14);if(Skin.modern)Flat.setting(item,false);box.addView(item);item.setOnClickListener(v->{dialog.dismiss();switch(index){case 0:folder=0;archive=false;unreadOnly=false;showMain(0);break;case 1:openSaved();break;case 2:showMain(1);break;case 3:archive=true;folder=0;unreadOnly=false;showMain(0);break;case 4:showMain(3);break;case 5:ui.getSharedPreferences("appearance",0).edit().putBoolean("dark"+Skin.style,!Skin.dark).apply();Micro.prefs(ui).edit().putBoolean("autoNight",false).apply();Skin.load(ui);showMain(tab);break;}});}
        dialog.setContentView(box);Window window=dialog.getWindow();window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));window.setGravity(Gravity.LEFT|Gravity.TOP);Motion.drawer(dialog,ui.motion());dialog.show();window.setLayout(Math.min(Skin.dp(ui,280),ui.getResources().getDisplayMetrics().widthPixels*4/5),-1);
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
                if(!contactsOnly && folder>=1 && folder<=3 && !type.equals(types[folder-1]))continue;
                if(!contactsOnly && pins.getBoolean("archive"+chat.get("id"),false)!=archive)continue;
                boolean pinned = !contactsOnly && pins.getBoolean(String.valueOf(chat.get("id")), false);
                boolean match = pinned ? t == -1 : t >= 0 && (type.equals(types[t])
                        || (t == 0 && !type.equals("CHAT") && !type.equals("CHANNEL")));
                if (!match) continue;
                Object n = chat.get("newMessages");
                int unread = n instanceof Number ? ((Number) n).intValue() : ChatTools.unread(chat);
                if(pins.getBoolean("unread"+chat.get("id"),false))unread=Math.max(1,unread);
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
                String draft=ui.getSharedPreferences("drafts",0).getString(String.valueOf(chat.get("id")),"");
                if(!contactsOnly&&!draft.trim().isEmpty())r.text="Черновик: "+draft;
                if (!contactsOnly) {
                    r.time = listTime(chat);
                    if(Skin.metro && chat.get("lastMessage") instanceof Map){
                        Map<?,?> msg=(Map<?,?>)chat.get("lastMessage");
                        if(msg.get("sender")!=null && msg.get("time")!=null && num(msg.get("sender"))==me)
                            r.time=(participantRead(chat)>=num(msg.get("time"))?"✓✓ ":"✓ ")+r.time;
                    }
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
        if(Skin.metro && !contactsOnly)listTitle.setText(archive?"архив":offline?"чаты · офлайн":"чаты");
        else if (!contactsOnly) listTitle.setText((archive?"Архив":offline?"Офлайн":"OldMax")+(total>0?" ("+total+")":""));
        if (rows.isEmpty()) {
            Row empty = new Row();
            empty.kind = 3;
            empty.name = !q.isEmpty() ? "Ничего не найдено" :
                    !contactsOnly && unreadOnly ? "Всё прочитано" : "Список пуст";
            rows.add(empty);
        }
    }

    void storyPicked(Uri uri,boolean video){new Stories(ui,this).picked(uri,video);}
    private String wallpaperKey(Map<?,?> chat){return me+"_"+chat.get("id");}
    void wallpaperPicked(Uri uri){String key=ChatWallpaper.prefs(ui).getString("pending","");ChatWallpaper.prefs(ui).edit().remove("pending").apply();Map<?,?> chat=current;if(!key.startsWith(me+"_")||uri==null)return;ChatWallpaper.picked(ui,key,uri,()->{if(current==chat&&chat!=null&&key.equals(wallpaperKey(chat)))showChat(chat);});}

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
        Stories stories=new Stories(ui,this);View storyStrip=(!contactsOnly&&!archive)?stories.strip():null;
        if(storyStrip!=null)box.addView(storyStrip);
        if(!contactsOnly){
            HorizontalScrollView folders=new HorizontalScrollView(ui);folders.setHorizontalScrollBarEnabled(false);folders.setPadding(0,0,Skin.dp(ui,14),0);folders.setClipToPadding(false);LinearLayout tabs=new LinearLayout(ui);
            String[] labels={"Все","Личные","Группы","Каналы","Непрочитанные","Архив","★"};
            for(int i=0;i<labels.length;i++){final int index=i;Button item=Skin.button(ui,labels[i],Skin.GLASS,0,12);item.setTextColor((archive&&i==5||!archive&&folder==i)?Skin.accent:Skin.FADED);if(Flat.holo())Flat.holoTab(item,archive&&i==5||!archive&&folder==i,true,false);else if(Skin.modern)item.setBackgroundDrawable(Flat.tab(ui,archive&&i==5||!archive&&folder==i));if(Skin.style==4)Skin.pad(item,5,10);if(Aero.active()){Aero.button(item,archive&&i==5||!archive&&folder==i);Skin.pad(item,5,8);}tabs.addView(item);item.setOnClickListener(v->{if(index==6){openSaved();return;}archive=index==5;folder=archive?0:index;unreadOnly=index==4;showMain(0);});}
            folders.addView(tabs);box.addView(folders);
        }
        final EditText search = new EditText(ui);
        search.setSingleLine(true);
        search.setHint("Имя или номер");
        if(Skin.metro||Skin.modern||Aero.active())search.setHintTextColor(Skin.FADED);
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
        if(Aero.active())Aero.glass(search,R.drawable.aero_search);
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
        if(Flat.holo()){
            list.setBackgroundColor(0);list.setDivider(new android.graphics.drawable.ColorDrawable(Skin.LINE));
            list.setDividerHeight(Skin.dp(ui,1));list.setSelector(R.drawable.holo_press);
        }
        list.setAdapter(adapter);
        if(!contactsOnly){
            listTitle.setOnClickListener(v->{list.smoothScrollToPosition(0);});
            list.setOnTouchListener(new View.OnTouchListener(){float x,y;boolean top;int position;
                public boolean onTouch(View v,MotionEvent event){int action=event.getAction();if(action==MotionEvent.ACTION_DOWN){x=event.getX();y=event.getY();top=list.getFirstVisiblePosition()==0;position=list.pointToPosition((int)x,(int)y);}
                    if(action==MotionEvent.ACTION_UP){float dx=event.getX()-x,dy=event.getY()-y;
                        if(top&&storyStrip!=null&&Math.abs(dx)<Skin.dp(ui,40)&&Math.abs(dy)>Skin.dp(ui,85)){View strip=((LinearLayout)storyStrip).getChildAt(1);if(dy>0&&strip.getVisibility()!=View.VISIBLE||dy<0&&strip.getVisibility()==View.VISIBLE){MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);list.onTouchEvent(cancel);cancel.recycle();stories.toggleStrip(storyStrip);return true;}}
                        if(dx<-Skin.dp(ui,105)&&Math.abs(dy)<Skin.dp(ui,35)&&position>=0&&position<rows.size()&&rows.get(position).chat!=null){String id=String.valueOf(rows.get(position).chat.get("id"));MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);list.onTouchEvent(cancel);cancel.recycle();pins.edit().putBoolean("archive"+id,!archive).apply();fillRows(rows,false,query);adapter.notifyDataSetChanged();return true;}
                    }return false;
                }});
        }
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                final Map<?,?> target=rows.get(i).chat;
                if(target==null)return;
                if(Skin.metro && ui.motion()!=0)Metro.exit(list,()->showChat(target));
                else showChat(target);
            }
        });
        LinearLayout tools = new LinearLayout(ui);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        if(Flat.holo()||Aero.active())Skin.pad(tools,4,8);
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
            if(!Skin.metro&&!Skin.modern&&!Aero.active())tools.addView(filter);
            list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
                public boolean onItemLongClick(AdapterView<?> a, View v, int i, long id) {
                    final Row row = rows.get(i);
                    if (row.chat == null) return false;
                    final String key = String.valueOf(row.chat.get("id"));
                    final boolean pinned = pins.getBoolean(key, false);
                    Skin.dialog(ui).setTitle(row.name)
                        .setItems(new String[]{pinned ? "Открепить" : "Закрепить",
                            archive?"Вернуть из архива":"В архив","Уведомления",pins.getBoolean("unread"+key,false)?"Убрать отметку":"Пометить непрочитанным","Предпросмотр","Экспорт переписки"},
                            new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d, int index) {
                                    if(index==0)pinChat(key,!pinned);
                                    else if(index==1)pins.edit().putBoolean("archive"+key,!archive).apply();
                                    else if(index==2)toggleSound(key);
                                    else if(index==3)pins.edit().putBoolean("unread"+key,!pins.getBoolean("unread"+key,false)).apply();
                                    else if(index==4)peek(row.chat,false);else peek(row.chat,true);
                                    fillRows(rows, false, query);
                                    adapter.notifyDataSetChanged();
                                    if (!pinned) list.setSelection(0);
                                }
                            }).show();
                    return true;
                }
            });
        }
        if(Skin.metro){
            searchTools=tools;tools.setVisibility(View.GONE);
            search.setTextColor(Skin.INK);search.setBackgroundDrawable(Skin.field(ui));Skin.pad(search,6,8);
        }
        box.addView(tools);
        if(Skin.modern&&!Flat.holo()&&!contactsOnly){
            FrameLayout frame=new FrameLayout(ui);frame.addView(list,new FrameLayout.LayoutParams(-1,-1));
            Button compose=Skin.button(ui,"",Skin.GREEN,0,15);Flat.composerIcon(compose,'n',"Новый чат");compose.setOnClickListener(v->newChatMenu());
            FrameLayout.LayoutParams fab=new FrameLayout.LayoutParams(Skin.dp(ui,54),Skin.dp(ui,54),Gravity.BOTTOM|Gravity.RIGHT);fab.setMargins(0,0,Skin.dp(ui,12),Skin.dp(ui,12));frame.addView(compose,fab);box.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        }else box.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        return box;
    }

    private void newChatMenu() {
        ArrayList<String> items=new ArrayList<>(Arrays.asList("Найти по номеру","Создать группу","Создать канал","Открыть приглашение",archive?"Все чаты":"Архив","Очередь отправки"));
        if(CallSupport.available())items.add("Войти в звонок по ссылке");
        Skin.dialog(ui).setTitle("Новый чат")
            .setItems(items.toArray(new String[0]),
            new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d,int index) { if(index==4){archive=!archive;unreadOnly=false;showMain(0);}else if(index==5)queueMenu();else if(index==6)ChatExtras.promptConference(ui);else newChatDialog(index); }
            }).show();
    }

    private void newChatDialog(final int action) {newChatDialog(action,null);}
    private void newChatDialog(final int action,final Map<?,?> with) {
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
                : with==null?"Сначала только вы. Других участников можно пригласить по ссылке."
                : "В группу будете добавлены вы и "+title(with)+".",12,Skin.INK));
        final android.app.AlertDialog dialog = Skin.dialog(ui)
                .setTitle(invite ? "Приглашение" : phone ? "Поиск по номеру" : action == 1 ? "Новая группа" : "Новый канал")
                .setView(form).setPositiveButton(invite ? "Открыть" : phone ? "Найти" : "Создать",null)
                .setNegativeButton("Отмена",null).create();
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final String value = field.getText().toString().trim();
                if (invite) {
                    String conference=ChatExtras.normalizeConference(value);
                    if(conference!=null){dialog.dismiss();ChatExtras.enter(ui,conference,"Конференция MAX");return;}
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
                else createChat(value,action == 2,with==null?0:peer(with));
            }
        });
    }

    private void createChat(final String title, final boolean channel,final long member) {
        final android.app.ProgressDialog progress = android.app.ProgressDialog.show(ui,
                title,channel ? "Создаю канал…" : "Создаю группу…",true,false);
        new Thread(new Runnable() {
            public void run() {
                Map<?,?> created = null;
                String problem = "Нет подтверждения от MAX. Проверьте список чатов перед повтором.";
                try {
                    Map<String,Object> control = map("_type","CONTROL","event","new",
                            "chatType",channel ? "CHANNEL" : "CHAT","title",title,
                            "userIds",member>0?Collections.singletonList(member):new ArrayList<Long>());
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
                            Skin.dialog(ui).setMessage(error).setPositiveButton("ОК",null).show();
                            refreshList();
                            return;
                        }
                        openMemberChat(chat);
                        if(member<=0)showInvite(chat);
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
                            Skin.dialog(ui).setTitle("Приглашение")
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
                        Skin.dialog(ui).setTitle(title(chat))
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
                        android.app.AlertDialog.Builder popup = Skin.dialog(ui)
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
                        android.app.AlertDialog.Builder result = Skin.dialog(ui)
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
            ImageView av = Skin.modern&&!Flat.holo()?new AvatarImage(ui):new ImageView(ui);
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
        return Micro.lowMemory(ui)||ui.getSharedPreferences("appearance",0).getBoolean("manualPictures",false);
    }

    private void section(LinearLayout box,int index,String name){TextView header=Skin.text(ui,name,12,Skin.accent);header.setTypeface(Typeface.DEFAULT_BOLD);header.setBackgroundDrawable(Flat.header(ui));Skin.pad(header,7,12);box.addView(header,Math.max(0,index));}
    private View settings() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(box, 12, 12);
        final Button anim = Skin.button(ui, "Анимации: " + Motion.LABELS[ui.motion()],
                Skin.GLASS, 0xff5b8fc4, 14);
        anim.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Skin.dialog(ui).setTitle("Анимации")
                    .setSingleChoiceItems(new String[]{"Выключены","Лёгкие · слабый телефон","Плавные · обычный телефон"},
                        ui.motion(),new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d,int index) {
                                ui.setMotion(index);
                                anim.setText("Анимации: " + Motion.LABELS[index]);
                                showMain(3);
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
        colors.setOnClickListener(v->ThemeEditor.open(ui,()->showMain(3)));
        final android.content.SharedPreferences appearance = ui.getSharedPreferences("appearance",0);
        Micro.looks(ui,box,()->showMain(3));
        if(Skin.metro){
            Button theme=Skin.button(ui,Skin.light?"Тема: светлая":"Тема: тёмная",Skin.GLASS,0,14);
            theme.setOnClickListener(v->{Micro.prefs(ui).edit().putBoolean("autoNight",false).apply();appearance.edit().putBoolean("metroLight",!Skin.light).apply();Skin.load(ui);showMain(3);});
            box.addView(theme,1);
        }
        box.addView(colors);
        final Button manual = Skin.button(ui,manualPictures() ? "Фото: по нажатию" : "Фото: автоматически",
                Skin.GLASS,0xff5b8fc4,14);
        manual.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                appearance.edit().putBoolean("manualPictures",!manualPictures()).apply();
                manual.setText(manualPictures() ? "Фото: по нажатию" : "Фото: автоматически");
            }
        });
        Button mode=Skin.button(ui,ui.offlineMode?"Вернуться в сеть":"Офлайн-режим",Skin.GLASS,0xff5b8fc4,14);
        mode.setOnClickListener(v->{
            if(ui.offlineMode){toggleOffline(false);return;}
            Skin.dialog(ui).setTitle("Офлайн-режим").setMessage("Уведомления и загрузки остановятся. Текст из очереди уйдёт после возврата в сеть.")
                .setPositiveButton("Включить",(d,i)->toggleOffline(true)).setNegativeButton("Отмена",null).show();
        });
        box.addView(mode,0);
        box.addView(manual);
        String[] shift={"На час раньше","Как на телефоне","На час позже"};
        Button clock=Skin.button(ui,"Время сообщений · "+DisplayTime.format("HH:mm").format(new Date()),Skin.GLASS,0,14);
        clock.setOnClickListener(v->Skin.dialog(ui).setTitle("Время сообщений")
            .setSingleChoiceItems(shift,DisplayTime.offset+1,(d,i)->{
                DisplayTime.offset=i-1;
                appearance.edit().putInt("displayOffset",i-1).apply();
                d.dismiss();showMain(3);
            }).setNegativeButton("Отмена",null).show());
        box.addView(clock);
        box.addView(anim);
        Button snow=Skin.button(ui,"Снег: "+(ui.snowEnabled()?"вкл":"выкл"),Skin.GLASS,0,14);
        snow.setOnClickListener(v->{
            boolean on=!ui.snowEnabled();
            ui.getSharedPreferences("appearance",0).edit().putBoolean("snow",on).apply();
            snow.setText("Снег: "+(on?"вкл":"выкл"));
            ui.updateSnow();
        });
        box.addView(snow);
        final Button notes = Skin.button(ui, "Уведомления: " + (ui.notifyOn() ? "вкл" : "выкл"),
                Skin.GLASS, 0xff5b8fc4, 14);
        notes.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ui.setNotify(!ui.notifyOn());
                notes.setText("Уведомления: " + (ui.notifyOn() ? "вкл" : "выкл"));
            }
        });
        box.addView(notes);
        {
            final Button full=Skin.button(ui,"",Skin.GLASS,0xff5b8fc4,14);
            String key="expanded";
            String label=android.os.Build.VERSION.SDK_INT>=16?"Развёрнутый текст: ":"Развёрнутый текст · 2 строки: ";
            full.setText(label+(appearance.getBoolean(key,false)?"вкл":"выкл"));
            full.setOnClickListener(v->{
                boolean on=!appearance.getBoolean(key,false);
                appearance.edit().putBoolean(key,on).apply();
                full.setText(label+(on?"вкл":"выкл"));
            });
            box.addView(full);
        }
        box.addView(Skin.text(ui, "В фоне приложение проверяет сообщения примерно раз в минуту. "
                + "Это расходует заряд, поэтому по умолчанию выключено.", 11, Skin.FADED));
        box.addView(cache);
        Button erase=Skin.button(ui,"Очистить офлайн-историю",Skin.GLASS,0xff5b8fc4,14);
        erase.setOnClickListener(v->Skin.dialog(ui).setMessage("Удалить сохранённые копии чатов? Очередь останется.")
            .setPositiveButton("Удалить",(d,i)->{store.clear();toast("История очищена");}).setNegativeButton("Отмена",null).show());
        box.addView(erase);
        box.addView(out);
        if (Skin.material || Skin.metro) for (int i = 0; i < box.getChildCount(); i++) {
            View child = box.getChildAt(i);
            if (child instanceof Button) {
                if(Skin.metro){
                    Button item=(Button)child;
                    item.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
                    item.setSingleLine(false);
                    item.setMaxLines(2);
                    item.setMinHeight(Skin.dp(ui,40));
                    item.setBackgroundDrawable(Skin.glossy(ui,new int[]{Skin.tonal,Skin.tonal},0,0));
                    item.setTextSize(15);
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
                p.bottomMargin = Skin.dp(ui,5);
                child.setLayoutParams(p);
            }
        }

        Button tips=Skin.button(ui,"Жесты и быстрые действия",Skin.GLASS,0xff5b8fc4,14);
        tips.setOnClickListener(v->Skin.dialog(ui).setTitle("Быстрые действия")
            .setMessage("Смахните сообщение вправо для ответа.\n\nУдерживайте «Отпр.» для тихой отправки текста, «+» для смайликов, стикер для набора.\n\nВ Windows 10 Mobile листайте вкладки вбок."
                +"\n\nДля копирования фрагмента откройте меню сообщения и выберите «Выделить текст».")
            .setPositiveButton("Понятно",null).show());
        box.addView(tips,new LinearLayout.LayoutParams(-1,-2));
        {
            LinearLayout grouped=(LinearLayout)ui.getLayoutInflater().inflate(R.layout.aero_settings,null);
            LinearLayout looks=(LinearLayout)grouped.findViewById(R.id.aero_appearance),media=(LinearLayout)grouped.findViewById(R.id.aero_media),network=(LinearLayout)grouped.findViewById(R.id.aero_network),memory=(LinearLayout)grouped.findViewById(R.id.aero_memory);
            LinearLayout[] groups={looks,media,network,memory};String[] headers={"Внешний вид","Чаты и медиа","Сеть и уведомления","Память и аккаунт"};
            for(int i=0;i<groups.length;i++)Aero.group(ui,groups[i],headers[i]);
            LinearLayout[] cards=new LinearLayout[4];for(int i=0;i<4;i++){cards[i]=new LinearLayout(ui);cards[i].setOrientation(1);if(Aero.active())Aero.glass(cards[i],R.drawable.aero_card);else if(!Flat.holo())cards[i].setBackgroundDrawable(Flat.box(ui,Skin.CARD,Flat.holo()||Skin.metro?2:12,Skin.LINE));groups[i].addView(cards[i]);}
            while(box.getChildCount()>0){View child=box.getChildAt(0);box.removeViewAt(0);if(child.getVisibility()==View.GONE)continue;if(child==cache||child==erase||child==out){
                    if(Aero.active())Aero.press(child,child==out?R.drawable.aero_red:R.drawable.aero_blue);
                    ((Button)child).setTextColor(child==out?-1:Skin.INK);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=Skin.dp(ui,6);memory.addView(child,lp);continue;}
                if(child instanceof Button){String name=((Button)child).getText().toString();int group=child==mode||child==notes||name.startsWith("Развёрнутый")?2:child==manual||child==clock||child==tips?1:0;Aero.row(cards[group],(Button)child);}else{Skin.pad(child,6,8);network.addView(child);}}
            if(Flat.holo())grouped.setPadding(0,0,0,0);
            grouped.setBackgroundColor(0);box.addView(grouped);box.setPadding(0,0,0,0);
        }
        TextView thanks = Skin.text(ui, "Благодарности", 16, Skin.INK);
        thanks.setTypeface(Typeface.DEFAULT_BOLD);
        Skin.pad(thanks, 14, 12);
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
        Skin.pad(credits,0,12);credits.setLinkTextColor(Skin.BLUE);
        android.text.util.Linkify.addLinks(credits, android.text.util.Linkify.WEB_URLS);
        box.addView(credits);

        // плашка с каналом автора
        LinearLayout author = new LinearLayout(ui);
        author.setOrientation(LinearLayout.VERTICAL);
        author.setBackgroundDrawable(Skin.glossy(ui, Skin.GREEN, 10, 0xff3f8a2a));
        Skin.pad(author, 8, 12);
        TextView authorTitle = Skin.text(ui, "Автор проекта", 12, 0xffffffff);
        if (!Skin.material) authorTitle.setShadowLayer(1, 0, 1, 0xff2c6a14);
        TextView authorLink = Skin.text(ui, "Telegram-канал: vibecoderzhirniy", 15, 0xffffffff);
        authorLink.setTypeface(Typeface.DEFAULT_BOLD);
        if (!Skin.material) authorLink.setShadowLayer(1, 0, 1, 0xff2c6a14);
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
        box.addView(Skin.text(ui, "\nOldMax 0.3 alpha\nНеофициальный клиент MAX", 12, Skin.FADED));
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        return scroll;
    }

    private void chatMenu(Map<?,?> chat){
        List<String> options=new ArrayList<>(Arrays.asList("Профиль и медиа","Поиск в переписке","К последнему сообщению","Обновить","Звонки MAX","Уведомления","Экспорт переписки","Ярлык чата","Очистить историю","Удалить чат","Фон чата"));
        final boolean canCreate=admin==null&&"DIALOG".equals(chat.get("type"))&&peer(chat)>0&&peer(chat)!=me;
        if(admin!=null){options.add("Ссылка на чат");options.add("Управление и участники");}
        else if(canCreate)options.add(5,"Создать группу с контактом");
        Skin.dialog(ui).setTitle(title(chat)).setItems(options.toArray(new String[0]),(d,i)->{
            if(canCreate&&i>=5){
                if(i==5){newChatDialog(1,chat);return;}
                i--;
            }
            switch(i){case 0:chatProfile(chat);break;case 1:searchMessages();break;case 2:messages.setSelection(Math.max(0,messages.getCount()-1));break;case 3:manualRefresh=messages;history(chat);break;case 4:extras.callMenu();break;case 5:toggleSound(String.valueOf(chat.get("id")));break;case 6:peek(chat,true);break;case 7:shortcut(chat);break;case 8:clearChat(chat,false);break;case 9:clearChat(chat,true);break;case 10:ChatWallpaper.menu(ui,wallpaperKey(chat),()->{if(current==chat)showChat(chat);});break;case 11:showInvite(chat);break;case 12:if(admin!=null)admin.open();break;}
        }).show();
    }
    private void chatProfile(Map<?,?> chat){
        LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,10,12);
        TextView name=Skin.text(ui,title(chat),21,Skin.INK);name.setGravity(Gravity.CENTER);box.addView(name);
        String avatar=avatarOf(chat);if(avatar!=null){ImageView image=new ImageView(ui);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(Skin.dp(ui,72),Skin.dp(ui,72));lp.gravity=Gravity.CENTER;box.addView(image,0,lp);Photos.avatar(ui,avatar,image);}
        android.app.AlertDialog dialog=Skin.dialog(ui).setTitle("Профиль чата").setView(box).setNegativeButton("Закрыть",null).create();
        String[] media={"Медиа","Файлы","Ссылки","Голосовые","Общие группы"};for(int i=0;i<media.length;i++){final int index=i;if(i==4&&peer(chat)<=0)continue;Button item=Skin.button(ui,media[i],Skin.GLASS,0,14);box.addView(item);item.setOnClickListener(v->{dialog.dismiss();sharedMedia(chat,index);});}
        if(admin!=null){Button item=Skin.button(ui,"Участники и управление",Skin.GLASS,0,14);box.addView(item);item.setOnClickListener(v->{dialog.dismiss();admin.open();});}
        else if(peer(chat)>0){Button share=Skin.button(ui,"Поделиться контактом",Skin.GLASS,0,14);box.addView(share);share.setOnClickListener(v->{dialog.dismiss();shareContact(chat);});boolean blocked=pins.getBoolean("blocked"+chat.get("id"),false);Button item=Skin.button(ui,blocked?"Разблокировать":"Заблокировать",Skin.GLASS,0,14);box.addView(item);item.setOnClickListener(v->{dialog.dismiss();blockContact(chat,!blocked);});}
        dialog.show();
    }
    private void shareContact(Map<?,?> chat){
        long contact=peer(chat);if(contact<=0)return;List<?> targets=new ArrayList<>(chats);String[] names=new String[targets.size()];for(int i=0;i<names.length;i++)names[i]=title(ChatExtras.obj(targets.get(i)));
        Skin.dialog(ui).setTitle("Поделиться контактом в…").setItems(names,(d,i)->{Map<?,?> target=ChatExtras.obj(targets.get(i));Skin.dialog(ui).setTitle("Отправить карточку "+title(chat)+" в "+title(target)+"?").setNegativeButton("Отмена",null).setPositiveButton("Отправить",(a,k)->run("Контакт отправлен",64,map("chatId",target.get("id"),"notify",true,"message",map("cid",System.currentTimeMillis(),"text","","elements",Collections.emptyList(),"attaches",Collections.singletonList(map("_type","CONTACT","contactId",contact)))))).show();}).show();
    }
    private void sharedMedia(Map<?,?> chat,int kind){
        new Thread(()->{try{
            if(kind==4){List<?> groups=ChatExtras.list(ui.client().request(198,map("userIds",Collections.singletonList(peer(chat)))).get("commonChats"));ui.runOnUiThread(()->{List<String> names=new ArrayList<>();for(Object g:groups)names.add(title(ChatExtras.obj(g)));Skin.dialog(ui).setTitle("Общие группы").setItems(names.toArray(new String[0]),(d,i)->showChat(ChatExtras.obj(groups.get(i)))).setNegativeButton("Закрыть",null).show();});return;}
            String[][] types={{"PHOTO","VIDEO"},{"FILE"},{"SHARE"},{"AUDIO"}};List<?> entries;Object last=ChatExtras.obj(chat.get("lastMessage")).get("id");
            if(last!=null&&kind!=2)try{entries=ChatExtras.list(ui.client().request(51,map("chatId",chat.get("id"),"messageId",last,"attachTypes",Arrays.asList(types[kind]),"forward",0,"backward",50)).get("messages"));}catch(Exception e){entries=recent(chat);}
            else entries=recent(chat);
            List<Row> results=new ArrayList<>();List<String> links=new ArrayList<>();for(Object item:entries){Map<?,?> msg=ChatExtras.obj(item);Row row=new Row();row.text=ChatExtras.str(msg.get("text"));row.msgId=msg.get("id");addMedia(row,msg,0);if(kind==2){java.util.regex.Matcher m=java.util.regex.Pattern.compile("https?://[^\\s<>]+").matcher(row.text);while(m.find())links.add(m.group());}else if(row.media!=null)for(Row part:row.media){if(kind==0&&(part.photo!=null&&!part.audio||part.videoAttach)||kind==1&&part.fileAttach||kind==3&&part.audio)results.add(part);}}
            ui.runOnUiThread(()->{if(kind==0&&!results.isEmpty()){GridView grid=new GridView(ui);grid.setNumColumns(3);grid.setVerticalSpacing(Skin.dp(ui,3));grid.setHorizontalSpacing(Skin.dp(ui,3));grid.setAdapter(new BaseAdapter(){public int getCount(){return results.size();}public Object getItem(int i){return results.get(i);}public long getItemId(int i){return i;}public View getView(int i,View recycled,ViewGroup parent){Row part=results.get(i);ImageView image=new ImageView(ui);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setLayoutParams(new AbsListView.LayoutParams(-1,Skin.dp(ui,104)));String url=part.videoAttach?part.poster:part.photo;if(url!=null)Photos.show(ui,url,image);else image.setImageResource(android.R.drawable.ic_media_play);return image;}});grid.setOnItemClickListener((a,v,i,id)->{Row part=results.get(i);if(part.videoAttach)playVideo(part);else showPhoto(part.photo);});Skin.dialog(ui).setTitle("Медиа").setView(grid).setNegativeButton("Закрыть",null).show();return;}LinearLayout box=new LinearLayout(ui);box.setOrientation(1);Skin.pad(box,8,8);ScrollView scroll=new ScrollView(ui);scroll.addView(box);if(kind==2){for(String link:links){Button linkView=Skin.button(ui,link,Skin.GLASS,0,13);linkView.setOnClickListener(v->{try{ui.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}catch(Exception ignored){}});box.addView(linkView);}}else for(Row part:results){if(kind==0&&part.photo!=null&&!part.audio){ImageView image=new ImageView(ui);Photos.show(ui,part.photo,image);image.setOnClickListener(v->showPhoto(part.photo));box.addView(image,new LinearLayout.LayoutParams(-1,Skin.dp(ui,130)));}else if(kind==3)box.addView(new VoiceBubble(ui,part.photo,part.voiceMs,part.wave));else{Button button=Skin.button(ui,kind==1?part.fileName:"Видео",Skin.GLASS,0,14);button.setOnClickListener(v->{if(kind==1)openFile(part);else playVideo(part);});box.addView(button);}}if(box.getChildCount()==0)box.addView(Skin.text(ui,"Ничего не найдено",14,Skin.FADED));Skin.dialog(ui).setTitle(new String[]{"Медиа","Файлы","Ссылки","Голосовые"}[kind]).setView(scroll).setNegativeButton("Закрыть",null).show();});
        }catch(Exception e){toast("Медиа: "+e.getMessage());}}).start();
    }
    private List<?> recent(Map<?,?> chat)throws Exception{return ChatExtras.list(ui.client().request(49,map("chatId",chat.get("id"),"from",System.currentTimeMillis(),"forward",0,"backward",100,"getMessages",true)).get("messages"));}
    private void clearChat(Map<?,?> chat,boolean delete){
        CheckBox all=new CheckBox(ui);Flat.checkbox(all);all.setText("Также удалить для "+title(chat));all.setVisibility(peer(chat)>0?View.VISIBLE:View.GONE);
        Skin.dialog(ui).setTitle(delete?"Удалить чат?":"Очистить историю?").setMessage("Сообщения будут удалены без возможности восстановления.").setView(all).setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,i)->new Thread(()->{try{ui.client().request(delete?52:54,map("chatId",chat.get("id"),"forAll",all.isChecked(),"lastEventTime",System.currentTimeMillis()));store.save(me,"chat:"+chat.get("id"),Collections.emptyList());ui.runOnUiThread(()->{if(delete){List<Object> copy=new ArrayList<Object>(chats);copy.remove(chat);chats=copy;showMain(0);}else if(current==chat){loaded=Collections.emptyList();sig="";history(chat);}refreshList();});}catch(Exception e){toast("Ошибка: "+e.getMessage());}}).start()).show();
    }
    private void blockContact(Map<?,?> chat,boolean block){
        long id=peer(chat);if(id<=0)return;Skin.dialog(ui).setTitle(block?"Заблокировать контакт?":"Разблокировать контакт?").setMessage(title(chat)).setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(d,i)->new Thread(()->{try{ui.client().request(34,map("contactId",id,"action",block?"BLOCK":"UNBLOCK"));pins.edit().putBoolean("blocked"+chat.get("id"),block).apply();ui.runOnUiThread(()->{if(current==chat)showChat(chat);});}catch(Exception e){toast("Ошибка: "+e.getMessage());}}).start()).show();
    }
    private void shortcut(Map<?,?> chat){
        Intent open=new Intent(ui,MainActivity.class).setAction(Intent.ACTION_VIEW).putExtra("chat",String.valueOf(chat.get("id"))).putExtra("uid",me);
        if(android.os.Build.VERSION.SDK_INT>=26&&ModernShortcut.pin(ui,"chat"+chat.get("id"),title(chat),open))return;
        Intent install=new Intent("com.android.launcher.action.INSTALL_SHORTCUT");install.putExtra(Intent.EXTRA_SHORTCUT_INTENT,open).putExtra(Intent.EXTRA_SHORTCUT_NAME,title(chat)).putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,Intent.ShortcutIconResource.fromContext(ui,R.drawable.icon)).putExtra("duplicate",false);ui.sendBroadcast(install);toast("Запрошен ярлык чата");
    }
    private static boolean isChatAdmin(Map<?,?> chat,long id){Object raw=chat.get("admins");if(raw instanceof Map)return ((Map<?,?>)raw).containsKey(String.valueOf(id))||((Map<?,?>)raw).containsKey(id);for(Object entry:ChatExtras.list(raw))if(ChatTools.number(entry instanceof Map?((Map<?,?>)entry).get("id"):entry)==id)return true;return false;}
    private static final class ModernShortcut {
        static boolean pin(MainActivity ui,String id,String name,Intent open){android.content.pm.ShortcutManager manager=(android.content.pm.ShortcutManager)ui.getSystemService(android.content.pm.ShortcutManager.class);if(manager==null||!manager.isRequestPinShortcutSupported())return false;android.content.pm.ShortcutInfo info=new android.content.pm.ShortcutInfo.Builder(ui,id).setShortLabel(name).setIcon(android.graphics.drawable.Icon.createWithResource(ui,R.drawable.icon)).setIntent(open).build();manager.requestPinShortcut(info,null);return true;}
    }
    private void showChat(final Map<?, ?> chat) {
        pins.edit().remove("unread"+chat.get("id")).apply();
        current = chat;
        if(extras!=null)extras.stopGPS();
        extras=new ChatExtras(ui,this,chat);
        groupBanner=null;groupInfo=null;
        ((android.app.NotificationManager)ui.getSystemService("notification")).cancel(me+"/"+chat.get("id"),2);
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
        LinearLayout root = Aero.active()?(LinearLayout)ui.getLayoutInflater().inflate(R.layout.activity_chat,null):new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);
        if(!Aero.active())root.setBackgroundColor(Skin.BG);
        LinearLayout topBar = Skin.bar(ui, title(chat), "\u2039", new View.OnClickListener() {
            public void onClick(View v) { showMain(0); }
        }, "•••", new View.OnClickListener() {
            public void onClick(View v) {
                chatMenu(chat);
            }
        });
        topTitle = (TextView) topBar.getChildAt(1);
        topTitle.setOnClickListener(v->chatProfile(chat));
        topTitleText = title(chat);
        typingUntil = 0;topStatus=null;presenceDot=null;
        if(Aero.active()||Flat.holo())chatHeader(topBar,chat);
        root.addView(topBar,0);
        root.addView(VoicePlay.mini(ui),1);
        pinnedBar=Skin.text(ui,"",13,Skin.INK);
        pinnedBar.setSingleLine(true);Skin.pad(pinnedBar,6,8);
        pinnedBar.setOnClickListener(v->jump(pinnedId));
        root.addView(pinnedBar,2);
        updatePin(chat);
        outbox=Skin.text(ui,"",13,Skin.INK);
        Skin.pad(outbox,5,8);outbox.setSingleLine(true);
        outbox.setOnClickListener(v->queueMenu());
        root.addView(outbox,3);queueStatus();
        if(CallSupport.available()&&"CHAT".equals(chat.get("type"))){
            Button join=Skin.button(ui,"Войти в звонок группы",Skin.GLASS,0,14);
            join.setOnClickListener(v->extras.groupCall());
            groupBanner=join;
            root.addView(join,4);
            updateGroupBanner();
        }
        channelSound=null;
        if("CHANNEL".equals(chat.get("type"))){channelSound=Skin.button(ui,muted(String.valueOf(chatId))?"Включить звук":"Убрать звук",Skin.GLASS,0,13);channelSound.setOnClickListener(v->toggleSound(String.valueOf(chatId)));}
        messages = plainList();
        messages.setOnTouchListener(new View.OnTouchListener(){
            float x,y;
            Row row;
            public boolean onTouch(View view,MotionEvent event){
                ListView list=(ListView)view;
                int action=event.getAction();
                if(action==MotionEvent.ACTION_DOWN){
                    x=event.getX();y=event.getY();
                    int index=list.pointToPosition((int)x,(int)y);
                    row=index<0?null:(Row)list.getItemAtPosition(index);
                }
                if(action==MotionEvent.ACTION_CANCEL || event.getPointerCount()!=1 ||
                    Math.abs(event.getY()-y)>Skin.dp(ui,24) || event.getEventTime()-event.getDownTime()>480)row=null;
                if(action==MotionEvent.ACTION_UP && row!=null && row.msgId!=null && event.getX()-x>Skin.dp(ui,66)){
                    MotionEvent cancel=MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    list.onTouchEvent(cancel);cancel.recycle();
                    startReply(row);row=null;
                    return true;
                }
                return false;
            }
        });
        if(Aero.active())messages.setBackgroundDrawable(Aero.xml(ui,Skin.dark?R.drawable.aero_chat_dark:R.drawable.aero_chat));
        else if(Flat.holo())messages.setBackgroundResource(Skin.dark?R.drawable.holo_screen:R.drawable.holo_screen_light);
        else if (Skin.material || Skin.metro) messages.setBackgroundColor(Skin.BG);
        else messages.setBackgroundDrawable(Bubble.stripes());
        android.graphics.drawable.Drawable wallpaper=ChatWallpaper.drawable(ui,wallpaperKey(chat));if(wallpaper!=null)messages.setBackgroundDrawable(wallpaper);
        Micro.messages=messages;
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
        FrameLayout thread = Aero.active()?(FrameLayout)root.findViewById(R.id.aero_thread):new FrameLayout(ui);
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
        if(!Aero.active())root.addView(thread, new LinearLayout.LayoutParams(-1, 0, 1));
        final EditText input = Aero.active()?(EditText)root.findViewById(R.id.aero_message):new EditText(ui);
        input.setHint("Сообщение");
        if(Skin.metro || Skin.modern||Aero.active())input.setHintTextColor(Skin.FADED);
        input.setTextColor(Skin.INK);
        if(Aero.active()){
            if(Skin.dark)Aero.glass(input,R.drawable.aero_input_dark);
            Skin.pad(input,8,12);
        }else{input.setBackgroundDrawable(Skin.field(ui));Skin.pad(input,6,8);}
        Button attach = Skin.button(ui, "+", Skin.GLASS, 0xff5b8fc4, 16);
        final Button send = Skin.button(ui, "Отпр.", Skin.GREEN, 0xff3f8a2a, 13);
        final ChatExtras actions=extras;
        final Button stickers=actions.button("Стикеры",()->new StickerPicker(actions).open());
        final Button calls=actions.button("Звонки",actions::callMenu);
        final Button circle=actions.button("Кружок",()->actions.choose(4));
        LinearLayout panel=Aero.active()?(LinearLayout)root.findViewById(R.id.aero_composer):
                Skin.metro||Flat.holo()?new LinearLayout(ui):composerPanel(ui,input,stickers,calls,circle);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackgroundDrawable(Skin.glossy(ui, Skin.GLASS, 0, 0xffa9c9e8));
        Skin.pad(panel, 4, 4);
        panel.addView(attach,0);
        if(!Aero.active()&&!Flat.holo()){
            panel.addView(stickers);
            panel.addView(calls);
        }
        panel.addView(circle);
        input.setMaxLines(4);
        Micro.composer(input,send);
        if(!Aero.active())panel.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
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
                    voicePreview(chatId,ogg,recorder.getDurationMs(),recorder.getWave());
            } catch (Throwable ex) {
                toast("Ошибка: " + ex.getMessage());
                ex.printStackTrace();
            }
        }
        return true;
    }
});
panel.addView(voice);
        if(Skin.modern||Aero.active()){
            if(Aero.active()||Flat.holo()){
                if(Aero.active())Aero.glass(panel,R.drawable.aero_header);
                Skin.pad(panel,4,2);
            }
            Flat.composerIcon(attach, 'a', "Вложения");
            Button emoji=Skin.button(ui,"",Skin.GLASS,0,14);
            Flat.composerIcon(emoji,'e',"Смайлики");emoji.setOnClickListener(v->toggleEmoji());
            emoji.setOnLongClickListener(v->{stickers.performClick();return true;});
            panel.addView(emoji,Aero.active()||Flat.holo()?1:0);
            Flat.composerIcon(circle, 'c', "Записать кружок");
            Flat.composerIcon(voice, 'm', "Записать голосовое");
            Flat.composerIcon(send, 's', "Отправить");
            panel.removeView(circle);
            panel.addView(circle, panel.indexOfChild(voice));
            if(Aero.active()){
                Aero.icon(emoji,"smile","Смайлики",R.drawable.aero_lens);
                Aero.icon(attach,"paperclip","Вложения",R.drawable.aero_lens);
                Aero.icon(circle,"camera","Записать кружок",R.drawable.aero_mic);
                Aero.icon(voice,"mic","Записать голосовое",R.drawable.aero_mic);
                Aero.icon(send,"send","Отправить",R.drawable.aero_send);
            }
            send.setVisibility(input.length()>0?View.VISIBLE:View.GONE);
            input.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){
                    boolean typing=s.length()>0;
                    send.setVisibility(typing?View.VISIBLE:View.GONE);
                    voice.setVisibility(typing?View.GONE:View.VISIBLE);
                    circle.setVisibility(typing?View.GONE:View.VISIBLE);
                }
                public void afterTextChanged(android.text.Editable s){}
            });
        }
        replyLabel = Skin.text(ui, "", 12, Skin.INK);
        replyLabel.setBackgroundDrawable(Skin.glossy(ui, Skin.GLASS, 0, 0xffa9c9e8));
        if(Aero.active()||Flat.holo())replyLabel.setBackgroundDrawable(Flat.reply(ui));
        replyLabel.setSingleLine(true);
        replyLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Skin.pad(replyLabel, 4, 8);
        replyLabel.setVisibility(View.GONE);
        replyLabel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { clearReply(); }
        });
        root.addView(replyLabel,root.indexOfChild(thread)+1);
        final android.content.SharedPreferences drafts = ui.getSharedPreferences("drafts", 0);
        final String draftKey = String.valueOf(chatId);
        String draft = drafts.getString(draftKey, "");
        input.setText(Emoji.apply(ui, draft, (int) (input.getTextSize() * 1.2f)));
        input.setSelection(input.length());
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                long now = System.currentTimeMillis();
                if (ui.offlineMode || s.length() == 0 || now - lastTyping < 4000) return;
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
        if(Skin.metro){
            panel.removeAllViews();panel.setBackgroundColor(Skin.BG);
            panel.addView(input,new LinearLayout.LayoutParams(-1,-2));root.addView(panel);
            View overflow=topBar.getChildAt(2);overflow.setVisibility(View.GONE);
            commands=new Metro.Bar(ui,new Button[]{attach,stickers,voice,send},new String[]{"файл","стикеры","голос","отпр."},"aem>",
                new String[]{"звонки","меню чата"},n->{if(n==0)actions.callMenu();else overflow.performClick();});
            root.addView(commands);
        }else if(!Aero.active())root.addView(panel);
        if(Boolean.TRUE.equals(chat.get("blocked"))||pins.getBoolean("blocked"+chatId,false)){
            panel.setVisibility(View.GONE);Button unblock=Skin.button(ui,"Разблокировать",Skin.GREEN,0,14);unblock.setOnClickListener(v->blockContact(chat,false));root.addView(unblock);
        }
        emojiBox = EmojiPanel.build(ui, input, me);
        emojiBox.setVisibility(View.GONE);
        root.addView(emojiBox);
        if(channelSound!=null)root.addView(channelSound,new LinearLayout.LayoutParams(-1,-2));
        input.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { emojiBox.setVisibility(View.GONE); }
        });
        FrameLayout bounds=new FrameLayout(ui){
            protected void onMeasure(int w,int h){
                int width=Math.min(MeasureSpec.getSize(w),Skin.dp(ui,760));
                getChildAt(0).getLayoutParams().width=width;
                super.onMeasure(w,h);
            }
        };
        bounds.setBackgroundColor(Skin.BG);
        bounds.addView(root,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER_HORIZONTAL));
        ui.showChatsView(bounds);

        attach.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chooseAttachment();
            }
        });
        attach.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { toggleEmoji(); return true; }
        });
        send.setOnClickListener(v->{Micro.sent(ui);queueText(input,chatId,false);});
        send.setOnLongClickListener(v->{
            if(input.length()==0)toast("Введите сообщение");
            else Skin.dialog(ui).setMessage("Отправить текст без уведомления?")
                .setPositiveButton("Отправить",(d,i)->{if(current==chat)queueText(input,chatId,true);})
                .setNegativeButton("Отмена",null).show();
            return true;
        });
        Motion.screen(root,ui.motion(),1,true);
        history(chat);
    }

    private void queueText(EditText input,Object chatId,boolean silent){
        String text=input.getText().toString().trim();
        if(text.isEmpty())return;
        Map<String,Object> msg=map("text",text,"cid",System.currentTimeMillis(),
                "elements",Collections.emptyList(),"attaches",Collections.emptyList());
        if(replyLink!=null)msg.put("link",replyLink);
        if(silent)msg.put("_localSilent",true);
        try {store.enqueue(me,chatId,msg);}
        catch(Exception e){toast("Не сохранено: "+e.getMessage());return;}
        input.setText("");clearReply();queueStatus();drain();
    }

    static LinearLayout composerPanel(MainActivity ui,EditText input,Button stickers,Button calls,Button circle){
        return new LinearLayout(ui){
            protected void onMeasure(int w,int h){
                int width=MeasureSpec.getSize(w);
                int free=width-getPaddingLeft()-getPaddingRight()-Skin.dp(ui,152);
                for(int i=0;i<getChildCount();i++){
                    View child=getChildAt(i);
                    if(child==input)continue;
                    child.measure(MeasureSpec.UNSPECIFIED,h);
                    if(child!=stickers && child!=calls && child!=circle)free-=child.getMeasuredWidth();
                }
                boolean wide=width>=Skin.dp(ui,400) && free>=stickers.getMeasuredWidth()+calls.getMeasuredWidth();
                stickers.setVisibility(wide?VISIBLE:GONE);
                calls.setVisibility(wide?VISIBLE:GONE);
                if(!Skin.modern)circle.setVisibility(wide && free>=stickers.getMeasuredWidth()+calls.getMeasuredWidth()+circle.getMeasuredWidth()?VISIBLE:GONE);
                super.onMeasure(w,h);
            }
        };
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
        ChatExtras targetChat=extras;
        Skin.dialog(ui).setTitle("Поиск в переписке")
            .setNeutralButton("Вся история",(d,i)->{
                String q=field.getText().toString().trim();
                if(q.isEmpty())return;
                targetChat.async(()->{
                    Map<?,?> answer=ui.client().request(73,map("chatId",targetChat.id,"query",q,"count",40));
                    List<Map<?,?>> hits=new ArrayList<>();
                    List<String> labels=new ArrayList<>();
                    for(Object item:ChatExtras.list(answer.get("result"))){
                        Map<?,?> m=ChatExtras.obj(item);
                        if(m.get("message") instanceof Map)m=ChatExtras.obj(m.get("message"));
                        if(m.get("id")==null)continue;
                        hits.add(m);
                        labels.add(DisplayTime.format("dd.MM.yy HH:mm").format(new Date(messageTime(m)))+" · "+ChatExtras.str(m.get("text")));
                    }
                    return ()->{
                        if(hits.isEmpty()){toast("Ничего не найдено");return;}
                        Skin.dialog(ui).setTitle("Найдено: "+hits.size()).setItems(labels.toArray(new String[0]),
                            (dialog,index)->context(hits.get(index))).show();
                    };
                });
            })
            .setView(field).setNegativeButton("Отмена", null)
            .setPositiveButton("На экране", new android.content.DialogInterface.OnClickListener() {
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
                    Skin.dialog(ui).setTitle("Найдено: " + ids.size())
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

    static Map<?, ?> voiceSlot(MaxPacket client) throws IOException {
        Map<?, ?> response = client.request(82, map("uploaderType", (byte) 1,
                "type", (byte) 2, "count", (byte) 1));
        Object slots = response.get("info");
        if (slots instanceof List) {
            for (Object item : (List<?>) slots) {
                if (!(item instanceof Map)) continue;
                Map<?, ?> slot = (Map<?, ?>) item;
                Object url = slot.get("url");
                Object token = slot.get("token");
                if (url instanceof String && ((String) url).startsWith("https://")
                        && token instanceof String && !((String) token).isEmpty()) return slot;
            }
        }
        throw new IOException("MAX не выдал адрес и токен загрузки голосового");
    }

    /** Загружает Ogg Opus и отправляет сообщение с токеном загрузки. */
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
                    Map<?, ?> slot = voiceSlot(ui.client());

                    step = "загрузка файла";
                    byte[] answer = Raw.post(ui, (String) slot.get("url"), "application/octet-stream",
                            "Content-Disposition: attachment; filename=" + System.currentTimeMillis() + "\r\n"
                                    + "Content-Range: bytes 0-" + (ogg.length - 1) + "/" + ogg.length + "\r\n",
                            ogg);
                    String response = new String(answer, "UTF-8");
                    if (response.contains("error_msg") || response.contains("error_code")) {
                        throw new IOException("Сервер загрузки отклонил голосовое");
                    }

                    step = "сообщение 64";
                    Map<String, Object> attach = map("_type", "AUDIO", "token", slot.get("token"),
                            "duration", durationMs, "wave", wave);
                    List<Object> attaches = new ArrayList<Object>();
                    attaches.add(attach);
                    Map<String, Object> message = map("text", "", "cid", -System.currentTimeMillis(),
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
        for (final String code : new String[] {"👍", "❤️", "🔥", "🤣", "😭", "😍"}) {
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
        if(admin!=null)action(box,dialog,ChatTools.number(row.msgId)==pinnedId?"Открепить сообщение":"Закрепить сообщение",()->pin(row));
        if(plain)action(box,dialog,"Выделить текст",()->{
            if(android.os.Build.VERSION.SDK_INT<14){
                EditText select=new EditText(ui);
                select.setText(row.text);select.setTextColor(Skin.INK);select.setTextSize(16);
                select.setMaxLines(8);select.setSelection(0,row.text.length());
                android.app.AlertDialog pick=Skin.dialog(ui).setTitle("Выделите фрагмент").setView(select)
                    .setPositiveButton("Копировать",null).setNegativeButton("Закрыть",null).create();
                pick.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                pick.show();pick.getButton(-1).setOnClickListener(v->{
                    int a=select.getSelectionStart(),b=select.getSelectionEnd();
                    if(a<0||b<0||a==b){toast("Удерживайте слово для выделения");return;}
                    ((android.text.ClipboardManager)ui.getSystemService(android.content.Context.CLIPBOARD_SERVICE))
                        .setText(select.getText().subSequence(Math.min(a,b),Math.max(a,b)).toString());
                    toast("Скопировано");pick.dismiss();
                });
                return;
            }
            TextView selectable=Skin.text(ui,row.text,17,Skin.INK);
            selectable.setBackgroundColor(Skin.BG);Skin.pad(selectable,12,12);
            try{TextView.class.getMethod("setTextIsSelectable",boolean.class).invoke(selectable,true);}
            catch(Exception ignored){toast("Выделение недоступно");return;}
            ScrollView scroll=new ScrollView(ui);scroll.addView(selectable);
            Skin.dialog(ui).setTitle("Удерживайте слово").setView(scroll).setNegativeButton("Закрыть",null).show();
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
                            if(ChatExtras.isConference(url)){ChatExtras.enter(ui,url,"Конференция MAX");return;}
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
        if (Skin.material) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            box.setBackgroundDrawable(Skin.shape(ui,R.drawable.m3_surface,Skin.BG));
            Skin.pad(box,8,8);
        }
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
        final android.app.Dialog dialog = new android.app.Dialog(ui,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root=new LinearLayout(ui);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);
        LinearLayout controls=new LinearLayout(ui);controls.setGravity(Gravity.CENTER_VERTICAL);controls.setBackgroundColor(0xff171717);
        Button back=Skin.button(ui,"‹",Skin.GLASS,0,18),download=Skin.button(ui,"↓",Skin.GLASS,0,18),edit=Skin.button(ui,"✎",Skin.GLASS,0,18),share=Skin.button(ui,"↗",Skin.GLASS,0,18);Flat.actionIcon(back,"arrow-left","Назад",false,false,-1);Flat.actionIcon(download,"download","Сохранить фото",false,false,-1);Flat.actionIcon(edit,"pencil","Рисовать на фото",false,false,-1);Flat.actionIcon(share,"share-2","Поделиться фото",false,false,-1);controls.addView(back);controls.addView(Skin.text(ui,"Фото",16,-1),new LinearLayout.LayoutParams(0,-2,1));controls.addView(download);controls.addView(edit);controls.addView(share);root.addView(controls);
        ZoomImage image=new ZoomImage(ui);root.addView(image,new LinearLayout.LayoutParams(-1,0,1));back.setOnClickListener(v->dialog.dismiss());image.setOnClickListener(v->dialog.dismiss());download.setOnClickListener(v->photoFile(url,false));share.setOnClickListener(v->photoFile(url,true));edit.setContentDescription("Рисовать на фото");edit.setOnClickListener(v->{if(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable){Bitmap bitmap=((android.graphics.drawable.BitmapDrawable)image.getDrawable()).getBitmap();PhotoMarkup.open(ui,bitmap);}});
        dialog.setContentView(root);Motion.dialog(dialog,ui);Photos.show(ui,url,image);dialog.show();
    }
    private void photoFile(String url,boolean share){new Thread(()->{try{
        File file=MediaDownload.save(ui,url,"OldMax_"+System.currentTimeMillis()+".jpg",0);if(share)ui.runOnUiThread(()->{Intent intent=new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM,Uri.fromFile(file));ui.startActivity(Intent.createChooser(intent,"Поделиться фото"));});else toast("Сохранено: "+file.getName());
    }catch(Exception e){toast("Фото: "+e.getMessage());}}).start();}

    private void startReply(Row row) {
        replyLink = map("type", "REPLY", "messageId", row.msgId);
        String q = row.text == null ? "" : row.text;
        if(q.length()==0 && row.media!=null && !row.media.isEmpty()){
            Row m=row.media.get(0);
            q=m.audio?"Голосовое":m.sticker?"Стикер":m.circle?"Кружок":m.videoAttach?"Видео":m.fileAttach?m.fileName:m.interactive!=null?Attachments.label(m.interactive):"Фото";
        }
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
    void run(final String doing, final int opcode, final Map<String, Object> payload) {
        final Map<?, ?> chat = current;
        new Thread(new Runnable() {
            public void run() {
                try {
                    ui.client().request(opcode, payload);
                    sig = "";
                    if (chat != null && current == chat) history(chat);
                    if (doing != null) toast(doing);
                } catch (Exception e) {
                    if(opcode==178 && e instanceof MaxPacket.MaxError && "error.message.like.unknown.reaction".equals(((MaxPacket.MaxError)e).code))
                        toast("MAX не поддерживает эту реакцию. Выберите другую.");
                    else toast(String.valueOf(e.getMessage()));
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
        Skin.dialog(ui).setTitle("Переслать в…")
                .setItems(labels.toArray(new CharSequence[0]), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        Object target=targets.get(which);Runnable forward=()->run("Переслано",64,map("chatId",target,"notify",true,"message",map("cid",System.currentTimeMillis(),"elements",Collections.emptyList(),"attaches",Collections.emptyList(),"link",map("type","FORWARD","messageId",row.msgId,"chatId",sourceId))));
                        if(row.media!=null||row.text==null||row.text.isEmpty()){Skin.dialog(ui).setTitle("Переслать в "+labels.get(which)+"?").setPositiveButton("Переслать",(x,y)->forward.run()).setNegativeButton("Отмена",null).show();return;}
                        Skin.dialog(ui).setTitle("Переслать в "+labels.get(which)).setItems(new String[]{"С именем автора","Скопировать текст без имени"},(x,y)->{if(y==0)forward.run();else run("Отправлено",64,map("chatId",target,"notify",true,"message",map("cid",System.currentTimeMillis(),"text",row.text,"elements",Collections.emptyList(),"attaches",Collections.emptyList())));}).setNegativeButton("Отмена",null).show();
                    }
                }).show();
    }

    private void editMessage(final Row row) {
        final Object chatId = current.get("id");
        final EditText box = new EditText(ui);
        box.setText(row.text);
        Skin.dialog(ui).setTitle("Изменить").setView(box)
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
        Skin.dialog(ui).setTitle("Удалить сообщение?")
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
        Skin.dialog(ui).setItems(new CharSequence[] {"Фото из галереи (1–10)", "Файл", "Смайлики", "Стикеры", "Записать кружок", "Альбом", "Опрос", "Контакт MAX", "Геопозиция", "Ссылка на звонок MAX", "Видео из галереи", "Инструменты текста"},
                new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if(which>=3){extras.choose(which);return;}
                        if (which == 0) {
                            extras.choose(5);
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

    static String pickVideoUrl(Map<?, ?> r) {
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
                        public void run() { if(row.circle)CircleUi.play(ui,local);else showVideo(local); }
                    });
                } catch (Exception e) {
                    toast("Видео: " + e.getMessage());
                }
            }
        }).start();
    }

    void showVideo(String local) {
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

    void picked(final Uri uri) {
        final Map<?, ?> chat = current;
        if (chat == null || uri==null) return;
        ImageView preview=new ImageView(ui);preview.setAdjustViewBounds(true);preview.setMaxHeight(Skin.dp(ui,260));
        try{android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inSampleSize=4;try(InputStream in=ui.getContentResolver().openInputStream(uri)){preview.setImageBitmap(BitmapFactory.decodeStream(in,null,options));}}catch(Exception ignored){}
        Skin.dialog(ui).setTitle("Отправить фото в "+title(chat)+"?").setView(preview).setNegativeButton("Отмена",null).setNeutralButton("Без сжатия",(d,i)->{if(current==chat)pickedFile(uri);}).setPositiveButton("Отправить",(d,i)->{if(current==chat)sendPhoto(uri,chat);}).show();
    }
    private void sendPhoto(final Uri uri,final Map<?,?> chat){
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

    String uploadPhoto(Uri uri) throws Exception { return uploadPhoto(uri,0); }

    String uploadPhoto(Uri uri,int type) throws Exception {
        byte[] jpeg = shrink(uri);
        Map<?, ?> r = ui.client().request(80, type==0?map("count",1):map("type",(byte)type,"count",1));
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
            if(row.conference==null)row.conference=ChatExtras.attachmentLink(a);
            Row part = new Row();
            part.msgId = row.msgId;
            part.voiceMs = ChatTools.number(a.get("duration"));
            part.direct = Attachments.first(a,"url");
            part.attachToken = Attachments.first(a,"token","videoToken","fileToken");
            if(("POLL".equals(type)||"INLINE_KEYBOARD".equals(type)||"LOCATION".equals(type)) && depth==0){
                part.interactive=a;
                if("LOCATION".equals(type))append(row,Attachments.describe(a));
            } else if ("PHOTO".equals(type) || "STICKER".equals(type)) {
                part.sticker = "STICKER".equals(type);
                if(part.sticker)part.stickerId=ChatTools.number(a.get("stickerId"));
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
            if (part.interactive==null && part.photo == null && !part.videoAttach && !part.fileAttach && !(part.sticker && part.direct != null)) {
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
        final boolean cacheFirst=(offline||ui.offlineMode) && previous.isEmpty() && !earlier && !quiet;
        final ListView target = messages;
        final boolean manual=manualRefresh==target && !quiet && !earlier;
        if(manual)manualRefresh=null;
        final long from = earlier ? messageTime(previous.get(0)) - 1 : Math.max(System.currentTimeMillis(), chat.get("lastMessage") instanceof Map ? messageTime(chat.get("lastMessage")) : 0L) + 86400000L;
        if (earlier) older.setEnabled(false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    String keyCache="chat:"+chat.get("id");
                    boolean cached=false;
                    List<?> list=cacheFirst?(List<?>)store.read(me,keyCache):null;
                    if(list!=null)cached=true;
                    else try{
                        Map<?,?> r=ui.client().request(49,map("chatId",chat.get("id"),"from",from,"forward",0,"backward",30,"getMessages",true));
                        list=(List<?>)r.get("messages");
                    }catch(MaxPacket.MaxError rejected){throw rejected;}
                    catch(Exception network){
                        if(earlier || !previous.isEmpty())throw network;
                        list=(List<?>)store.read(me,keyCache);
                        if(list==null)throw network;
                        cached=true;
                    }
                    if(cached)toast("Офлайн · сохранённая история");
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
                    if(!cached){
                        try{loadNames(ids);}catch(Exception ignored){}
                        if(!quiet || previous.isEmpty() || page.size()!=previous.size() || (!page.isEmpty() && messageTime(page.get(page.size()-1))!=messageTime(previous.get(previous.size()-1))))
                            store.save(me,keyCache,page.subList(Math.max(0,page.size()-60),page.size()));
                    }
                    String chatType = String.valueOf(chat.get("type"));
                    boolean group = "CHAT".equals(chatType);
                    long othersRead = readByOthers(chat);
                    Object lastIncoming = null;
                    SimpleDateFormat fmt = DisplayTime.format("HH:mm");
                    SimpleDateFormat dayFmt = DisplayTime.format("d MMMM yyyy", new Locale("ru"));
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
                        if(group){if(ChatTools.number(chat.get("owner"))==s)row.role="владелец";else if(isChatAdmin(chat,s))row.role="админ";}
                        row.msgId = m.get("id");
                        Object linkObj = m.get("link");
                        if (linkObj instanceof Map) {
                            Map<?, ?> link = (Map<?, ?>) linkObj;
                            Object inner = link.get("message");
                            String innerText = inner instanceof Map && ((Map<?, ?>) inner).get("text") != null
                                    ? String.valueOf(((Map<?, ?>) inner).get("text")) : "";
                            if ("FORWARD".equals(String.valueOf(link.get("type")))) {
                                row.quote = "Пересланное" + (innerText.length() > 0 ? ": " + innerText : "");
                            } else if ("REPLY".equals(link.get("type"))) {
                                row.quoteId=link.get("messageId");
                                if(row.quoteId==null)row.quoteId=ChatExtras.obj(inner).get("id");
                                if(innerText.isEmpty())innerText="к сообщению";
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
                        row.time = (ChatTools.number(m.get("updateTime"))>when.getTime()?"изменено · ":"")+fmt.format(when);
                        row.text = m.get("text") == null ? "" : String.valueOf(m.get("text"));
                        if (Attachments.forwarded(m) != null) row.quote = "Пересланное";
                        addMedia(row,m,0);
                        if (row.text.isEmpty() && row.media == null && row.quote == null)
                            row.text = "Сообщение без текста";
                        signature.append(row.time).append(Attachments.preview(m));
                        if(row.media!=null)for(Row part:row.media)if(part.interactive!=null)signature.append(part.interactive.hashCode());
                        signature.append(':').append(m.get("id")).append(row.text.hashCode()).append(row.ticks).append(row.reactions);
                        rows.add(row);
                    }
                    // отмечаем входящие прочитанными, чтобы у собеседника появились синие галочки
                    String key = chat.get("id") + ":" + lastIncoming;
                    if (!cached && !earlier && current == chat && ui.foreground && lastIncoming != null && !key.equals(markedKey)) {
                        markedKey = key;
                        try {
                            ui.client().request(50, map("type", "READ_MESSAGE", "chatId", chat.get("id"),
                                    "messageId", lastIncoming, "mark", System.currentTimeMillis()));
                        } catch (Exception ignored) {
                            // не критично, попробуем при следующем новом сообщении
                        }
                    }
                    final boolean fromCache=cached;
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
                            if(manual && !fromCache){
                                toast("Переписка обновлена");
                            }
                            if (!manual && newSig.equals(sig)) return;
                            sig = newSig;
                            boolean atEnd = !earlier && (manual || messages.getAdapter() == null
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
    if(Skin.metro && commands!=null && commands.close())return true;
    if(current==null && archive){archive=false;showMain(0);return true;}
    if (current == null) return false;
    if (emojiBox != null && emojiBox.getVisibility() == View.VISIBLE) {
        emojiBox.setVisibility(View.GONE);
        return true;
    }
    showMain(0);
    return true;
}





    private void toggleOffline(boolean on){
        if(on && draining){toast("Дождитесь окончания отправки");return;}
        if(on && store.read(me,"home")==null){toast("Список ещё не сохранён. Обновите чаты");return;}
        ui.offlineMode(on);
        offline=on;
        showMain(0);
        if(!on){drain();refreshList();}
    }
    private void snapshot(List<?> page){
        Map<String,Object> contact=map("id",me,"names",Collections.singletonList(map("name",myName)));
        store.save(me,"home",map("profile",map("contact",contact),"chats",page,"names",new HashMap<>(names)));
    }
    void notification(Intent intent){
        if(intent!=null&&Intent.ACTION_VIEW.equals(intent.getAction())&&ChatExtras.normalizeConference(intent.getDataString())!=null){
            String url=ChatExtras.normalizeConference(intent.getDataString());
            intent.setData(null);
            ChatExtras.enter(ui,url,"Конференция MAX");
            return;
        }
        if(intent==null || intent.getLongExtra("uid",0)!=me)return;
        String id=intent.getStringExtra("chat");
        if(id==null)return;
        intent.removeExtra("chat");
        if(id.isEmpty()){showMain(0);return;}
        for(Object o:chats)if(id.equals(String.valueOf(ChatExtras.obj(o).get("id")))){
            showChat(ChatExtras.obj(o));return;
        }
        toast("Чат пока не загружен");
    }
    void shutdown(){
        if(ui.ringing!=null)ui.ringing.clear();
        poll.removeCallbacks(expireInvites);groupCalls.clear();
        closed=true;
        stopPolling();
        if(extras!=null)extras.stopGPS();
        VoicePlay.stop();
    }
    void sent(Map<String,Object> reply){
        if(reply!=null && replyLink==reply)clearReply();
        sig="";
        if(current!=null)history(current);
    }
    List<Long> contactIds(){
        List<Long> ids=new ArrayList<>();
        for(Object chat:chats){
            long peer=peer(ChatExtras.obj(chat));
            if(peer!=0 && !ids.contains(peer))ids.add(peer);
        }
        return ids;
    }
    String personAvatar(long uid){return uid==me?myAvatar:avatars.get(uid);}
    private void openSaved(){for(Object item:chats){Map<?,?> chat=ChatExtras.obj(item);if(ChatTools.number(chat.get("id"))==0){showChat(chat);return;}}showChat(map("id",0L,"type","DIALOG","title","Избранное"));}
    private void pinChat(String id,boolean value){int count=0;for(Object item:chats)if(pins.getBoolean(String.valueOf(ChatExtras.obj(item).get("id")),false))count++;if(value&&count>=5){toast("Можно закрепить до пяти чатов");return;}pins.edit().putBoolean(id,value).apply();}
    private void peek(Map<?,?> chat,boolean export){
        if(export){exportChat(chat);return;}
        new Thread(()->{try{
            List<?> entries=ChatExtras.list(ui.client().request(49,map("chatId",chat.get("id"),"from",System.currentTimeMillis(),"forward",0,"backward",export?100:10,"getMessages",true)).get("messages"));
            StringBuilder text=new StringBuilder();for(Object item:entries){Map<?,?> msg=ChatExtras.obj(item);String body=ChatExtras.str(msg.get("text"));if(body.isEmpty())body=Attachments.preview(msg);text.append(person(ChatTools.number(msg.get("sender")))).append(": ").append(body).append("\n\n");}
            ui.runOnUiThread(()->{if(export){Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text.toString());ui.startActivity(Intent.createChooser(share,"Экспорт последних сообщений"));}else Skin.dialog(ui).setTitle(title(chat)).setMessage(text.length()==0?"Нет сообщений":text.toString()).setNegativeButton("Закрыть",null).setNeutralButton("Прочитано",(d,i)->markRead(chat,entries)).setPositiveButton("Открыть",(d,i)->showChat(chat)).show();});
        }catch(Exception e){toast("История: "+e.getMessage());}}).start();
    }
    private void markRead(Map<?,?> chat,List<?> entries){Map<?,?> latest=null;for(Object o:entries){Map<?,?> item=ChatExtras.obj(o);if(latest==null||ChatTools.number(item.get("time"))>ChatTools.number(latest.get("time")))latest=item;}if(latest==null)return;final Object id=latest.get("id");new Thread(()->{try{ui.client().request(50,map("type","READ_MESSAGE","chatId",chat.get("id"),"messageId",id,"mark",System.currentTimeMillis()));pins.edit().remove("unread"+chat.get("id")).apply();refreshList();}catch(Exception e){toast("Отметка: "+e.getMessage());}}).start();}
    private void exportChat(Map<?,?> chat){
        toast("Сохраняю переписку…");new Thread(()->{
            File temp=null;try{
                File dir=android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Папка загрузок недоступна");
                String name="OldMax_"+chat.get("id")+"_"+System.currentTimeMillis()+".txt";temp=new File(dir,name+".part");long from=System.currentTimeMillis();Set<String> seen=new HashSet<>();
                try(Writer writer=new OutputStreamWriter(new FileOutputStream(temp),"UTF-8")){writer.write(title(chat)+"\nОт новых сообщений к старым\n\n");while(true){List<?> batch=ChatExtras.list(ui.client().request(49,map("chatId",chat.get("id"),"from",from,"forward",0,"backward",100,"getMessages",true)).get("messages"));if(batch.isEmpty())break;long oldest=from;int added=0;List<Map<?,?>> ordered=new ArrayList<>();for(Object o:batch)ordered.add(ChatExtras.obj(o));Collections.sort(ordered,(a,b)->Long.valueOf(ChatTools.number(b.get("time"))).compareTo(ChatTools.number(a.get("time"))));for(Map<?,?> msg:ordered){long time=ChatTools.number(msg.get("time"));if(time>0)oldest=Math.min(oldest,time);if(!seen.add(String.valueOf(msg.get("id"))))continue;added++;String body=ChatExtras.str(msg.get("text"));if(body.isEmpty())body=Attachments.preview(msg);writer.write(DisplayTime.format("dd.MM.yyyy HH:mm").format(new Date(time))+" · "+person(ChatTools.number(msg.get("sender")))+"\n"+body+"\n\n");}if(oldest<=0||oldest>=from||added==0)break;from=oldest;Thread.sleep(150);}}
                File result=new File(dir,name);if(!temp.renameTo(result))throw new IOException("Не удалось завершить запись");toast("Сохранено в Загрузки: "+result.getName());
            }catch(Exception e){if(temp!=null)temp.delete();toast("Экспорт: "+e.getMessage());}
        }).start();
    }
    String callAvatar(long uid){return avatars.get(uid);}
    String person(long uid){return uid==me?myName:names.containsKey(uid)?names.get(uid):"ID "+uid;}
    private void applyMuteSettings(Map<?,?> settings){
        Map<?,?> values=ChatExtras.obj(settings.get("chats"));
        for(Map.Entry<?,?> item:values.entrySet()){
            Object until=ChatExtras.obj(item.getValue()).get("dontDisturbUntil");
            if(until instanceof Number)serverMute.put(String.valueOf(item.getKey()),((Number)until).longValue());
        }
    }
    private void loadMuteSettings(){
        if(ui.offlineMode)return;
        try{applyMuteSettings(ui.client().request(22,map("settings",Collections.emptyMap())));}catch(Exception ignored){}
    }
    private boolean muted(String id){
        Long until=serverMute.get(id);
        if(pins.getBoolean("banner"+id,false))return true;
        if(until==null&&pins.contains("muteUntil"+id))until=pins.getLong("muteUntil"+id,0);
        return until==null?pins.getBoolean("silent"+id,false):until==-1||until>System.currentTimeMillis();
    }
    private void toggleSound(String id){
        String[] labels={"Включить звук","На 1 час","На 8 часов","На 2 дня","Навсегда","Без звука (баннер)"};
        final long[] periods={0,3600000,28800000,172800000,-1,0};
        Skin.dialog(ui).setTitle("Уведомления").setItems(labels,(d,i)->{
            boolean banner=i==5;long until=periods[i]>0?System.currentTimeMillis()+periods[i]:periods[i];
            pins.edit().putBoolean("silent"+id,i>0).putBoolean("banner"+id,banner).putLong("muteUntil"+id,until).apply();if(!banner)serverMute.put(id,until);
            if(!banner&&!ui.offlineMode)new Thread(()->{try{applyMuteSettings(ui.client().request(22,map("settings",map("chats",map(id,map("dontDisturbUntil",until))))));}catch(Exception e){toast("Настройка сохранена локально");}}).start();
            if(channelSound!=null&&current!=null&&id.equals(String.valueOf(current.get("id"))))channelSound.setText(muted(id)?"Включить звук":"Убрать звук");
            toast(labels[i]);
        }).show();
    }
    private void voicePreview(Object chatId,byte[] ogg,int ms,byte[] wave){
        ChatExtras target=extras;
        if(target==null)return;
        String key="recording:"+System.currentTimeMillis();
        VoicePlay.stop();
        Button play=target.button("Слушать / пауза",()->VoicePlay.toggle(ui,key,ogg));
        android.app.AlertDialog dialog=Skin.dialog(ui).setTitle("Голосовое · "+ms/1000+" с")
            .setView(play).setPositiveButton("Отправить",(d,i)->{if(target.active())uploadVoice(chatId,ogg,ms,wave);})
            .setNegativeButton("Удалить",null).create();
        dialog.setOnDismissListener(d->VoicePlay.stop());
        dialog.show();
    }
    private void updatePin(Map<?,?> chat){
        Map<?,?> pin=ChatExtras.obj(chat.get("pinnedMessage"));
        pinnedId=ChatTools.number(pin.get("id"));
        pinnedBar.setVisibility(pinnedId==0?View.GONE:View.VISIBLE);
        pinnedBar.setText("Закреплено · "+(pin.get("text")==null?Attachments.preview(pin):pin.get("text")));
        pinnedBar.setTag(pin);
    }
    private void pin(Row row){
        ChatExtras target=extras;
        boolean remove=pinnedId==ChatTools.number(row.msgId);
        target.confirm(remove?"Открепить сообщение для всех?":"Закрепить сообщение для всех?",()->target.async(()->{
            Map<?,?> res=ui.client().request(55,map("chatId",target.id,"notifyPin",false,"pinMessageId",remove?0L:row.msgId));
            return ()->{
                Map<?,?> chat=ChatExtras.obj(res.get("chat"));
                updatePin(chat.containsKey("pinnedMessage")?chat:map("pinnedMessage",remove?null:map("id",row.msgId,"text",row.text)));
                refreshList();
            };
        }));
    }
    private void queueStatus(){
        if(outbox==null || current==null)return;
        int n=0,failed=0;
        for(LocalStore.Pending p:store.pending(me))if(p.chat==num(current.get("id"))){
            n++;if(p.failed)failed++;
        }
        outbox.setVisibility(n==0?View.GONE:View.VISIBLE);
        outbox.setText("В очереди: "+n+(failed>0?" · Ошибок: "+failed:"")+" ›");
    }
    private void queueMenu(){
        List<LocalStore.Pending> items=store.pending(me);
        if(items.isEmpty()){toast("Очередь пуста");return;}
        List<String> labels=new ArrayList<>();
        for(LocalStore.Pending p:items){
            String name="Чат "+p.chat;
            for(Object c:chats)if(ChatTools.number(ChatExtras.obj(c).get("id"))==p.chat){name=title(ChatExtras.obj(c));break;}
            labels.add(name+" · "+(p.failed?"Не отправлено":sending==p.cid?"Отправка":"Ожидает")+"\n"+p.msg.get("text"));
        }
        Skin.dialog(ui).setTitle("Очередь отправки").setItems(labels.toArray(new String[0]),(d,i)->{
            LocalStore.Pending p=items.get(i);
            Skin.dialog(ui).setMessage(labels.get(i)).setPositiveButton("Повторить",(a,b)->changePending(p,0))
                .setNegativeButton("Убрать",(a,b)->changePending(p,-1)).show();
        }).show();
    }
    private void changePending(LocalStore.Pending p,int state){
        if(draining){toast("Идёт отправка, попробуйте позже");return;}
        store.change(me,p.cid,state);queueStatus();drain();
    }
    private void drain(){
        if(closed || draining || ui.offlineMode)return;
        List<LocalStore.Pending> items=store.pending(me);
        if(items.isEmpty())return;
        draining=true;
        new Thread(()->{
            try{
                for(LocalStore.Pending p:items){
                    if(closed)return;
                    if(p.failed)continue;
                    sending=p.cid;
                    try{
                        MaxPacket client=ui.client();
                        if(closed)return;
                        Map<Object,Object> outgoing=new LinkedHashMap<Object,Object>(p.msg);
                        boolean silent=Boolean.TRUE.equals(outgoing.remove("_localSilent"));
                        client.request(64,map("chatId",p.chat,"notify",!silent,"message",outgoing));
                        store.change(me,p.cid,-1);
                        poll.post(()->{if(!closed && current!=null && num(current.get("id"))==p.chat)history(current);});
                    }catch(MaxPacket.MaxError rejected){store.change(me,p.cid,1);}
                    catch(Exception network){break;}
                }
            }finally{
                sending=0;
                poll.post(()->{draining=false;if(!closed)queueStatus();});
            }
        }).start();
    }
    private void jump(Object id){
        if(messages==null)return;
        for(int i=0;i<messages.getCount();i++){
            Row r=(Row)messages.getItemAtPosition(i);
            if(String.valueOf(id).equals(String.valueOf(r.msgId))){
                messages.setSelectionFromTop(i,messages.getHeight()/4);return;
            }
        }
        Map<?,?> source=ChatExtras.obj(pinnedBar.getTag());
        for(Object item:loaded){
            Map<?,?> inner=ChatExtras.obj(ChatExtras.obj(ChatExtras.obj(item).get("link")).get("message"));
            if(String.valueOf(id).equals(String.valueOf(inner.get("id")))){source=inner;break;}
        }
        if(!String.valueOf(id).equals(String.valueOf(source.get("id")))){toast("Оригинал недоступен");return;}
        context(source);
    }
    private void context(Map<?,?> source){
        ChatExtras target=extras;
        long time=ChatTools.number(source.get("time"));
        if(time==0){toast("Исходное сообщение недоступно");return;}
        target.async(()->{
            List<?> page=ChatExtras.list(ui.client().request(49,map("chatId",target.id,"from",time,"forward",6,"backward",6,"getMessages",true)).get("messages"));
            List<Map<?,?>> ordered=new ArrayList<>();
            for(Object o:page)ordered.add(ChatExtras.obj(o));
            Collections.sort(ordered,(a,b)->Long.valueOf(messageTime(a)).compareTo(messageTime(b)));
            return ()->{
                LinearLayout pane=target.box();
                TextView selected=null;
                for(Map<?,?> m:ordered){
                    boolean match=String.valueOf(m.get("id")).equals(String.valueOf(source.get("id")));
                    TextView text=Skin.text(ui,person(ChatTools.number(m.get("sender")))+" · "+
                        DisplayTime.format("dd.MM HH:mm").format(new Date(messageTime(m)))+"\n"+
                        ChatExtras.str(m.get("text"))+" "+Attachments.preview(m),14,Skin.INK);
                    Skin.pad(text,6,8);pane.addView(text);
                    if(match){selected=text;text.setBackgroundColor(Skin.GLASS[0]);text.setTypeface(Typeface.DEFAULT_BOLD);}
                }
                if(selected==null){toast("Сообщение уже недоступно");return;}
                TextView anchor=selected;
                ScrollView scroll=target.scroll(pane);
                Skin.dialog(ui).setView(scroll).setNegativeButton("Закрыть",null).show();
                scroll.post(()->scroll.scrollTo(0,Math.max(0,anchor.getTop()-scroll.getHeight()/4)));
            };
        });
    }
}
