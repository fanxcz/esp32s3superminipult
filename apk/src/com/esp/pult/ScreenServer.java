package com.esp.pult;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

// One Wi-Fi address, one random capability per session. No file or input endpoints.
final class ScreenServer implements Closeable {
    private final ServerSocket listener=new ServerSocket();
    private final Set<Socket> clients=ConcurrentHashMap.newKeySet();
    private final String key;
    final String address;
    private volatile byte[] latest;
    final AtomicInteger viewers=new AtomicInteger();
    private volatile boolean closed;
    ScreenServer(Inet4Address ip,int port)throws IOException{
        if(!LocalAddress.privateIp(ip)&&!ip.isLoopbackAddress())throw new IOException(Lang.t("Нужна частная сеть Wi-Fi","Private Wi-Fi required"));
        byte[] code=new byte[16];new SecureRandom().nextBytes(code);
        key=Base64.getUrlEncoder().withoutPadding().encodeToString(code);
        listener.bind(new InetSocketAddress(ip,port),4);
        address="http://"+ip.getHostAddress()+":"+listener.getLocalPort()+"/"+key;
    }
    void start(){
        new Thread(()->{
            while(!closed)try{
                Socket s=listener.accept();
                if(clients.size()>=4){s.close();continue;}
                clients.add(s);
                if(closed){s.close();break;}
                new Thread(()->serve(s),"Pult-viewer").start();
            }catch(IOException e){close();}
        },"Pult-screen").start();
    }
    void publish(byte[] jpg){if(!closed)latest=jpg;}
    private static void write(OutputStream o,String text)throws IOException{o.write(text.getBytes(StandardCharsets.UTF_8));}
    private void serve(Socket s){
        boolean watching=false;
        try(Socket client=s){
            client.setSoTimeout(3500);
            client.setTcpNoDelay(true);
            InputStream in=new BufferedInputStream(client.getInputStream());
            OutputStream out=client.getOutputStream();
            StringBuilder request=new StringBuilder();
            long until=System.nanoTime()+4000000000L;
            while(request.length()<8192 && System.nanoTime()<until){
                int c=in.read();if(c<0)return;
                request.append((char)c);
                int n=request.length();
                if(n>=4&&request.substring(n-4).equals("\r\n\r\n"))break;
            }
            String line=request.toString();
            String header="HTTP/1.1 200 OK\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\nContent-Type: ";
            if(line.startsWith("GET /"+key+" HTTP/")){
                write(out,header+Lang.t("text/html; charset=utf-8\r\n\r\n<!doctype html><meta name=viewport content='width=device-width'><title>Пульт · Эфир</title><style>body{margin:0;background:#091119;color:white;font:16px sans-serif}img{width:100%;height:100vh;object-fit:contain;display:block}</style><img alt='Эфир завершён' src='/","text/html; charset=utf-8\r\n\r\n<!doctype html><meta name=viewport content='width=device-width'><title>Pult Live</title><style>body{margin:0;background:#091119;color:white;font:16px sans-serif}img{width:100%;height:100vh;object-fit:contain;display:block}</style><img alt='Stream ended' src='/")+key+"/live' onclick='this.requestFullscreen()'>");
                return;
            }
            if(!line.startsWith("GET /"+key+"/live HTTP/")){
                write(out,"HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");return;
            }
            write(out,header+"multipart/x-mixed-replace; boundary=pultframe\r\n\r\n");
            watching=true;viewers.incrementAndGet();
            byte[] previous=null;long sent=0;
            while(!closed){
                byte[] jpg=latest;
                if(jpg!=null&&(previous!=jpg||System.nanoTime()-sent>2000000000L)){
                    write(out,"--pultframe\r\nContent-Type: image/jpeg\r\nContent-Length: "+jpg.length+"\r\n\r\n");
                    out.write(jpg);write(out,"\r\n");out.flush();previous=jpg;sent=System.nanoTime();
                }
                Thread.sleep(35);
            }
        }catch(IOException|InterruptedException ignored){}
        finally{clients.remove(s);if(watching)viewers.decrementAndGet();}
    }
    public void close(){
        closed=true;latest=null;
        try{listener.close();}catch(IOException ignored){}
        for(Socket s:clients)try{s.close();}catch(IOException ignored){}
    }
}
