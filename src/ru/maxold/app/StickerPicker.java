package ru.maxold.app;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import static ru.maxold.app.ChatExtras.*;
import static ru.maxold.app.MaxPacket.map;

final class StickerPicker {
    final ChatExtras x;
    final MainActivity ui;
    final LinkedHashMap<Long,Map<?,?>> recent=new LinkedHashMap<>();
    final LinkedHashSet<Long> packs=new LinkedHashSet<>();
    StickerPicker(ChatExtras x){this.x=x;ui=x.ui;}
    List<?> fetch(String type,List<?> ids) throws Exception {
        if(ids.isEmpty())return Collections.emptyList();
        return list(ui.client().request(28,map("type",type,"ids",ids)).get(type.equals("STICKER")?"stickers":"stickerSets"));
    }
    final Set<Long> mine=new HashSet<>();
    void fromSticker(long id){
        x.async(()->{
            List<?> matches=fetch("STICKER",Collections.singletonList(id));
            long set=matches.isEmpty()?0:num(obj(matches.get(0)).get("setId"));
            if(set==0)throw new java.io.IOException("Набор не найден");
            List<?> found=fetch("STICKER_SET",Collections.singletonList(set));
            if(found.isEmpty())throw new java.io.IOException("Набор недоступен");
            Map<?,?> pack=obj(found.get(0));
            for(Object section:list(ui.client().request(27,map("type","FAVORITE_STICKER","sync",0)).get("sections"))){
                Map<?,?> group=obj(section);
                if("FAVORITE_STICKER_SETS".equals(group.get("id")))
                    for(Object v:list(group.get("stickerSets")))mine.add(num(v));
            }
            return ()->packMenu(pack);
        });
    }
    void packMenu(Map<?,?> pack){
        long id=num(pack.get("id"));
        boolean remove=mine.contains(id);
        String title=str(pack.get("name"));
        Skin.dialog(ui).setTitle(title).setItems(new String[]{"Посмотреть стикеры",remove?"Убрать из моих":"Добавить в мои"},(d,i)->{
            if(i==0){grid(title,list(pack.get("stickers")),0);return;}
            if(id==0)return;
            x.confirm((remove?"Убрать набор из избранного MAX?":"Добавить набор в избранное MAX?"),()->x.async(()->{
                Map<?,?> response=ui.client().request(remove?259:29,remove?
                    map("type","FAVORITE_STICKER_SET","ids",Collections.singletonList(id)):
                    map("type","FAVORITE_STICKER_SET","id",id));
                if(!Boolean.TRUE.equals(response.get("success")))throw new java.io.IOException("MAX не подтвердил изменение");
                return ()->x.note(remove?"Набор убран":"Набор добавлен");
            }));
        }).show();
    }
    void open(){
        x.note("Загружаю наборы…");
        x.async(()->{
            for(String type:new String[]{"STICKER","FAVORITE_STICKER"}){
                try{
                    for(Object section:list(ui.client().request(27,map("type",type,"sync",0)).get("sections"))){
                        Map<?,?> group=obj(section);
                        for(Object item:list(group.get("recentsList"))){
                            Map<?,?> sticker=obj(item);
                            if(num(sticker.get("id"))!=0)recent.put(num(sticker.get("id")),sticker);
                        }
                        for(Object id:list(group.get("stickerSets")))if(num(id)!=0){
                            packs.add(num(id));
                            if("FAVORITE_STICKER_SETS".equals(group.get("id")))mine.add(num(id));
                        }
                    }
                }catch(Exception e){if(packs.isEmpty() && recent.isEmpty() && type.equals("FAVORITE_STICKER"))throw e;}
            }
            LinkedHashSet<Long> orderedPacks=new LinkedHashSet<>(mine);
            orderedPacks.addAll(packs);packs.clear();packs.addAll(orderedPacks);
            List<Long> local=local();
            if(!local.isEmpty())try{
                Map<Long,Map<?,?>> ordered=new LinkedHashMap<>();
                for(Object st:fetch("STICKER",local))ordered.put(num(obj(st).get("id")),obj(st));
                for(Long id:local)if(ordered.containsKey(id))recent.put(id,ordered.get(id));
                LinkedHashMap<Long,Map<?,?>> sorted=new LinkedHashMap<>();
                for(Long id:local)if(recent.containsKey(id))sorted.put(id,recent.get(id));
                sorted.putAll(recent);recent.clear();recent.putAll(sorted);
            }catch(Exception ignored){}
            return ()->{if(packs.isEmpty() && recent.isEmpty())x.note("Нет доступных стикеров");
                else if(packs.isEmpty())grid("Недавние",new ArrayList<>(recent.values()),0);
                else sets(0);};
        });
    }
    List<Long> local(){
        List<Long> ids=new ArrayList<>();
        for(String s:x.owner.pins.getString("stickers","").split(","))if(num(s)!=0)ids.add(num(s));
        return ids;
    }
    void sets(int start){
        x.async(()->{
            int end=Math.min(start+20,packs.size());
            List<?> sets=fetch("STICKER_SET",new ArrayList<>(packs).subList(start,end));
            List<String> labels=new ArrayList<>();
            if(!recent.isEmpty())labels.add("Недавние");
            for(Object set:sets)labels.add((mine.contains(num(obj(set).get("id")))?"★ ":"")+str(obj(set).get("name"))+" · "+list(obj(set).get("stickers")).size());
            if(end<packs.size())labels.add("Другие наборы →");
            return ()->Skin.dialog(ui).setTitle("Стикеры").setItems(labels.toArray(new String[0]),(d,i)->{
                if(!recent.isEmpty() && i==0){grid("Недавние",new ArrayList<>(recent.values()),0);return;}
                int index=recent.isEmpty()?i:i-1;
                if(index==sets.size()){sets(end);return;}
                grid(labels.get(i),list(obj(sets.get(index)).get("stickers")),0);
            }).show();
        });
    }
    void grid(String title,List<?> items,int start){
        if(items.isEmpty()){x.note("Набор пуст");return;}
        x.async(()->{
            int end=Math.min(items.size(),start+12);
            List<?> page=items.subList(start,end);
            List<?> stickers=page.get(0) instanceof Map?page:fetch("STICKER",page);
            return ()->{
                LinearLayout pane=x.box();
                AlertDialog dialog=Skin.dialog(ui).setTitle(title).setView(x.scroll(pane)).create();
                LinearLayout line=null;
                int count=0;
                for(Object value:stickers){
                    Map<?,?> sticker=obj(value);
                    long id=num(sticker.get("id"));
                    String url=str(sticker.get("url"));
                    if(id==0 || url.isEmpty())continue;
                    if(count++%3==0){line=new LinearLayout(ui);pane.addView(line);}
                    ImageView image=new ImageView(ui);
                    image.setImageResource(android.R.drawable.ic_menu_gallery);
                    Photos.avatar(ui,url,image);
                    line.addView(image,new LinearLayout.LayoutParams(0,Skin.dp(ui,74),1));
                    image.setOnLongClickListener(v->{
                        dialog.dismiss();
                        if(x.active())fromSticker(id);
                        return true;
                    });
                    image.setOnClickListener(v->{
                        dialog.dismiss();
                        if(!x.active())return;
                        List<Long> ids=local();ids.remove(Long.valueOf(id));ids.add(0,id);
                        x.owner.pins.edit().putString("stickers",android.text.TextUtils.join(",",ids.subList(0,Math.min(ids.size(),24)))).apply();
                        x.send("",map("_type","STICKER","stickerId",id));
                    });
                }
                if(count==0)pane.addView(Skin.text(ui,"Нет доступных превью",13,Skin.INK));
                if(end<items.size())pane.addView(x.button("Далее →",()->{dialog.dismiss();grid(title,items,end);}));
                if(start>0)pane.addView(x.button("← Назад",()->{dialog.dismiss();grid(title,items,start-12);}));
                if(!packs.isEmpty())pane.addView(x.button("Наборы",()->{dialog.dismiss();sets(0);}));
                dialog.show();
            };
        });
    }
}
