package ru.maxold.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.*;
import java.util.*;
import static ru.maxold.app.MaxPacket.map;

public class MainActivity extends Activity {
    private static final int PHONE = 0, CODE = 1, PASSWORD = 2, DONE = 3;
    private static final String TAG = "OldMax";
    private TextView log;
    private EditText input;
    private Button button;
    private SharedPreferences prefs;
    volatile boolean offlineMode;

    void offlineMode(boolean on){
        offlineMode=on;
        prefs.edit().putBoolean("offlineMode",on).commit();
        if(on){
            chats.stopPolling();
            stopService(new android.content.Intent(this,KeepAliveService.class));
            MaxPacket old=max;
            max=null;
            if(old!=null)new Thread(old::close).start();
        }else resumePolling();
    }
    private volatile MaxPacket max;
    private volatile int step = PHONE;
    private String smsToken, trackId, currentPhone;
    private final Handler handler = new Handler();
    private View welcome, form, actions;
    private TextView stepHint, status;
    private boolean formShown;

    private LinearLayout.LayoutParams margin() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Skin.dp(this, 10);
        return p;
    }

    /** Без пинга сервер закрывает соединение, пока ждём код. */
    private final Runnable ping = new Runnable() {
        public void run() {
            final MaxPacket c = max;
            if (!offlineMode && c != null && c.alive) new Thread(new Runnable() {
                public void run() {
                    try { c.request(1, map("interactive", true)); }
                    catch (Exception ignored) { }
                }
            }).start();
            handler.postDelayed(this, 10000);
        }
    };

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        DisplayTime.offset=getSharedPreferences("appearance",0).getInt("displayOffset",0);
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    java.io.File dir = new java.io.File(
                            android.os.Environment.getExternalStorageDirectory(), "MAXtoken");
                    dir.mkdirs();
                    java.io.PrintWriter w = new java.io.PrintWriter(
                            new java.io.FileWriter(new java.io.File(dir, "crash.txt")));
                    e.printStackTrace(w);
                    w.close();
                } catch (Throwable ignored) { }
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
        prefs = getPreferences(MODE_PRIVATE);
        Skin.load(this);
        offlineMode=prefs.contains("token") && prefs.getBoolean("offlineMode",false);

        // ---------- стартовый экран ----------
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        w.setBackgroundDrawable(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xffe6f8d8, 0xffbfe6a2, 0xff86cc5c}));
        if(Skin.metro || Skin.material || Skin.modern || Skin.dark)w.setBackgroundColor(Skin.BG);
        Skin.pad(w, 20, 22);
        w.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        w.addView(logo, new LinearLayout.LayoutParams(Skin.dp(this, 110), Skin.dp(this, 110)));
        TextView title = Skin.text(this, "OldMax", 28, Skin.INK);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(android.view.Gravity.CENTER);
        Skin.pad(title, 12, 0);
        w.addView(title);
        TextView sub = Skin.text(this, "Неофициальный клиент MAX\nдля старых Android", 14, Skin.FADED);
        sub.setGravity(android.view.Gravity.CENTER);
        w.addView(sub);
        w.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));

        LinearLayout act = new LinearLayout(this);
        act.setOrientation(LinearLayout.VERTICAL);
        Button start = Skin.button(this, "Начать общение", Skin.GREEN, 0xff3f8a2a, 17);
        start.setBackgroundDrawable(Skin.glossy(this, Skin.GREEN, 24, 0xff3f8a2a));
        start.setTextColor(0xffffffff);
        if(!Skin.metro && !Skin.modern)start.setShadowLayer(1, 0, 1, 0xff2c6a14);
        Skin.pad(start, 12, 12);
        act.addView(start, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout small = new LinearLayout(this);
        final Button qr = Skin.button(this, "По QR-коду", Skin.GLASS, 0xff5b8fc4, 12);
        Button file = Skin.button(this, "Из token.txt", Skin.GLASS, 0xff5b8fc4, 12);
        small.addView(qr, new LinearLayout.LayoutParams(0, -2, 1));
        small.addView(file, new LinearLayout.LayoutParams(0, -2, 1));
        act.addView(small, margin());
        w.addView(act, new LinearLayout.LayoutParams(-1, -2));
        status = Skin.text(this, "", 12, Skin.FADED);
        status.setGravity(android.view.Gravity.CENTER);
        Skin.pad(status, 8, 0);
        w.addView(status);
        welcome = w;
        actions = act;

        // ---------- экран ввода номера, кода и пароля ----------
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setBackgroundColor(Skin.BG);
        f.addView(Skin.bar(this, "Вход", "\u2039", new View.OnClickListener() {
            public void onClick(View v) {
                formShown = false;
                setContentView(welcome);
            }
        }, null, null));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(body, 16, 16);
        stepHint = Skin.text(this, "", 16, Skin.INK);
        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(18);
        input.setTextColor(Skin.INK);
        input.setBackgroundDrawable(Skin.glossy(this, new int[] {0xffeeeeee, 0xffffffff}, 8, 0xff7fbf6a));
        if(Skin.metro || Skin.material || Skin.modern || Skin.dark)input.setBackgroundDrawable(Skin.field(this));
        if(Skin.metro)input.setHintTextColor(Skin.FADED);
        Skin.pad(input, 8, 10);
        button = Skin.button(this, "", Skin.GREEN, 0xff3f8a2a, 16);
        Skin.pad(button, 10, 12);
        log = Skin.text(this, "", 11, Skin.FADED);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        body.addView(stepHint);
        body.addView(input, margin());
        body.addView(button, margin());
        f.addView(body);
        f.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        form = f;

        start.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                prefs.edit().remove("token").commit();
                final MaxPacket c = max;
                if (c != null) {
                    new Thread(new Runnable() {
                        public void run() { c.close(); }
                    }).start();
                    max = null;
                }
                closePhone();
                smsToken = null;
                trackId = null;
                currentPhone = null;
                formShown = true;
                setContentView(form);
                show(PHONE);
            }
        });
        file.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new Thread(new Runnable() {
                    public void run() {
                        try { loginFromFile(); }
                        catch (Exception e) { print("ОШИБКА: " + e.getMessage()); }
                    }
                }).start();
            }
        });
        if (prefs.contains("token")) {
            actions.setVisibility(View.GONE);
            status.setText("Входим…");
        }
        setContentView(welcome);

        qr.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                qr.setEnabled(false);
                new Thread(new Runnable() {
                    public void run() {
                        try { loginByQr(); }
                        catch (Exception e) { print("ОШИБКА: " + e.getMessage()); }
                        runOnUiThread(new Runnable() {
                            public void run() { qr.setEnabled(true); }
                        });
                    }
                }).start();
            }
        });

        show(prefs.contains("token") ? DONE : PHONE);
        createTokenDir();
        handler.postDelayed(ping, 10000);
        if (prefs.contains("token")) welcome.post(new Runnable() {
            public void run() { button.performClick(); }
        });

        button.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final String text = input.getText().toString().trim();
                button.setEnabled(false);
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            if(step==DONE && offlineMode && chats==null){
                                Map<?,?> cached=LocalStore.get(MainActivity.this).offline(sessionToken());
                                if(cached!=null){Chats.cached(MainActivity.this,cached);return;}
                                offlineMode=false;
                                prefs.edit().remove("offlineMode").apply();
                            }
                            act(text);
                        } catch (MaxPacket.MaxError e) {
                            print("Сервер: " + e.getMessage());
                            if ("error.profile.active.session.no2fa".equals(e.code)) {
                                print("Сервер не пускает по SMS без пароля, пока аккаунт открыт "
                                        + "на другом устройстве. Установите пароль для входа в официальном "
                                        + "MAX и запросите новый код, либо войдите по QR.");
                            }
                            if ("FAIL_LOGIN_TOKEN".equals(e.code) && step == DONE) {
                                prefs.edit().remove("token").commit();
                                show(PHONE);
                            }
                            if ("error.code.attempt.limit".equals(e.code)
                                    && (step == CODE || step == PASSWORD)) {
                                smsToken = null;
                                trackId = null;
                                show(PHONE);
                                print("Код устарел. Запросите новый и вводите сразу, не ждите.");
                            }
                        } catch (Exception e) {
                            if(step==DONE && e instanceof java.io.IOException && chats==null){
                                Map<?,?> cached=LocalStore.get(MainActivity.this).offline(sessionToken());
                                if(cached!=null){Chats.cached(MainActivity.this,cached);return;}
                            }
                            print("ОШИБКА: " + e);
                        }
                        runOnUiThread(new Runnable() {
                            public void run() { button.setEnabled(true); }
                        });
                    }
                }).start();
            }
        });
    }

    @Override
    protected void onDestroy() {
        if(stopMedia!=null)stopMedia.run();
        if(ringing!=null)ringing.clear();
        handler.removeCallbacks(ping);
        if (chats != null) chats.shutdown();
        stopService(new android.content.Intent(this, KeepAliveService.class));
        final MaxPacket c = max;
        if (c != null) new Thread(new Runnable() {
            public void run() { c.close(); }
        }).start();
        super.onDestroy();
    }

    private PhoneLogin phone;

    private void closePhone() {
        final PhoneLogin p = phone;
        phone = null;
        if (p != null) new Thread(new Runnable() {
            public void run() { p.close(); }
        }).start();
    }

    private void act(String text) throws Exception {
        Log.d(TAG, "act step=" + step);
        if (step == PHONE) {
            String digits = text.replaceAll("[^0-9]", "");
            if (digits.length() < 5) {
                print("Введите номер телефона");
                return;
            }
            String number = text.replaceAll("[^0-9+]", "");
            if (!number.startsWith("+")) number = "+" + number;
            // каждый запрос кода идёт по новому чистому соединению
            closePhone();
            if (max != null) {
                max.close();
                max = null;
            }
            phone = new PhoneLogin(this, prefs);
            print("Соединение установлено");
            currentPhone = number;
            String summary = phone.requestCode(number);
            print("Код отправлен на " + number);
            if (summary.length() > 0) print("Ответ сервера: " + summary);
            show(CODE);
        } else if (step == CODE) {
            if (phone == null || !phone.alive()) {
                show(PHONE);
                print("Связь оборвалась, запросите код заново");
                return;
            }
            if (text.length() == 0) {
                print("Пробуем переотправить SMS…");
                try {
                    phone.resend();
                    print("SMS отправлена повторно");
                } catch (MaxPacket.MaxError e) {
                    print("Переотправка не удалась: " + e.getMessage());
                }
                return;
            }
            Map<?, ?> r = phone.confirm(text);
            String[] hint = new String[1];
            if (phone.needsPassword(r, hint)) {
                if (hint[0] != null) print("Подсказка: " + hint[0]);
                show(PASSWORD);
            } else {
                finishPhone(r);
            }
        } else if (step == PASSWORD) {
            if (text.length() == 0) {
                print("Введите пароль");
                return;
            }
            if (phone != null && phone.alive()) {
                finishPhone(phone.password(text));
            } else {
                // пароль после входа по QR: соединение уже в max
                finishAuth(max.request(115, map("trackId", trackId, "password", text)));
            }
        } else {
            if (max == null || !max.alive) {
                String id = prefs.getString("deviceId", null);
                if (id == null) {
                    id = UUID.randomUUID().toString();
                    prefs.edit().putString("deviceId", id).commit();
                }
                max = new MaxPacket(this, id, prefs.getBoolean("web", false));
                print("Соединение установлено");
            }
            login();
        }
    }

    /** Успешный вход по номеру: запоминаем токен вместе с deviceId, под которым он выдан. */
    private void finishPhone(Map<?, ?> r) throws Exception {
        Map<?, ?> attrs = (Map<?, ?>) r.get("tokenAttrs");
        Map<?, ?> login = attrs == null ? null : (Map<?, ?>) attrs.get("LOGIN");
        if (login == null) {
            print("Токена нет, поля ответа: " + r.keySet());
            return;
        }
        prefs.edit().putString("token", (String) login.get("token"))
                .putString("deviceId", phone.deviceId).putBoolean("web", true).commit();
        max = phone.conn;      // продолжаем на том же соединении, как раньше
        phone = null;
        show(DONE);
        login();
    }

    private java.io.File tokenDir() {
        return new java.io.File(android.os.Environment.getExternalStorageDirectory(), "MAXtoken");
    }

    /** Создаёт папку и сообщает о файле системе, иначе по USB её может быть не видно. */
    private void createTokenDir() {
        try {
            java.io.File dir = tokenDir();
            dir.mkdirs();
            java.io.File note = new java.io.File(dir, "readme.txt");
            java.io.FileOutputStream o = new java.io.FileOutputStream(note);
            try { o.write("Put token.txt here".getBytes("UTF-8")); } finally { o.close(); }
            android.media.MediaScannerConnection.scanFile(this,
                    new String[] {note.getAbsolutePath()}, null, null);
            print("Папка для токена: " + dir);
        } catch (Exception e) {
            print("Не удалось создать папку: " + e.getMessage());
        }
    }

    /** token.txt: первая строка token, вторая deviceId из веб-версии. */
    private synchronized void loginFromFile() throws Exception {
        java.io.File f = new java.io.File(tokenDir(), "token.txt");
        if (!f.exists()) { print("Нет файла " + f); return; }
        java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
        String token, id;
        try {
            token = r.readLine();
            id = r.readLine();
        } finally { r.close(); }
        if (token == null || id == null) { print("В файле должно быть две строки"); return; }
        token = token.replace("\uFEFF", "").replace("\"", "").trim();
        id = id.replace("\"", "").trim();
        prefs.edit().putString("token", token).putString("deviceId", id)
                .putBoolean("web", true).commit();
        if (max != null) max.close();
        max = null;
        show(DONE);
        f.delete();
        act("");
    }

    private android.app.AlertDialog qrDialog;
    private volatile boolean qrCancelled;

    private void loginByQr() throws Exception {
        if (max != null) max.close();
        String id = UUID.randomUUID().toString();
        prefs.edit().putString("deviceId", id).putBoolean("web", true).remove("token").commit();
        show(PHONE);
        max = new MaxPacket(this, id, true);
        Map<?, ?> r = max.request(288, map());
        String link = (String) r.get("qrLink");
        String track = (String) r.get("trackId");
        if (link == null || track == null) { print("Нет QR, поля ответа: " + r.keySet()); return; }
        showQr(link);
        try {
            long end = System.currentTimeMillis() + 120000;
            while (!qrCancelled && System.currentTimeMillis() < end) {
                Thread.sleep(3000);
                Map<?, ?> status = (Map<?, ?>) max.request(289, map("trackId", track)).get("status");
                if (status != null && Boolean.TRUE.equals(status.get("loginAvailable"))) {
                    Map<?, ?> done = max.request(291, map("trackId", track));
                    Map<?, ?> challenge = (Map<?, ?>) done.get("passwordChallenge");
                    if (challenge != null) {
                        trackId = (String) challenge.get("trackId");
                        show(PASSWORD);
                        print("Введите пароль аккаунта");
                    } else finishAuth(done);
                    return;
                }
            }
            print("QR-вход отменён или код устарел");
        } finally {
            runOnUiThread(new Runnable() {
                public void run() {
                    if (qrDialog != null && qrDialog.isShowing()) qrDialog.dismiss();
                }
            });
        }
    }

    private void showQr(String link) throws Exception {
        int size = Math.min(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels) * 4 / 5;
        com.google.zxing.common.BitMatrix m = new com.google.zxing.qrcode.QRCodeWriter()
                .encode(link, com.google.zxing.BarcodeFormat.QR_CODE, size, size);
        int w = m.getWidth(), h = m.getHeight();
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) px[y * w + x] = m.get(x, y) ? 0xff000000 : 0xffffffff;
        final android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(px, w, h,
                android.graphics.Bitmap.Config.RGB_565);
        qrCancelled = false;
        runOnUiThread(new Runnable() {
            public void run() {
                ImageView image = new ImageView(MainActivity.this);
                image.setImageBitmap(bmp);
                image.setBackgroundColor(0xffffffff);
                qrDialog = new android.app.AlertDialog.Builder(MainActivity.this)
                        .setView(image).create();
                qrDialog.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                    public void onCancel(android.content.DialogInterface d) { qrCancelled = true; }
                });
                qrDialog.show();
            }
        });
    }

    // Принимаем и LOGIN, и REGISTER — как в Lovit-iOS.
    private void finishAuth(Map<?, ?> r) throws Exception {
        if (r.get("error") != null) throw new MaxPacket.MaxError(r);
        Map<?, ?> attrs = (Map<?, ?>) r.get("tokenAttrs");
        Map<?, ?> entry = null;
        if (attrs != null) {
            entry = (Map<?, ?>) attrs.get("LOGIN");
            if (entry == null) entry = (Map<?, ?>) attrs.get("REGISTER");
        }
        if (entry == null) { print("Токена нет, поля ответа: " + r.keySet()); return; }
        String token = (String) entry.get("token");
        if (token == null || token.isEmpty()) { print("Пустой токен в ответе"); return; }
        prefs.edit().putString("token", token).commit();
        show(DONE);
        login();
    }

    Chats chats;
    private Snow snow;
    boolean snowEnabled(){return getSharedPreferences("appearance",0).getBoolean("snow",false);}
    void showChatsView(View view){
        snow=null;
        setContentView(view);
        updateSnow();
    }
    void updateSnow(){
        if(snow!=null && snow.getParent()!=null)((android.view.ViewGroup)snow.getParent()).removeView(snow);
        snow=null;
        if(!snowEnabled())return;
        snow=new Snow(this);
        addContentView(snow,new android.view.ViewGroup.LayoutParams(-1,-1));
    }
    private float swipeX,swipeY;
    private boolean swiping;

    interface Invitation { void resume(android.content.Intent intent); void clear(); }
    Invitation ringing;
    Runnable stopMedia;
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){
        return Micro.volume(this,e) || super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
        if(Skin.metro && motion()!=0)Metro.touch(getWindow().getDecorView(),e);
        int action=e.getAction();
        if(action==android.view.MotionEvent.ACTION_DOWN){
            swiping=Skin.metro && chats!=null && chats.canSwipe() && e.getY()>Skin.dp(this,50);
            swipeX=e.getX();swipeY=e.getY();
        }
        if(e.getPointerCount()!=1 || Math.abs(e.getY()-swipeY)>Skin.dp(this,35)
                || e.getEventTime()-e.getDownTime()>500)swiping=false;
        if(swiping && action==android.view.MotionEvent.ACTION_UP && chats!=null
                && chats.canSwipe() && Math.abs(e.getX()-swipeX)>Skin.dp(this,78)){
            swiping=false;
            android.view.MotionEvent cancel=android.view.MotionEvent.obtain(e);
            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);cancel.recycle();
            chats.swipeTab(e.getX()<swipeX?1:-1);
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    String sessionToken(){ return prefs.getString("token",""); }

    @Override protected void onNewIntent(android.content.Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        if(intent.hasExtra("answerCall") || intent.hasExtra("openCall")){
            if(foreground && ringing!=null)ringing.resume(intent);
            return;
        }
        if(chats!=null)chats.notification(intent);
    }

    volatile boolean foreground = true;

    boolean notifyOn() { return prefs.getBoolean("notify", false); }

    void setNotify(boolean on) {
        prefs.edit().putBoolean("notify", on).commit();
        android.content.Intent service = new android.content.Intent(this, KeepAliveService.class);
        if (on && !offlineMode) startService(service);
        else stopService(service);
    }

    /** Системное уведомление о новом сообщении, когда приложение свёрнуто. */
    void notifyMessage(String who,String text){notifyMessage(who,text,"update",0,false);}

    void notifyMessage(String who, String text, String chatId, long uid, boolean muted) {
        if (!notifyOn()) return;
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            android.app.Notification n = new android.app.Notification(R.drawable.icon,
                    who + ": " + text, System.currentTimeMillis());
            android.content.Intent open = new android.content.Intent(this, MainActivity.class);
            String tag=uid+"/"+chatId;
            open.setAction("ru.maxold.app.CHAT."+tag);
            open.putExtra("chat",chatId).putExtra("uid",uid);
            open.setFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            android.app.PendingIntent target=android.app.PendingIntent.getActivity(this,0,open,android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            Notes.info(n,this,who,text,target);
            if(getSharedPreferences("appearance",0).getBoolean("expanded",false)){
                if(android.os.Build.VERSION.SDK_INT>=16)n=Notes.expanded(this,n,who,text,target);
                else Notes.twoLines(this,n,who,text);
            }
            n.flags |= android.app.Notification.FLAG_AUTO_CANCEL;
            n.defaults |= android.app.Notification.DEFAULT_LIGHTS;
            if(!muted)n.defaults |= android.app.Notification.DEFAULT_SOUND;
            nm.notify(tag,2,n);
        } catch (Exception e) {
            android.util.Log.w("OldMax", "Не удалось показать уведомление", e);
        }
    }

    int motion() {
        if(Micro.lowMemory(this))return 0;
        int level = prefs.getInt("motion",prefs.contains("anim") ? (prefs.getBoolean("anim",false) ? 2 : 0) : 1);
        return Math.max(0,Math.min(2,level));
    }

    void setMotion(int level) { prefs.edit().putInt("motion",level).apply(); }

    void logout() {
        offlineMode=false;
        prefs.edit().remove("offlineMode").apply();
        if(chats!=null)chats.shutdown();
        try { LocalStore.get(this).reset(); } catch(Exception ignored){}
        ((android.app.NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancelAll();
        prefs.edit().remove("token").putBoolean("web", false).commit();
        final MaxPacket c = max;
        if (c != null) new Thread(new Runnable() {
            public void run() { c.close(); }
        }).start();
        finish();
        startActivity(new android.content.Intent(this, MainActivity.class));
    }

    @Override
    protected void onActivityResult(int request, int result, android.content.Intent data) {
        if(request==85 && chats!=null){chats.wallpaperPicked(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if((request==83||request==84) && chats!=null){
            chats.storyPicked(result==RESULT_OK && data!=null?data.getData():null,request==84);return;
        }
        if(request>=80 && request<=82 && chats!=null){
            ChatExtras target=chats.picker;
            chats.picker=null;
            if(target!=null)target.result(request,result==RESULT_OK && data!=null?data.getData():null);
            return;
        }
        if (request == 79 && chats != null) {
            chats.avatarPicked(result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request == 77 && result == RESULT_OK && data != null && chats != null) {
            chats.picked(data.getData());
        }
        if (request == 78 && result == RESULT_OK && data != null && chats != null) {
            chats.pickedFile(data.getData());
        }
    }

    void print(final String s) {
        Log.d(TAG, "print: " + s);
        runOnUiThread(new Runnable() {
            public void run() {
                log.append(s + "\n");
                if (!s.startsWith("Папка")) status.setText(s);
                if (s.startsWith("Сервер") || s.startsWith("ОШИБКА")) actions.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (chats != null) {
            if (!chats.back()) {
                // с уведомлениями только сворачиваемся: закрытие остановило бы проверку
                if (notifyOn()) moveTaskToBack(true);
                else super.onBackPressed();
            }
            return;
        }
        if (formShown) {
            formShown = false;
            setContentView(welcome);
            return;
        }
        super.onBackPressed();
    }

    /** Живое соединение: после обрыва подключается и входит заново. */
    synchronized MaxPacket client() throws Exception {
        if(offlineMode)throw new java.io.IOException("Включён офлайн-режим");
        if (max == null || !max.alive) {
            max = new MaxPacket(this, prefs.getString("deviceId", ""),
                    prefs.getBoolean("web", false));
            signIn();
        }
        return max;
    }

    private int limitIndex;

    private Map<?, ?> signIn() throws Exception {
        int[] limits = {100, 40, 20};
        limitIndex = Math.max(limitIndex, prefs.getInt("chatLimitIdx", 0));
        while (true) {
            try {
                return max.request(19, map("token", prefs.getString("token", ""),
                        "interactive", true, "chatsCount", limits[limitIndex], "chatsSync", 0,
                        "contactsSync", 0, "presenceSync", 0, "draftsSync", 0));
            } catch (MaxPacket.MaxError e) {
                // сервер отвечает [internal], если chatsCount слишком велик: уменьшаем и запоминаем
                if (limitIndex + 1 >= limits.length || !"internal".equals(e.code)) throw e;
                limitIndex++;
                prefs.edit().putInt("chatLimitIdx", limitIndex).commit();
            }
        }
    }

    /** Свежий список чатов с сервера для автообновления. */
    synchronized Map<?, ?> freshLogin() throws Exception {
        client();
        return signIn();
    }

    @Override
    protected void onPause() {
        if(stopMedia!=null)stopMedia.run();
        super.onPause();
        foreground = false;
        if (chats != null && !notifyOn()) chats.stopPolling();
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        Micro.apply(this);
        if(ringing!=null)ringing.resume(getIntent());
        try {
            ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(1);
        } catch (Exception ignored) {
            // нечего убирать
        }
        resumePolling();
        if (!offlineMode && chats != null) Update.check(this);
    }

    void resumePolling() {
        if (offlineMode || chats == null || isFinishing()) return;
        if (foreground || notifyOn()) chats.startPolling();
        if (notifyOn()) {
            startService(new android.content.Intent(this, KeepAliveService.class));
        }
    }

    private void login() throws Exception {
        Chats.open(this, signIn());
    }

    private void show(final int s) {
        final boolean changed = (step != s);
        step = s;
        runOnUiThread(new Runnable() {
            public void run() {
                String[] hints = {"Телефон, +7...", "Код из SMS", "Пароль", ""};
                String[] titles = {"Получить код", "Проверить код", "Войти", "Войти по токену"};
                String[] texts = {"Введите номер телефона", "Введите код из SMS",
                        "Введите пароль аккаунта", "Входим…"};
                if (changed) input.setText("");
                input.setHint(hints[s]);
                input.setInputType(s == PHONE ? InputType.TYPE_CLASS_PHONE
                        : s == CODE ? InputType.TYPE_CLASS_NUMBER
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                input.setVisibility(s == DONE ? View.GONE : View.VISIBLE);
                button.setText(titles[s]);
                stepHint.setText(texts[s]);
                if (s == PHONE) actions.setVisibility(View.VISIBLE);
                if (s == CODE || s == PASSWORD) {
                    formShown = true;
                    if (form.getParent() == null) setContentView(form);
                }
            }
        });
    }
}
