package com.esp.pult;
import java.io.*;
import java.util.*;
public class PreferencesTest {
 public static void main(String[] args)throws Exception{
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    PreferencesFile.save(Map.of("speed",18,"tone",2,"pin","12345678","host","192.168.4.1","dead",true,"act1","press SPACE"),out);
    assert PreferencesFile.read(new ByteArrayInputStream(out.toByteArray())).equals(Map.of("speed",18,"tone",2,"dead",true));
    for(String invalid:new String[]{"speed=31","pin=12345678","tone=-1","dead=maybe","host=test","x".repeat(9000)}){
        try{PreferencesFile.read(new ByteArrayInputStream(("format=pult-1\n"+invalid).getBytes()));throw new AssertionError();}
        catch(IOException expected){}
    }
    System.out.println("PASS: settings round trip, private fields excluded, malformed files rejected");
 }
}
