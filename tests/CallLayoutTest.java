package ru.maxold.app;

public class CallLayoutTest {
    static void expect(String actual,String expected){
        if(!actual.equals(expected))throw new AssertionError(actual);
    }
    static String hex(byte[] data){
        StringBuilder s=new StringBuilder();
        for(byte b:data)s.append(String.format("%02x",b&255));
        return s.toString();
    }
    public static void main(String[] args)throws Exception{
        expect(hex(CallLayout.encode(1,"")),"000001c3c0c0");
        expect(hex(CallLayout.encode(2,"u42:sCAMERA")),"000002c392ab7534323a7343414d45524100c0cd0280cd016800c0");
        expect(hex(CallLayout.encode(128,"")),"0000ce00000080c3c0c0");
        try{CallLayout.encode(1,"user:other");throw new AssertionError();}
        catch(java.io.IOException expected){}
        if(CallLayout.userId("u42:d2")!=42||CallLayout.userId("d3:g74")!=74||
            CallLayout.userId("d7")!=0||CallLayout.userId(null)!=0)throw new AssertionError("participant");
        String offer="v=0\r\nm=video 9 RTP/AVP 96\r\na=mid:11\r\na=sendonly\r\n"
            +"m=video 9 RTP/AVP 96\r\na=mid:1\r\na=recvonly\r\nm=video 0 RTP/AVP 96\r\na=mid:2\r\n";
        expect(CallLayout.direction(offer,"1"),"recvonly");
        expect(CallLayout.direction(offer,"11"),"sendonly");
        expect(CallLayout.direction(offer,"2"),"inactive");
        expect(CallLayout.direction(offer,"3"),"inactive");
        expect(CallLayout.direction(offer.replace("m=video","m=audio"),"1","audio"),"recvonly");
        expect(CallLayout.label("a=msid:s video\r\na=ssrc:31 msid:s video\r\na=ssrc:31 label:video\r\na=msid:s audio\r\n",
            42,"video"),"a=msid:s u42:sCAMERA\r\na=ssrc:31 msid:s u42:sCAMERA\r\na=ssrc:31 label:u42:sCAMERA\r\na=msid:s audio\r\n");
        java.io.ByteArrayOutputStream buf=new java.io.ByteArrayOutputStream();
        buf.write(1);buf.write(0x82);
        for(String key:new String[]{"u42:sCAMERA","u77:sCAMERA"}){
            buf.write(0xa0|key.length());buf.write(key.getBytes("UTF-8"));buf.write(0xcd);buf.write(1);buf.write(2);
        }
        expect(CallLayout.aliases(buf.toByteArray()).toString(),"[u42:sCAMERA, u77:sCAMERA]");
        for(byte[] malformed:new byte[][]{{1,(byte)0xde,-1,-1},{1,(byte)0x81,(byte)0xa7,1}}){
            try{CallLayout.aliases(malformed);throw new AssertionError("invalid alias");}
            catch(java.io.IOException expected){}
        }
        System.out.println("CallLayoutTest passed");
    }
}
