package com.esp.pult;
public class Packets {
    public static void main(String[] args) {
        int seq=65533;
        for(String pair:args){
            byte[] data=MotionPacket.make("move",pair.split(","),seq++);
            if(data.length!=7)throw new AssertionError();
            for(byte b:data)System.out.printf("%02x",b&255);
            System.out.println();
        }
    }
}
