package ru.maxold.app;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class ConferenceTest {
    public static void main(String[] args) throws Exception {
        String valid="https://max.ru/joincall/OldMaxTest";
        if(!ChatExtras.isConference(valid))throw new AssertionError();
        if(!valid.equals(ChatExtras.findConference("Встреча в 12:00 ("+valid+")")))throw new AssertionError();
        if(ChatExtras.findConference("https://example.org/"+valid)!=null)throw new AssertionError();
        if(ChatExtras.activeLink(java.util.Collections.singletonMap("joinLink","OldMaxTest"))==null)throw new AssertionError();
        for(String bad:new String[]{null,"https://max.ru/joincall/","https://max.ru.evil/joincall/a",
                "http://max.ru/joincall/abc",valid+"?next=test",valid+"/more"})
            if(ChatExtras.isConference(bad)||ChatExtras.normalizeConference(bad)!=null)throw new AssertionError(bad);
        for(String input:new String[]{valid,"  "+valid+"  ",valid+"/",valid.substring(8),"Встреча ("+valid+")"})
            if(!valid.equals(ChatExtras.normalizeConference(input)))throw new AssertionError(input);
        java.util.Map<String,Object> call=new java.util.HashMap<>();
        call.put("_type","CALL");call.put("joinLink","OldMaxTest");
        if(!valid.equals(ChatExtras.attachmentLink(call)))throw new AssertionError("attachment");
        call.put("ended",true);
        if(ChatExtras.activeLink(call)!=null||!valid.equals(ChatExtras.attachmentLink(call)))throw new AssertionError("ended");
        call.clear();call.put("conversationId","session");
        if(!ChatExtras.hasCall(java.util.Collections.singletonMap("activeCall",call)))throw new AssertionError("session");
        call.put("endTime",123L);
        if(ChatExtras.hasCall(java.util.Collections.singletonMap("activeCall",call)))throw new AssertionError("endTime");
        java.util.Map<String,Object> room=new java.util.HashMap<>();
        room.put("joinLink","OldMaxTest");room.put("previewParticipantIds",java.util.Collections.singletonList(52L));
        if(!ChatExtras.hasCall(java.util.Collections.singletonMap("videoConversation",room)))throw new AssertionError("room");
        if(!"1:01:01".equals(ChatExtras.duration(3661000)))throw new AssertionError();
        if(args.length>0){
            BufferedImage image=ImageIO.read(new File(args[0]));
            int w=image.getWidth(),h=image.getHeight();
            RGBLuminanceSource src=new RGBLuminanceSource(w,h,image.getRGB(0,0,w,h,null,0,w));
            Result scan=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(src)));
            if(!valid.equals(scan.getText()))throw new AssertionError("Wrong link");
        }
        java.util.Map<String,Object> group=new java.util.HashMap<>();
        java.util.Map<Long,Object> members=new java.util.HashMap<>();
        members.put(1L,0);members.put(2L,0);
        group.put("type","CHAT");group.put("participantsCount",2);group.put("participants",members);
        if(ChatExtras.onlyPeer(group,1)!=2||ChatExtras.onlyPeer(group,3)!=0)throw new AssertionError("peer");
        group.put("participantsCount",3);
        if(ChatExtras.onlyPeer(group,1)!=0)throw new AssertionError("group");
        System.out.println("ConferenceTest passed");
    }
}
