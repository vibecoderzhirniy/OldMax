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
        for(String bad:new String[]{null,"https://max.ru/joincall/","https://max.ru.evil/joincall/a",
                "http://max.ru/joincall/abc",valid+"?next=test",valid+"/more"})
            if(ChatExtras.isConference(bad))throw new AssertionError(bad);
        if(!"1:01:01".equals(ChatExtras.duration(3661000)))throw new AssertionError();
        if(args.length>0){
            BufferedImage image=ImageIO.read(new File(args[0]));
            int w=image.getWidth(),h=image.getHeight();
            RGBLuminanceSource src=new RGBLuminanceSource(w,h,image.getRGB(0,0,w,h,null,0,w));
            Result scan=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(src)));
            if(!valid.equals(scan.getText()))throw new AssertionError("Wrong link");
        }
        System.out.println("ConferenceTest passed");
    }
}
