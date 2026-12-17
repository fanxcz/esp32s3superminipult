package com.esp.pult;

/** Binary protocol v6, independent of Android APIs. */
final class NativeV6Packet {
    private static int axis(int n) {
        if (n < -127 || n > 127) throw new IllegalArgumentException("axis");
        return n & 255;
    }
    private static int range(int n,int min,int max) {
        if(n<min||n>max)throw new IllegalArgumentException("range");
        return n;
    }
    private static byte[] packet(int op,int... fields) {
        if(fields.length!=6)throw new IllegalArgumentException("length");
        byte[] b=new byte[8]; b[0]=6;b[1]=(byte)op;
        for(int i=0;i<6;i++)b[i+2]=(byte)range(fields[i],0,255);
        return b;
    }
    static byte[] mouse(int buttons,int x,int y,int wheel,int pan) {
        return packet(1,range(buttons,0,31),axis(x),axis(y),axis(wheel),axis(pan),0);
    }
    static byte[] game(int x,int y,int rx,int ry,int buttons) {
        range(buttons,0,65535);
        return packet(2,axis(x),axis(y),axis(rx),axis(ry),buttons&255,buttons>>>8);
    }
    static byte[] key(int modifiers,int usage) {
        return packet(3,range(modifiers,0,255),range(usage,4,115),0,0,0,0);
    }
    static byte[] neutral(){return packet(4,0,0,0,0,0,0);}
    static byte[] media(int usage){
        switch(usage){
            case 111: case 112: case 181: case 182: case 183:
            case 205: case 226: case 233: case 234:
                return packet(6,usage,0,0,0,0,0);
            default: throw new IllegalArgumentException("consumer usage");
        }
    }
    static byte[] click(int buttons){return packet(5,range(buttons,1,31),0,0,0,0,0);}
}
