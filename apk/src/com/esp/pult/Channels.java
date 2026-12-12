package com.esp.pult;
import android.content.Context;
import android.net.*;
import java.util.*;
final class Channels {
    static Map<String,String> list(Context context){
        Map<String,String> result=new LinkedHashMap<>();
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities c=cm.getNetworkCapabilities(n);
            LinkProperties props=cm.getLinkProperties(n);
            if(c==null||props==null)continue;
            boolean vpn=c.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
            if(!vpn&&!c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
            for(LinkAddress a:props.getLinkAddresses())if(LocalAddress.privateIp(a.getAddress()))
                result.put(a.getAddress().getHostAddress(),vpn?"VPN":"Wi-Fi");
        }
        for(Map.Entry<String,String> e:LocalAddress.list().entrySet())result.putIfAbsent(e.getKey(),Lang.t("Точка доступа · ","Access point · ")+e.getValue());
        return result;
    }
}
