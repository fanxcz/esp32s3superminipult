package com.esp.pult;
import java.util.Arrays;
public final class NativeV6Packets {
    private static void same(byte[] a,int... expected){
        if(a.length!=expected.length)throw new AssertionError("length");
        for(int i=0;i<a.length;i++)if((a[i]&255)!=expected[i])throw new AssertionError(Arrays.toString(a));
    }
    public static void main(String[] args){
        same(NativeV6Packet.mouse(0,-127,127,0,0),6,1,0,129,127,0,0,0);
        same(NativeV6Packet.game(-127,127,0,1,0x1234),6,2,129,127,0,1,52,18);
        same(NativeV6Packet.key(2,4),6,3,2,4,0,0,0,0);
        same(NativeV6Packet.neutral(),6,4,0,0,0,0,0,0);
        same(NativeV6Packet.click(1),6,5,1,0,0,0,0,0);
        same(NativeV6Packet.media(233),6,6,233,0,0,0,0,0);
        try{NativeV6Packet.media(255);throw new AssertionError("invalid usage accepted");}catch(IllegalArgumentException expected){}
        try{NativeV6Packet.mouse(0,-128,0,0,0);throw new AssertionError("bad axis accepted");}catch(IllegalArgumentException expected){}
        try{NativeV6Packet.game(0,0,0,0,65536);throw new AssertionError("bad buttons accepted");}catch(IllegalArgumentException expected){}
    }
}
