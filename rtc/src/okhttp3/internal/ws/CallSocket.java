package okhttp3.internal.ws;

import java.io.*;
import java.util.concurrent.*;
import java.security.SecureRandom;
import okhttp3.HttpUrl;
import okio.*;

// Adapter for the frame codec in OkHttp 3.12.13 over a verified MaxTls stream.
public final class CallSocket implements WebSocketReader.FrameCallback {
    public interface Listener {void message(String text);void failure(String error);void release();}
    private final Listener listener;
    private final ScheduledExecutorService writes=Executors.newSingleThreadScheduledExecutor();
    private volatile boolean closed;
    private WebSocketWriter writer;
    public CallSocket(Listener l){listener=l;}
    public void run(HttpUrl url,InputStream input,OutputStream output)throws IOException{
        if(closed)return;
        SecureRandom random=new SecureRandom();
        byte[] nonce=new byte[16];random.nextBytes(nonce);
        String key=ByteString.of(nonce).base64();
        BufferedSource in=Okio.buffer(Okio.source(input));
        BufferedSink out=Okio.buffer(Okio.sink(output));
        String target=url.encodedPath()+(url.encodedQuery()==null?"":"?"+url.encodedQuery());
        out.writeUtf8("GET "+target+" HTTP/1.1\r\nHost: "+url.host()+(url.port()==443?"":":"+url.port())+
            "\r\nConnection: Upgrade\r\nUpgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "+key+"\r\n\r\n").flush();
        String status=in.readUtf8LineStrict(2048);
        if(!status.startsWith("HTTP/1.1 101 "))throw new IOException("HTTP");
        boolean accept=false,upgrade=false,connection=false;
        for(int i=0;;i++){
            if(i>=100)throw new IOException();
            String line=in.readUtf8LineStrict(8192);
            if(line.isEmpty())break;
            int k=line.indexOf(':');if(k<1)throw new IOException();
            String h=line.substring(0,k),v=line.substring(k+1).trim();
            if("Sec-WebSocket-Accept".equalsIgnoreCase(h))accept=WebSocketProtocol.acceptHeader(key).equals(v);
            if("Upgrade".equalsIgnoreCase(h))upgrade="websocket".equalsIgnoreCase(v);
            if("Connection".equalsIgnoreCase(h))for(String token:v.split(","))if("upgrade".equalsIgnoreCase(token.trim()))connection=true;
        }
        if(!accept||!upgrade||!connection)throw new IOException("Upgrade");
        writer=new WebSocketWriter(true,out,random);
        WebSocketReader reader=new WebSocketReader(true,in,this);
        writes.scheduleAtFixedRate(()->{if(!closed)try{writer.writePing(ByteString.EMPTY);}catch(IOException e){listener.failure("ping");}},10,10,TimeUnit.SECONDS);
        while(!closed)reader.processNextFrame();
    }
    public synchronized boolean send(String text){
        if(closed||writer==null)return false;
        writes.execute(()->{
            try{
                ByteString data=ByteString.encodeUtf8(text);
                BufferedSink body=Okio.buffer(writer.newMessageSink(1,data.size()));
                body.write(data);body.close();
            }catch(IOException e){listener.failure("send");}
        });return true;
    }
    public void onReadMessage(String text){listener.message(text);}
    public void onReadMessage(ByteString data){listener.message(data.utf8());}
    public synchronized void onReadPing(ByteString b){
        if(!closed)writes.execute(()->{try{writer.writePong(b);}catch(IOException e){listener.failure("pong");}});
    }
    public void onReadPong(ByteString b){}
    public void onReadClose(int code,String reason){listener.failure("WS "+code);close();}
    public synchronized void close(){
        if(closed)return;
        closed=true;
        writes.execute(()->{try{if(writer!=null)writer.writeClose(1000,null);}catch(Exception ignored){}finally{listener.release();}});
        writes.shutdown();
    }
}