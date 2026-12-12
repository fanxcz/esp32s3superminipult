package com.esp.pult;
import java.net.*;
import java.io.*;
public class ScreenTest {
 public static void main(String[] args)throws Exception{
    ScreenServer s=new ScreenServer((Inet4Address)InetAddress.getByName("127.0.0.1"),0);
    s.start();
    URL url=new URL(s.address);
    HttpURLConnection bad=(HttpURLConnection)new URL(url,"/wrong/live").openConnection(Proxy.NO_PROXY);
    if(bad.getResponseCode()!=404)throw new AssertionError();
    if(!new String(url.openConnection(Proxy.NO_PROXY).getInputStream().readAllBytes()).contains("/live"))throw new AssertionError();
    s.publish(new byte[]{1,2,3});
    HttpURLConnection c=(HttpURLConnection)new URL(url+"/live").openConnection(Proxy.NO_PROXY);
    c.setReadTimeout(3000);
    InputStream in=c.getInputStream();
    for(int i=1;i<=2;i++){
        byte[] head="--pultframe\r\nContent-Type: image/jpeg\r\nContent-Length: 3\r\n\r\n".getBytes();
        if(!java.util.Arrays.equals(head,in.readNBytes(head.length))||in.read()!=i)throw new AssertionError();
        in.readNBytes(4);s.publish(new byte[]{2,3,4});
    }
    s.close();if(in.read()!=-1)throw new AssertionError();
    System.out.println("PASS: viewer HTML, bad token denied, two ordered frames, stop closes stream");
 }
}
