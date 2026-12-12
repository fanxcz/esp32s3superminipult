package com.esp.pult;
import java.io.*;
import java.util.*;
final class PreferencesFile {
    static final String FLAGS="black fast precise accel tapdrag advanced glide buzz stabilize reverse_scroll three_fingers sequential dead invert keyboardPad hd autoUpdate";
    static Object valid(String key,String value) throws IOException {
        if((" "+FLAGS+" ").contains(" "+key+" ") && key.matches("[a-zA-Z_]+") && value.matches("true|false"))return Boolean.valueOf(value);
        int limit=key.equals("tone")?3:key.equals("speed")?30:-1;
        if(limit>=0 && value.matches("[0-9]{1,2}") && Integer.parseInt(value)<=limit)return Integer.valueOf(value);
        throw new IOException("Invalid preference");
    }
    static void save(Map<String,?> all,OutputStream out)throws IOException{
        Properties p=new Properties();
        p.setProperty("format","pult-1");
        for(String key:(FLAGS+" speed tone").split(" "))if(all.containsKey(key)){
            String v=String.valueOf(all.get(key));valid(key,v);p.setProperty(key,v);
        }
        p.store(out,"Pult 4");
    }
    static Map<String,Object> read(InputStream in)throws IOException{
        byte[] b=new byte[8193];int n=0,r;
        while(n<b.length&&(r=in.read(b,n,b.length-n))>0)n+=r;
        if(n==b.length)throw new IOException();
        Properties p=new Properties();p.load(new ByteArrayInputStream(b,0,n));
        if(!"pult-1".equals(p.remove("format")))throw new IOException();
        Map<String,Object> values=new HashMap<>();
        for(String k:p.stringPropertyNames())values.put(k,valid(k,p.getProperty(k)));
        return values;
    }
}
