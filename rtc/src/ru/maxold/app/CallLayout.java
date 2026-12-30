package ru.maxold.app;

import java.io.*;

/** MAX producerCommand display layout. Request one incoming video on low-memory devices. */
final class CallLayout {
    static long userId(Object raw){
        if(raw instanceof Number)return ((Number)raw).longValue();
        if(!(raw instanceof String))return 0;
        for(String part:((String)raw).split(":")){
            if(part.startsWith("u")||part.startsWith("g"))part=part.substring(1);
            try{return Long.parseLong(part);}catch(NumberFormatException ignored){}
        }
        return 0;
    }
    static String direction(String sdp,String mid){
        return direction(sdp,mid,"video");
    }
    static String direction(String sdp,String mid,String media){
        for(String section:sdp.replace("\r","").split("(?m)(?=^m=)")){
            if(!section.startsWith("m="+media+" ")||section.startsWith("m="+media+" 0 "))continue;
            if(!(section+"\n").contains("\na=mid:"+mid+"\n"))continue;
            for(String value:new String[]{"sendonly","recvonly","inactive"})
                if((section+"\n").contains("\na="+value+"\n"))return value;
            return "sendrecv";
        }
        return "inactive";
    }
    // producerNotification type 1 is a MessagePack string -> integer dictionary.
    // Read only that flat form and cap both packet and key sizes.
    static java.util.List<String> aliases(byte[] packet)throws IOException{
        java.util.List<String> result=new java.util.ArrayList<>();
        if(packet.length<2||packet.length>8192||packet[0]!=1)return result;
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(packet,1,packet.length-1));
        int tag=in.readUnsignedByte();
        int count=(tag&240)==128?tag&15:tag==222?in.readUnsignedShort():tag==223?in.readInt():-1;
        if(count<0||count>128)throw new IOException("Alias count");
        for(int i=0;i<count;i++){
            tag=in.readUnsignedByte();
            int len=(tag&224)==160?tag&31:tag==217?in.readUnsignedByte():tag==218?in.readUnsignedShort():-1;
            if(len<0||len>128)throw new IOException("Alias length");
            byte[] name=new byte[len];in.readFully(name);
            tag=in.readUnsignedByte();
            if(tag>=128&&tag<224){
                if(tag<204||tag>211)throw new IOException("Alias type");
                int size=1<<((tag-204)%4);
                if(in.skipBytes(size)!=size)throw new EOFException();
            }
            String key=new String(name,"UTF-8");
            if(key.matches("u-?[0-9]{1,19}:sCAMERA"))result.add(key);
        }
        return result;
    }
    static String label(String sdp,long self,String camera){
        if(self==0)return sdp;
        StringBuilder out=new StringBuilder(sdp.length());
        for(String line:sdp.split("(?<=\\n)")){
            if(line.startsWith("a=msid:")||line.startsWith("a=ssrc:")&&(line.contains(" msid:")||line.contains(" label:"))){
                String content=line.trim();
                int start=content.contains(" label:")?content.indexOf(" label:")+7:content.lastIndexOf(' ')+1;
                if(start>0){
                    String id=content.substring(start);
                    String type=id.equals(camera)?"CAMERA":null;
                    if(type!=null)line=line.substring(0,start)+"u"+self+":s"+type+line.substring(content.length());
                }
            }
            out.append(line);
        }
        return out.toString();
    }
    static byte[] encode(int sequence,String track)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(48);
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeShort(0);
        if(sequence<128)out.writeByte(sequence);
        else{out.writeByte(0xce);out.writeInt(sequence);}
        out.writeByte(0xc3);
        if(track.isEmpty())out.writeByte(0xc0);
        else{
            if(!track.matches("u-?[0-9]{1,19}:sCAMERA"))throw new IOException("Track");
            out.writeByte(0x92);
            out.writeByte(0xa0|track.length());out.writeBytes(track);
            out.writeByte(0);out.writeByte(0xc0);
            out.writeByte(0xcd);out.writeShort(640);
            out.writeByte(0xcd);out.writeShort(360);
            out.writeByte(0);
        }
        out.writeByte(0xc0);
        return bytes.toByteArray();
    }
}
