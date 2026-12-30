package ru.maxold.app;

import android.content.Context;
import java.io.*;
import org.bouncycastle.tls.crypto.TlsCertificate;

/** Only used for okcdn.ru on old Android with the native voice library. */
final class LegacyTrust {
    private static native boolean verify(String host,byte[][] chain,byte[] ecc,byte[] rsa);
    private static byte[] root(Context c,String file)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(InputStream in=c.getAssets().open(file)){
            byte[] buf=new byte[2048];
            int n;while((n=in.read(buf))>0)data.write(buf,0,n);
        }
        return data.toByteArray();
    }
    static boolean check(Context context,String host,TlsCertificate[] chain)throws IOException{
        if(android.os.Build.VERSION.SDK_INT>=16||!host.endsWith(".okcdn.ru")||chain.length==0||chain.length>8)return false;
        try{
            System.loadLibrary("opus");System.loadLibrary("oldvoice");
            byte[][] der=new byte[chain.length][];
            for(int i=0;i<chain.length;i++)der[i]=chain[i].getEncoded();
            return verify(host,der,root(context,"media-harica-ecc.ca"),root(context,"media-harica-rsa.ca"));
        }catch(LinkageError unavailable){return false;}
    }
}
