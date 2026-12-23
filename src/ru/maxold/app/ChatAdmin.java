package ru.maxold.app;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.net.Uri;
import android.view.View;
import android.widget.*;
import java.util.*;
import static ru.maxold.app.MaxPacket.map;

/** Информация о чате (48), участники (59), правки (55) и роли (77). */
final class ChatAdmin {
    private final MainActivity ui;
    private final Chats chats;
    private final Object id;
    private final long me;
    private Map<?,?> info;
    private final Set<Long> admins = new HashSet<Long>();
    private final List<Long> pages = new ArrayList<Long>();
    private long owner;
    private boolean busy;

    ChatAdmin(MainActivity ui, Chats chats, Map<?,?> chat, long me) {
        this.ui = ui;
        this.chats = chats;
        this.id = chat.get("id");
        this.me = me;
        info = chat;
    }

    private abstract class Task {
        abstract Map<?,?> request() throws Exception;
        abstract void done(Map<?,?> response);
    }

    private void run(String title, final Task task) {
        if (busy || !chats.active(this)) return;
        busy = true;
        final ProgressDialog wait = ProgressDialog.show(ui,null,title,true,false);
        new Thread(new Runnable() {
            public void run() {
                Map<?,?> answer = null;
                String error = "Нет ответа от MAX. Проверьте соединение и состояние чата.";
                try {
                    answer = task.request();
                } catch (MaxPacket.MaxError e) {
                    error = "MAX отклонил запрос (" + e.code + "). Проверьте права в чате.";
                } catch (OutOfMemoryError e) {
                    error = "Недостаточно памяти. Выберите фото поменьше.";
                } catch (Exception e) {
                    android.util.Log.w("OldMax","Управление: " + e.getClass().getSimpleName());
                }
                final Map<?,?> result = answer;
                final String message = error;
                ui.runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        if (!ui.isFinishing()) wait.dismiss();
                        if (!chats.active(ChatAdmin.this)) return;
                        if (result == null) toast(message);
                        else task.done(result);
                    }
                });
            }
        }).start();
    }

    private void toast(String message) { Toast.makeText(ui,message,Toast.LENGTH_LONG).show(); }
    private String text(String key) { return info.get(key) == null ? "" : String.valueOf(info.get(key)); }
    private static long number(Object value) { return ChatTools.number(value); }
    private boolean canManage() { return me != 0 && (owner == me || admins.contains(me)); }

    void open() {
        run("Загружаю сведения…",new Task() {
            Map<?,?> request() throws Exception {
                return ui.client().request(48,map("chatIds",Collections.singletonList(id)));
            }
            void done(Map<?,?> response) {
                Object list = response.get("chats");
                if (list instanceof List) for (Object value : (List<?>)list) {
                    if (!(value instanceof Map)) continue;
                    Map<?,?> chat = (Map<?,?>)value;
                    if (!id.equals(chat.get("id"))) continue;
                    info = chat;
                    owner = number(chat.get("owner"));
                    admins.clear();
                    Object raw = chat.get("admins");
                    if (raw instanceof List) for (Object member : (List<?>)raw)
                        admins.add(number(member instanceof Map ? ((Map<?,?>)member).get("id") : member));
                    Object permissions = chat.get("adminParticipants");
                    if (permissions instanceof Map) for (Object key : ((Map<?,?>)permissions).keySet())
                        admins.add(number(key));
                    chats.chatUpdated(ChatAdmin.this,chat);
                    panel();
                    return;
                }
                toast("Сведения о чате недоступны");
            }
        });
    }

    private void panel() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Skin.BG);
        Skin.pad(box,8,10);
        String photo = Attachments.first(info,"baseIconUrl","iconUrl");
        if (photo != null) {
            ImageView image = new ImageView(ui);
            Photos.avatar(ui,photo,image);
            int size = Skin.dp(ui,54);
            box.addView(image,new LinearLayout.LayoutParams(-1,size));
        }
        String description = text("description");
        TextView detail = Skin.text(ui,description.length() == 0 ? "Без описания" : description,14,Skin.INK);
        Skin.pad(detail,7,3);
        box.addView(detail);
        final ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        final AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(text("title")).setView(scroll)
                .setNegativeButton("Закрыть",null).create();
        String count = text("participantsCount");
        String[] actions = {"Участники" + (count.isEmpty() ? "" : " · " + count),
                "Изменить название","Изменить описание","Сменить фото"};
        for (int i = 0; i < (canManage() ? actions.length : 1); i++) {
            final int choice = i;
            Button b = Skin.button(ui,actions[i],i == 0 ? Skin.GREEN : Skin.GLASS,0xff5b8fc4,14);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dialog.dismiss();
                    if (choice == 0) { pages.clear(); members(0); }
                    else if (choice == 3) chats.chooseAvatar(ChatAdmin.this);
                    else edit(choice == 1);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
            lp.topMargin = Skin.dp(ui,4);
            box.addView(b,lp);
        }
        dialog.show();
        Motion.lift(scroll,ui.motion(),false);
    }

    private void edit(final boolean title) {
        final EditText field = new EditText(ui);
        field.setSingleLine(title);
        if (!title) { field.setMaxLines(5); field.setMinLines(2); }
        final String old = text(title ? "title" : "description");
        field.setText(old);
        field.setSelection(field.length());
        final AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(title ? "Название" : "Описание")
                .setView(field).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String value = field.getText().toString().trim();
                if (title && value.isEmpty()) { field.setError("Введите название"); return; }
                dialog.dismiss();
                if (!value.equals(old)) update(title ? "theme" : "description",value,null);
            }
        });
    }

    void avatar(final Uri uri) {
        if (uri == null || !canManage()) return;
        new AlertDialog.Builder(ui).setTitle("Сменить фото?")
            .setMessage("Новое фото будет видно в чате «" + text("title") + "».")
            .setPositiveButton("Сменить",new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d,int which) { update("photoToken",null,uri); }
            }).setNegativeButton("Отмена",null).show();
    }

    private void update(final String key, final String value, final Uri image) {
        if (!canManage()) return;
        run("Сохраняю…",new Task() {
            Map<?,?> request() throws Exception {
                String newValue = image == null ? value : chats.uploadPhoto(image);
                return ui.client().request(55,map("chatId",id,key,newValue));
            }
            void done(Map<?,?> result) {
                if (image != null) Photos.clear();
                open();
            }
        });
    }

    private static String displayName(Map<?,?> contact) {
        Object names = contact.get("names");
        if (names instanceof List) for (Object n : (List<?>)names) {
            if (!(n instanceof Map)) continue;
            Map<?,?> entry = (Map<?,?>)n;
            String name = Attachments.first(entry,"name","firstName");
            if (name != null) return name;
        }
        String fallback = Attachments.first(contact,"name","firstName");
        return fallback != null ? fallback : "ID " + contact.get("id");
    }

    private void members(final long marker) {
        run("Загружаю участников…",new Task() {
            Map<?,?> request() throws Exception {
                return ui.client().request(59,map("type","MEMBER","chatId",id,"marker",marker,"count",30));
            }
            void done(Map<?,?> response) {
                final List<String> labels = new ArrayList<String>();
                final List<Long> ids = new ArrayList<Long>();
                Object raw = response.get("members");
                if (raw instanceof List) for (Object item : (List<?>)raw) {
                    if (!(item instanceof Map)) continue;
                    Object obj = ((Map<?,?>)item).get("contact");
                    if (!(obj instanceof Map)) continue;
                    Map<?,?> contact = (Map<?,?>)obj;
                    long who = number(contact.get("id"));
                    if (who <= 0 || ids.contains(who)) continue;
                    String role = who == owner ? " · владелец" : admins.contains(who) ? " · админ" : "";
                    ids.add(who);
                    labels.add(displayName(contact) + (who == me ? " · вы" : "") + role);
                }
                if (labels.isEmpty()) { toast("Список пуст или недоступен"); return; }
                final long next = number(response.get("marker"));
                AlertDialog.Builder list = new AlertDialog.Builder(ui)
                    .setTitle("Участники · " + (pages.size()+1))
                    .setItems(labels.toArray(new String[0]),new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog,int i) {
                            person(ids.get(i),labels.get(i));
                        }
                    }).setNegativeButton("Закрыть",null);
                if (!pages.isEmpty()) list.setNeutralButton("Назад",new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d,int index) { members(pages.remove(pages.size()-1)); }
                });
                if (next != 0 && next != marker && !pages.contains(next))
                    list.setPositiveButton("Ещё",new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d,int index) { pages.add(marker); members(next); }
                    });
                list.show();
            }
        });
    }

    private void person(final long who,final String name) {
        final boolean isAdmin = admins.contains(who);
        AlertDialog.Builder options = new AlertDialog.Builder(ui).setTitle(name)
                .setNegativeButton("Закрыть",null);
        if (!canManage() || who == me || who == owner || (isAdmin && me != owner)) {
            options.setMessage("ID " + who).show();
            return;
        }
        options.setItems(isAdmin ? new String[]{"Снять права администратора"} :
                new String[]{"Назначить администратором","Удалить из чата"},
                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d,int which) {
                        if (isAdmin) confirm(who,name,"Снять права администратора",true,0);
                        else if (which == 1) confirm(who,name,"Удалить из чата",false,0);
                        else rights(who,name);
                    }
                }).show();
    }

    private void rights(final long who, final String name) {
        final boolean channel = "CHANNEL".equals(info.get("type"));
        final int[] bits = {2,8,16,128,4,256,512,1024};
        final String[] all = {"Участники","Изменение профиля чата","Закрепление сообщений",
                "Пригласительная ссылка","Назначение админов","Публикация","Правка публикаций","Удаление публикаций"};
        final String[] labels = Arrays.copyOf(all,channel ? all.length : 5);
        final boolean[] chosen = new boolean[labels.length];
        final AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("Права · " + name)
            .setMultiChoiceItems(labels,chosen,new DialogInterface.OnMultiChoiceClickListener() {
                public void onClick(DialogInterface d,int which,boolean checked) { chosen[which] = checked; }
            }).setNegativeButton("Отмена",null).setPositiveButton("Далее",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int mask = 0;
                StringBuilder summary = new StringBuilder("Назначить администратором");
                for (int i=0;i<chosen.length;i++) if (chosen[i]) {
                    mask |= bits[i];
                    summary.append("\n• ").append(labels[i]);
                }
                if (mask == 0) { toast("Выберите хотя бы одно право"); return; }
                dialog.dismiss();
                confirm(who,name,summary.toString(),true,mask);
            }
        });
    }

    private void confirm(final long who,String name,String action,final boolean role,final int rights) {
        new AlertDialog.Builder(ui).setTitle(name).setMessage("«" + text("title") + "» · ID " + who + "\n" + action)
            .setNegativeButton("Отмена",null)
            .setPositiveButton(!role ? "Удалить" : rights == 0 ? "Снять права" : "Назначить",
                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog,int index) {
                        if (!canManage() || who == me || who == owner || who <= 0) return;
                        run("Обновляю участников…",new Task() {
                            Map<?,?> request() throws Exception {
                                Map<String,Object> data = map("chatId",id,"userIds",Collections.singletonList(who),
                                        "operation",rights == 0 ? "remove" : "add");
                                if (role) data.put("type","ADMIN");
                                else data.put("cleanMsgPeriod",0);
                                if (rights != 0) data.put("permissions",rights);
                                return ui.client().request(77,data);
                            }
                            void done(Map<?,?> response) { open(); }
                        });
                    }
                }).show();
    }
}
