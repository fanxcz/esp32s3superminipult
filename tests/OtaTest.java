package com.esp.pult;
import java.io.*;
import java.util.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import com.sun.net.httpserver.*;
public final class OtaTest {
    static int posts,mode;
    static void reject(byte[] data)throws Exception {
        try{new Firmware(new ByteArrayInputStream(data));throw new AssertionError();}
        catch(IOException expected){System.out.println("Rejected: "+expected.getMessage());}
    }
    public static void main(String[] args)throws Exception{
        Firmware f=new Firmware(new FileInputStream(args[0]));
        System.out.println("SHA "+f.hash+" image "+f.image);
        byte[] bad=f.bytes.clone();bad[12]=0;reject(bad);
        bad=f.bytes.clone();bad[bad.length-1]^=1;reject(bad);
        bad=f.bytes.clone();bad[100]^=1;reject(bad);
        reject(new byte[Firmware.LIMIT+1]);reject(Arrays.copyOf(f.bytes,1000));
        reject(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(args[1])));
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/ota",exchange->{
            int code=200;
            if(!"Basic cHVsdDoxMjM0NTY3OA==".equals(exchange.getRequestHeaders().getFirst("Authorization")))code=401;
            if(exchange.getRequestMethod().equals("POST")){
                posts++;
                byte[] raw=exchange.getRequestBody().readAllBytes();
                String content=new String(raw,StandardCharsets.ISO_8859_1);
                int start=content.indexOf("\r\n\r\n")+4;
                String bound=exchange.getRequestHeaders().getFirst("Content-Type").split("boundary=")[1];
                if(!content.startsWith("--"+bound+"\r\n")||!content.substring(0,start).contains("filename=\"esp32_hid.ino.bin\"")||
                    !Arrays.equals(f.bytes,Arrays.copyOfRange(raw,start,start+f.bytes.length))||
                    !content.substring(start+f.bytes.length).equals("\r\n--"+bound+"--\r\n"))code=500;
                if(mode==2)code=400;
            }
            byte[] body=(mode==3?"Failed":"Updated. Restarting").getBytes();
            exchange.sendResponseHeaders(code,body.length);exchange.getResponseBody().write(body);exchange.close();
        });server.start();
        try{
            Firmware.Route route=()->(HttpURLConnection)new URL("http://127.0.0.1:"+server.getAddress().getPort()+"/ota").openConnection(Proxy.NO_PROXY);
            for(mode=0;mode<4;mode++){
                int[] last={0};
                try{
                    f.upload(route,mode==1?"12345670":"12345678",n->{if(n<last[0])throw new AssertionError();last[0]=n;});
                    if(mode!=0||last[0]!=100)throw new AssertionError();
                    System.out.println("PASS: body matches, 100%");
                }catch(IOException e){if(mode==0)throw e;System.out.println("PASS: "+e);}
            }
            if(posts!=3)throw new AssertionError();
        }finally{server.stop(0);}
    }
}
