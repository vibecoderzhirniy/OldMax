package ru.maxold.app;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
import java.io.*;
import static ru.maxold.app.MaxPacket.map;

/** Private bounded snapshots. Only the current account owns this database. */
final class LocalStore extends SQLiteOpenHelper {
    private static LocalStore instance;
    static synchronized LocalStore get(Context c){
        if(instance==null)instance=new LocalStore(c.getApplicationContext());
        return instance;
    }
    LocalStore(Context c){super(c,"messages.db",null,1);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE snapshots(k TEXT PRIMARY KEY, body BLOB, stamp INTEGER)");
        db.execSQL("CREATE TABLE outbox(cid INTEGER PRIMARY KEY, chat INTEGER, body BLOB, failed INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE account(uid INTEGER, binding TEXT)");
    }
    public void onUpgrade(SQLiteDatabase db,int before,int after){}
    static byte[] encode(Object o)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        MaxPacket.pack(new DataOutputStream(b),o);
        return b.toByteArray();
    }
    static Object decode(byte[] b)throws IOException{
        return MaxPacket.unpack(new DataInputStream(new ByteArrayInputStream(b)));
    }
    private long user;
    private static String binding(String token)throws Exception{
        byte[] bytes=java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes("UTF-8"));
        return android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP);
    }
    synchronized Map<?,?> offline(String token){
        if(token.isEmpty())return null;
        Cursor c=null;
        try{ c=getReadableDatabase().rawQuery("SELECT uid,binding FROM account",null);
            if(c.moveToFirst() && binding(token).equals(c.getString(1))){
                user=c.getLong(0);
                return (Map<?,?>)read(user,"home");
            }
        }catch(Exception ignored){}finally{if(c!=null)c.close();}
        return null;
    }
    synchronized void activate(long uid,String token){
        if(uid==0 || token.isEmpty())return;
        try{
            SQLiteDatabase db=getWritableDatabase();
            String key=binding(token);
            Cursor c=null;
            try{ c=db.rawQuery("SELECT uid,binding FROM account",null);
                if(c.moveToFirst() && c.getLong(0)==uid && key.equals(c.getString(1))){user=uid;return;}
            }finally{if(c!=null)c.close();}
            reset();
            db.execSQL("INSERT INTO account VALUES(?,?)",new Object[]{uid,key});
            user=uid;
        }catch(Exception ignored){user=0;}
    }
    synchronized void reset(){
        user=0;
        SQLiteDatabase db=getWritableDatabase();
        db.delete("account",null,null);db.delete("outbox",null,null);clear();
    }
    synchronized void clear(){getWritableDatabase().delete("snapshots",null,null);}
    synchronized void save(long uid,String key,Object value){
        if(uid!=user || uid==0)return;
        try{
            byte[] data=encode(value);
            if(data.length>800000)return;
            SQLiteDatabase db=getWritableDatabase();
            db.execSQL("INSERT OR REPLACE INTO snapshots VALUES(?,?,?)",new Object[]{key,data,System.currentTimeMillis()});
            db.execSQL("DELETE FROM snapshots WHERE k IN (SELECT k FROM snapshots WHERE k!='home' ORDER BY stamp DESC LIMIT -1 OFFSET 20)");
        }catch(Exception ignored){}
    }
    synchronized Object read(long uid,String key){
        if(uid!=user || uid==0)return null;
        Cursor c=null;
        try{ c=getReadableDatabase().rawQuery("SELECT body FROM snapshots WHERE k=?",new String[]{key});
            if(c.moveToFirst())return decode(c.getBlob(0));
        }catch(Exception ignored){}finally{if(c!=null)c.close();}
        return null;
    }
    static final class Pending {
        long cid,chat;
        Map<?,?> msg;
        boolean failed;
    }
    synchronized List<Pending> pending(long uid){
        List<Pending> items=new ArrayList<>();
        if(uid!=user || uid==0)return items;
        Cursor c=null;
        try{ c=getReadableDatabase().rawQuery("SELECT cid,chat,body,failed FROM outbox ORDER BY cid",null);
            while(c.moveToNext()){
                Pending p=new Pending();
                p.cid=c.getLong(0);p.chat=c.getLong(1);p.msg=(Map<?,?>)decode(c.getBlob(2));p.failed=c.getInt(3)!=0;
                items.add(p);
            }
        }catch(Exception ignored){}finally{if(c!=null)c.close();}
        return items;
    }
    synchronized void enqueue(long uid,Object chat,Map<?,?> msg)throws IOException{
        if(uid!=user || uid==0)throw new IOException("Хранилище недоступно");
        if(android.database.DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT count(*) FROM outbox",null)>=50)
            throw new IOException("Очередь заполнена");
        getWritableDatabase().execSQL("INSERT INTO outbox(cid,chat,body) VALUES(?,?,?)",
                new Object[]{msg.get("cid"),chat,encode(msg)});
    }
    synchronized void change(long uid,long cid,int state){
        if(uid==user && uid!=0)getWritableDatabase().execSQL(state<0?"DELETE FROM outbox WHERE cid=?":
            "UPDATE outbox SET failed="+state+" WHERE cid=?",new Object[]{cid});
    }
}
