package com.esp.pult;
final class MotionPacket {
    static byte[] make(String name,String[] args,int seq){
        if(!"move".equals(name)||args.length!=2)return null;
        try{
            int x=Integer.parseInt(args[0]),y=Integer.parseInt(args[1]);
            if(x!=(short)x||y!=(short)y)return null;
            return new byte[]{3,(byte)seq,(byte)(seq>>8),(byte)x,(byte)(x>>8),(byte)y,(byte)(y>>8)};
        }catch(NumberFormatException e){return null;}
    }
}
