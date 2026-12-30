package ru.maxold.app;
public class VoicePeerTest {
    private static void testServerAnswer(String offer)throws Exception{
        VoicePeer peer=new VoicePeer("",0,"",0,"","");
        try{
            String split=offer.replace("a=group:BUNDLE 0\r\n","a=group:BUNDLE 0 1 2\r\n")
                .replace("a=sendrecv","a=sendonly")
                +"m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=mid:1\r\na=sctp-port:5000\r\n"
                +"m=audio 9 UDP/TLS/RTP/SAVPF 112\r\na=mid:2\r\na=recvonly\r\na=rtpmap:112 opus/48000/2\r\n";
            peer.configureServer(split);
            peer.gather();
            String[] answer=peer.serverAnswer().split("\r\nm=");
            if(answer.length!=4||!answer[0].contains("a=group:BUNDLE 0 2\r\n")||
                !answer[1].contains("a=recvonly")||answer[1].contains("a=ssrc:")||
                !answer[2].startsWith("application 0 ")||!answer[2].contains("a=sctp-port:5000")||
                !answer[3].contains("a=sendonly")||!answer[3].contains("a=rtpmap:112 opus/48000/2")||
                !answer[3].contains("a=ssrc:"))throw new AssertionError("Invalid SFU answer");
            System.out.println("Split audio SDP OK");
        }finally{peer.close();}
    }
    public static void main(String[] args)throws Exception{
        VoicePeer a=new VoicePeer("",0,"",0,"","");
        VoicePeer b=new VoicePeer("",0,"",0,"","");
        try{
            a.gather();
            String offer=a.description(true);
            testServerAnswer(offer);
            System.out.println("host="+offer.contains("a=candidate:"));
            b.configure(offer,true);b.gather();
            if(!b.sameTransport(offer)||b.sameTransport(offer.replace("a=ice-ufrag:","a=ice-ufrag:new"))||
               b.sameTransport(offer.replace("a=fingerprint:","a=fingerprint:other"))||
               b.sameTransport(offer.replace("m=audio 9 ","m=audio 0 ")))
                throw new AssertionError("Unexpected transport match");
            a.configure(b.description(false),false);
            short[] in=new short[320],out=new short[1920];
            int rx=0,tx=0;
            for(int i=0;i<1200;i++){
                boolean x=a.pump(),y=b.pump();
                if(x&&y){
                    if(i%2==0){a.write(in);b.write(in);}
                    if(a.read(out)==320)rx++;
                    if(b.read(out)==320)tx++;
                    if(rx>=20&&tx>=20){System.out.println("VoicePeerTest OK "+rx+"/"+tx);return;}
                }
                Thread.sleep(10);
            }
            throw new AssertionError("rx="+rx+" tx="+tx+" ready "+a.ready+" "+b.ready);
        }finally{a.close();b.close();}
    }
}
