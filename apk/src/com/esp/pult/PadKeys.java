package com.esp.pult;
final class PadKeys {
    static final int[] bits={0,1,3,4,6,7,10,11,8,9,13,14};
    static int[] mapping(boolean sequential){return sequential?new int[]{0,1,2,3,4,5,6,7,8,9,10,11}:bits;}
    static int axis(int x,boolean dead,boolean invert){
        x = Math.max(-127, Math.min(127, x));
        int v=dead?Integer.signum(x)*Math.max(0,Math.abs(x)-25)*127/102:x;
        return invert?-v:v;
    }
    static final String[] keys={"SPACE","E","R","F","Q","C","TAB","ENTER","Z","X","V","B"};
    static int direction(int v){return v>37?1:v< -37?-1:0;}
    static String combo(int[] axis,int buttons){
        StringBuilder text=new StringBuilder();
        String[] low={"A","W","LEFT","UP"},high={"D","S","RIGHT","DOWN"};
        int count=0;
        for(int i=0;i<4;i++){
            int d=direction(axis[i]);
            if(d!=0){text.append(d<0?low[i]:high[i]).append('+');count++;}
        }
        for(int i=0;i<bits.length&&count<6;i++)if((buttons&(1<<bits[i]))!=0){
            text.append(keys[i]).append('+');count++;
        }
        if(text.length()>0)text.setLength(text.length()-1);
        return text.toString();
    }
    static boolean merge(String[] a,String[] b){
        if(a.length!=5||b.length!=5||!a[4].equals(b[4]))return false;
        for(int i=0;i<4;i++)if(Integer.signum(Integer.parseInt(a[i]))!=Integer.signum(Integer.parseInt(b[i])))return false;
        return true;
    }
}
