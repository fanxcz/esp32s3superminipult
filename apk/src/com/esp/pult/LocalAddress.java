package com.esp.pult;
import java.net.*;
import java.util.*;
final class LocalAddress {
    static boolean privateIp(InetAddress ip){
        byte[] b=ip.getAddress();
        return ip instanceof Inet4Address && (ip.isSiteLocalAddress()||ip.isLinkLocalAddress()||
            ((b[0]&255)==100 && (b[1]&192)==64));
    }
    static boolean wifiName(String name){
        return name.toLowerCase(Locale.ROOT).matches("(wlan|swlan|wifi|ap|softap|hotspot|sap|bridge|br|wl)[a-z0-9._-]*");
    }
    static Map<String,String> list(){
        Map<String,String> result=new LinkedHashMap<>();
        try{
            Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
            while(all!=null&&all.hasMoreElements()){
                NetworkInterface net=all.nextElement();
                if(!wifiName(net.getName()))continue;
                for(InetAddress ip:Collections.list(net.getInetAddresses()))
                    if(privateIp(ip))result.put(ip.getHostAddress(),net.getName());
            }
        }catch(Exception ignored){}
        return result;
    }
}
