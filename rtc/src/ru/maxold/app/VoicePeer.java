package ru.maxold.app;

import java.util.*;
import java.util.regex.*;

/** Calls and close are confined to one call worker. */
final class VoicePeer {
    static {System.loadLibrary("opus");System.loadLibrary("oldvoice");}
    private static native long create(String stun,int sp,String turn,int tp,String user,String pass);
    private static native int gather(long h);
    private static native String local(long h);
    private static native int remote(long h,String ice,String pin,boolean client,int pt);
    private static native int candidate(long h,String line);
    private static native void setMid(long h,int ext,String mid);
    private static native void setReceivePayload(long h,int pt);
    private static native String enableTcp(long h,String host,int port,String ufrag,String password);
    private static native int step(long h);
    private static native int send(long h,short[] pcm);
    private static native int read(long h,short[] pcm);
    private static native void close(long h);
    private static native String stats(long h);
    private long handle;
    private String mid="0";
    private int pt=111, midExtension=1;
    private boolean client;
    boolean configured,ready;
    String direction="unknown",serverDetails="";
    private String tcpCandidate;
    private String remoteUser,remotePassword,remoteFingerprint;

    VoicePeer(String stun,int sp,String turn,int tp,String login,String password){
        handle=create(stun,sp,turn,tp,login,password);
        if(handle==0)throw new IllegalStateException("Нет аудиомодуля");
    }
    void gather(){
        if(gather(handle)!=0)throw new IllegalStateException("Не удалось открыть UDP");
    }
    String local(){
        String s=local(handle);
        if(s==null)throw new IllegalStateException("Нет адреса ICE");
        return s;
    }
    String mid(){return mid;}
    String description(boolean offer){
        String setup=offer?"actpass":client?"active":"passive";
        return "v=0\r\no=- 1001 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=group:BUNDLE "+mid+
            "\r\na=msid-semantic: WMS stream\r\nm=audio 9 UDP/TLS/RTP/SAVPF "+pt+
            "\r\nc=IN IP4 0.0.0.0\r\na=mid:"+mid+"\r\na=setup:"+setup+
            "\r\na=sendrecv\r\na=rtcp:9 IN IP4 0.0.0.0\r\na=rtcp-mux\r\na=rtcp-mux-only\r\na=ice-options:trickle\r\na=msid:stream audio\r\na=rtpmap:"+pt+
            " opus/48000/2\r\na=fmtp:"+pt+" minptime=10;useinbandfec=1\r\na=ptime:20\r\n"+
            (midExtension>0?"a=extmap:"+midExtension+" urn:ietf:params:rtp-hdrext:sdes:mid\r\n":"")+local();
    }
    private static String attr(String s,String key){
        Matcher m=Pattern.compile("(?m)^a="+key+":([^\\r\\n]+)").matcher(s);
        return m.find()?m.group(1).trim():"";
    }
    void configure(String s,boolean offer){
        if(configured||s.length()>65536)throw new IllegalArgumentException("Некорректное описание");
        int audio=s.indexOf("\nm=audio ");
        if(audio<0||s.indexOf("\nm=")!=audio||s.indexOf("\nm=",audio+1)>=0)
            throw new IllegalArgumentException("Нужен личный аудиозвонок");
        Matcher codec=Pattern.compile("(?im)^a=rtpmap:(\\d{1,3}) opus/48000/2\\s*$").matcher(s);
        if(!codec.find())throw new IllegalArgumentException("Нет Opus");
        pt=Integer.parseInt(codec.group(1));
        if(pt<96||pt>127||(!offer&&pt!=111))throw new IllegalArgumentException("Формат Opus");
        String fp=attr(s,"fingerprint").toUpperCase(Locale.US);
        String role=attr(s,"setup");
        client=role.equals("passive")||(offer&&role.equals("actpass"));
        if(!client&&!role.equals("active"))throw new IllegalArgumentException("Роль DTLS");
        mid=attr(s,"mid");
        if(!mid.matches("[A-Za-z0-9_-]{1,32}")||!fp.matches("SHA-256 ([0-9A-F]{2}:){31}[0-9A-F]{2}"))
            throw new IllegalArgumentException("Нет отпечатка DTLS");
        StringBuilder ice=new StringBuilder();
        for(String line:s.split("\\r?\\n"))if(line.startsWith("a=ice-ufrag:")||line.startsWith("a=ice-pwd:")||
            line.startsWith("a=candidate:")||line.equals("a=ice-lite")||line.equals("a=end-of-candidates"))ice.append(line).append("\r\n");
        if(ice.length()>4095||remote(handle,ice.toString(),fp.substring(8),client,pt)!=0)
            throw new IllegalStateException("Ошибка ICE/DTLS");
        Matcher extension=Pattern.compile("(?m)^a=extmap:(\\d+)(?:/[^ ]+)? urn:ietf:params:rtp-hdrext:sdes:mid(?:\\s|$)").matcher(s);
        midExtension=extension.find()?Integer.parseInt(extension.group(1)):0;
        if(midExtension<1||midExtension>14||mid.length()>16)midExtension=0;
        setMid(handle,midExtension,mid);
        direction=s.contains("a=inactive")?"inactive":s.contains("a=recvonly")?"recvonly":s.contains("a=sendonly")?"sendonly":"sendrecv";
        remoteUser=attr(s,"ice-ufrag");
        remotePassword=attr(s,"ice-pwd");
        remoteFingerprint=fp;
        configured=true;
    }
    // Keep an established DTLS session only for the same transport and audio format.
    boolean sameTransport(String s){
        if(!configured||serverSections!=null||s.length()>65536)return false;
        int audio=s.indexOf("\nm=audio ");
        return audio>=0&&s.indexOf("\nm=")==audio&&s.indexOf("\nm=",audio+1)<0&&
            !s.startsWith("\nm=audio 0 ",audio)&&mid.equals(attr(s,"mid"))&&
            remoteUser.equals(attr(s,"ice-ufrag"))&&remotePassword.equals(attr(s,"ice-pwd"))&&
            remoteFingerprint.equalsIgnoreCase(attr(s,"fingerprint"))&&
            Pattern.compile("(?im)^a=rtpmap:"+pt+" opus/48000/2\\s*$").matcher(s).find();
    }
    private static final class Media {
        final String text,mid,kind,protocol,formats,direction;
        final int port,opus,extension;
        Media(String section){
            text=section;
            String[] line=section.split("\\r?\\n",2)[0].substring(2).split(" ",4);
            if(line.length<4)throw new IllegalArgumentException("Invalid media section");
            kind=line[0];port=Integer.parseInt(line[1].split("/")[0]);
            protocol=line[2];formats=line[3];mid=attr(section,"mid");
            if(!mid.matches("[A-Za-z0-9_-]{1,32}"))throw new IllegalArgumentException("Invalid media MID");
            direction=section.contains("a=inactive")?"inactive":section.contains("a=recvonly")?"recvonly":section.contains("a=sendonly")?"sendonly":"sendrecv";
            Matcher codec=Pattern.compile("(?im)^a=rtpmap:(\\d{1,3}) opus/48000/2\\s*$").matcher(section);
            opus=codec.find()?Integer.parseInt(codec.group(1)):0;
            Matcher ext=Pattern.compile("(?m)^a=extmap:(\\d+)(?:/[^ ]+)? urn:ietf:params:rtp-hdrext:sdes:mid(?:\\s|$)").matcher(section);
            int id=ext.find()?Integer.parseInt(ext.group(1)):0;
            extension=id>0&&id<15&&mid.length()<=16?id:0;
        }
        boolean usable(){return kind.equals("audio")&&port!=0&&opus>=96&&opus<=127&&protocol.equals("UDP/TLS/RTP/SAVPF");}
        boolean remoteSends(){return usable()&&(direction.equals("sendrecv")||direction.equals("sendonly"));}
        boolean remoteReceives(){return usable()&&(direction.equals("sendrecv")||direction.equals("recvonly"));}
    }
    private List<Media> serverSections;
    private Media tx,rx;
    private static String inherited(String section,String session,String name){
        String value=attr(section,name);
        return value.length()>0?value:attr(session,name);
    }
    void configureServer(String offer){
        if(configured||offer.length()>65536)throw new IllegalArgumentException("Invalid server SDP");
        String[] parts=offer.replace("\r","").split("(?m)(?=^m=)");
        if(parts.length<2||parts.length>64)throw new IllegalArgumentException("Invalid server media count");
        String session=parts[0];
        serverSections=new ArrayList<>();
        for(int i=1;i<parts.length;i++){
            Media media=new Media(parts[i]);
            serverSections.add(media);
            if(media.remoteSends()&&media.remoteReceives()&&tx==null&&rx==null){tx=rx=media;}
        }
        for(Media media:serverSections){
            if(tx==null&&media.remoteReceives())tx=media;
            if(rx==null&&media.remoteSends())rx=media;
        }
        if(tx==null||rx==null)throw new IllegalArgumentException("SFU requires two-way Opus");
        String bundle=attr(session,"group");
        Media transport=tx;
        if(bundle.startsWith("BUNDLE ")){
            String tag=bundle.split(" ")[1];
            for(Media media:serverSections)if(media.mid.equals(tag))transport=media;
        }
        String fp=inherited(transport.text,session,"fingerprint").toUpperCase(Locale.US);
        String role=inherited(transport.text,session,"setup");
        client=role.equals("passive")||role.equals("actpass");
        if(!client&&!role.equals("active"))throw new IllegalArgumentException("SFU DTLS role");
        if(!fp.matches("SHA-256 ([0-9A-F]{2}:){31}[0-9A-F]{2}"))throw new IllegalArgumentException("SFU fingerprint");
        String user=inherited(transport.text,session,"ice-ufrag"),password=inherited(transport.text,session,"ice-pwd");
        if(user.length()==0||password.length()==0)throw new IllegalArgumentException("SFU ICE credentials");
        StringBuilder ice=new StringBuilder("a=ice-ufrag:"+user+"\r\na=ice-pwd:"+password+"\r\n");
        if(offer.contains("a=ice-lite"))ice.append("a=ice-lite\r\n");
        Set<String> candidates=new LinkedHashSet<>();
        for(String line:(session+transport.text+tx.text+(rx==tx?"":rx.text)).split("\\r?\\n"))
            if(line.startsWith("a=candidate:")&&line.length()<256)candidates.add(line);
        int udp=0,tcp=0;String port="",tcpHost=null;int tcpPort=0;
        for(String line:candidates){
            ice.append(line).append("\r\n");
            if(line.toLowerCase(Locale.US).contains(" udp ")){udp++;String[] fields=line.split(" ");if(fields.length>5)port=fields[5]+(fields[4].contains(":")?"v6":"v4");}
            if(line.toLowerCase(Locale.US).contains(" tcp ")){
                tcp++;
                String[] fields=line.split(" +");
                if(fields.length>7&&fields[1].equals("1")&&line.toLowerCase(Locale.US).contains("tcptype passive")){
                    tcpHost=fields[4];tcpPort=Integer.parseInt(fields[5]);
                }
            }
        }
        serverDetails="remote="+udp+"u/"+tcp+"t:"+port+(offer.contains("a=ice-lite")?" lite":" full");
        if(offer.contains("a=end-of-candidates"))ice.append("a=end-of-candidates\r\n");
        mid=tx.mid;pt=tx.opus;
        if(ice.length()>4095||remote(handle,ice.toString(),fp.substring(8),client,pt)!=0)
            throw new IllegalStateException("SFU ICE/DTLS");
        if(tcpHost!=null&&tcpPort>0&&tcpPort<=65535&&offer.contains("a=ice-lite")){
            String ip=enableTcp(handle,tcpHost,tcpPort,user,password);
            if(ip!=null&&!ip.equals("0.0.0.0")&&!ip.equals("::"))
                tcpCandidate="a=candidate:987654 1 tcp 1518280447 "+ip+" 9 typ host tcptype active";
        }
        setMid(handle,tx.extension,tx.mid);
        setReceivePayload(handle,rx.opus);
        direction="SFU/"+tx.mid+"/"+rx.mid;
        configured=true;
    }
    String serverAnswer(){
        StringBuilder answer=new StringBuilder("v=0\r\no=- 1001 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=group:BUNDLE");
        for(Media m:serverSections)if(m==tx||m==rx||(m.kind.equals("video")&&m.port!=0))answer.append(" ").append(m.mid);
        answer.append("\r\na=msid-semantic: WMS stream\r\n");
        String[] attrs=local().split("\\r?\\n");
        String address="0.0.0.0",port="9";int rank=0;
        for(String line:attrs)if(line.startsWith("a=candidate:")){
            String[] fields=line.split(" +");
            if(fields.length<8||!fields[2].equalsIgnoreCase("UDP"))continue;
            int candidateRank=fields[7].equals("relay")?3:fields[7].equals("srflx")?2:1;
            if(candidateRank>rank){rank=candidateRank;address=fields[4];port=fields[5];}
        }
        for(Media m:serverSections){
            boolean audio=m==tx||m==rx;
            boolean video=m.kind.equals("video")&&m.port!=0;
            boolean active=audio||video;
            answer.append("m=").append(m.kind).append(" ").append(active?port:"0").append(" ").append(m.protocol).append(" ").append(audio?String.valueOf(m.opus):m.formats)
                    .append("\r\nc=IN ").append(address.contains(":")?"IP6 ":"IP4 ").append(active?address:"0.0.0.0").append("\r\na=mid:").append(m.mid).append("\r\n");
            if(!active){
                answer.append("a=inactive\r\na=setup:").append(client?"active":"passive").append("\r\n");
                // Some peers parse SCTP attributes even on a rejected (port 0) m-line.
                if(m.kind.equals("application")&&m.protocol.equals("UDP/DTLS/SCTP"))
                    answer.append("a=sctp-port:5000\r\n");
                for(String line:attrs)if(line.startsWith("a=ice-")||line.startsWith("a=fingerprint:"))
                    answer.append(line).append("\r\n");
                continue;
            }
            answer.append("a=setup:").append(client?"active":"passive").append("\r\n")
                .append(!audio?"a=inactive":m==tx&&m==rx?"a=sendrecv":m==tx?"a=sendonly":"a=recvonly").append("\r\n")
                .append("a=rtcp:").append(port).append(" IN ").append(address.contains(":")?"IP6 ":"IP4 ").append(address).append("\r\na=rtcp-mux\r\n");
            if(audio){
                answer.append("a=rtpmap:").append(m.opus).append(" opus/48000/2\r\na=fmtp:")
                    .append(m.opus).append(" minptime=10;useinbandfec=1\r\na=ptime:20\r\n");
            }else for(String line:m.text.split("\\r?\\n")){
                if(line.startsWith("a=rtpmap:")||line.startsWith("a=fmtp:"))answer.append(line).append("\r\n");
            }
            if(m.extension>0)answer.append("a=extmap:").append(m.extension).append(" urn:ietf:params:rtp-hdrext:sdes:mid\r\n");
            if(m==tx)answer.append("a=msid:stream audio\r\n");
            for(String line:attrs){
                if(line.equals("a=end-of-candidates"))continue;
                if(line.length()>0&&(m==tx||!line.startsWith("a=ssrc:")))answer.append(line).append("\r\n");
            }
            if(tcpCandidate!=null)answer.append(tcpCandidate).append("\r\n");
            answer.append("a=end-of-candidates\r\n");
        }
        return answer.toString();
    }
    void add(String line){if(line.length()<256&&line.startsWith("candidate:"))candidate(handle,line);}
    boolean pump(){
        if(!configured)return false;
        int r=step(handle);
        if(r<0)throw new IllegalStateException("Нет защищённого соединения");
        return ready=r==1;
    }
    void write(short[] frame){if(send(handle,frame)<0)throw new IllegalStateException("Передача прервана");}
    int read(short[] frame){return read(handle,frame);}
    String stats(){
        String details=stats(handle);
        if(serverSections==null)return details;
        String s=local();int host=0,srflx=0,relay=0;
        for(String line:s.split("\\r?\\n")){
            if(line.startsWith("a=candidate:")){
                if(line.contains(" typ host"))host++;
                if(line.contains(" typ srflx"))srflx++;
                if(line.contains(" typ relay"))relay++;
            }
        }
        return details+" "+serverDetails+" local="+host+"/"+srflx+"/"+relay;
    }
    void close(){if(handle!=0)close(handle);handle=0;}
}
