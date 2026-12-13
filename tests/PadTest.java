package com.esp.pult;
import java.net.*;
public class PadTest {
 static Command g(int x,int b){return Command.parse("game "+x+" 0 0 0 "+b);}
 public static void main(String[] args)throws Exception{
        for (int x : new int[]{Integer.MIN_VALUE,-128,-127,0,127,128,Integer.MAX_VALUE}) {
            int clamped = Math.max(-127, Math.min(127, x));
            assert PadKeys.axis(x, false, false) == clamped;
            assert PadKeys.axis(x, true, true) == -clamped;
        }

    CommandQueue q=new CommandQueue(32);
    for(int i=0;i<12;i++) assert PadKeys.mapping(true)[i]==i;
    for(int i=-127;i<=127;i++){
        assert PadKeys.axis(i,false,false)==i;
        assert PadKeys.axis(i,true,true)==-PadKeys.axis(i,true,false);
        assert (PadKeys.axis(i,true,false)==0)==(Math.abs(i)<=25);
    }
    assert PadKeys.axis(127,true,true)==-127;
    for(int bit:PadKeys.bits){
        q.offer(g(1,0));q.offer(g(4,0));q.offer(g(4,1<<bit));q.offer(g(17,1<<bit));q.offer(g(0,0));
        assert q.poll().raw().equals(g(4,0).raw());
        assert q.poll().raw().equals(g(17,1<<bit).raw());
        assert q.poll().raw().equals(g(0,0).raw());
        assert q.poll()==null;
    }
    q.offer(g(0,1));q.offer(g(0,3));q.offer(g(0,2));q.offer(g(0,0));
    for(int mask:new int[]{1,3,2,0})assert q.poll().args[4].equals(""+mask);
    assert PadKeys.combo(new int[]{-127,-90,127,45},1).equals("A+W+RIGHT+DOWN+SPACE");
    assert PadKeys.combo(new int[]{0,0,0,0},0).isEmpty();
    assert LocalAddress.wifiName("ap0")&&LocalAddress.wifiName("wlan1")&&LocalAddress.wifiName("swlan0");
    assert !LocalAddress.wifiName("rmnet0");
    for(String ip:new String[]{"192.168.4.1","172.20.1.1","10.0.0.1","100.96.5.1"})assert LocalAddress.privateIp(InetAddress.getByName(ip));
    assert !LocalAddress.privateIp(InetAddress.getByName("8.8.8.8"));
    System.out.println("PASS: 12 buttons, movement, chord press/release, WASD, addresses");
 }
}
