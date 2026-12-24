package ru.maxold.app;
import java.util.*;
import static ru.maxold.app.MaxPacket.map;

// Run on a desktop JVM with compiled app classes and android.jar.
public final class StoreCodecTest {
    public static void main(String[] args) throws Exception {
        long id=8000123456789012345L;
        Map<String,Object> msg=map("cid",id,"text","Избранное","link",map("messageId",id),
            "attaches",Arrays.asList(map("_type","LOCATION","latitude",55.754,"longitude",37.62),
            map("_type","AUDIO","wave",new byte[]{0,1,-1})));
        Map<?,?> out=(Map<?,?>)LocalStore.decode(LocalStore.encode(msg));
        if(!out.get("cid").equals(id) || !out.get("link").equals(msg.get("link")) ||
            !out.get("text").equals(msg.get("text")))throw new AssertionError("message");
        List<?> parts=(List<?>)out.get("attaches");
        if(!parts.get(0).equals(((List<?>)msg.get("attaches")).get(0)))throw new AssertionError("coordinates");
        if(!Arrays.equals((byte[])((Map<?,?>)parts.get(1)).get("wave"),new byte[]{0,1,-1}))throw new AssertionError("wave");
        String text=new String(new char[40000]).replace((char)0,'Я');
        if(!text.equals(LocalStore.decode(LocalStore.encode(text))))throw new AssertionError("utf8");
        if(LocalStore.encode((byte)1).length!=1)throw new AssertionError("answerId");
        System.out.println("StoreCodecTest passed");
    }
}
