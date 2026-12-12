package com.esp.pult;
import java.util.ArrayDeque;
final class TextPlan {
    static boolean russian(char c){return c>='А'&&c<='я'||c=='ё'||c=='Ё';}
    static ArrayDeque<Command> make(String text){
        ArrayDeque<Command> q=new ArrayDeque<>();
        if(text.isEmpty()||text.length()>512)throw new IllegalArgumentException();
        for(int i=0;i<text.length();){
            char c=text.charAt(i);
            if(c==' '||c=='\t'){
                q.add(new Command("press",c==' '?"SPACE":"TAB"));i++;continue;
            }
            boolean ru=russian(c);
            if(!ru&&(c<33||c>126))throw new IllegalArgumentException();
            int j=i+1;
            while(j<text.length()&&j-i<48){
                char next=text.charAt(j);
                if(next==' '||next>='0'&&next<='9'||(ru?russian(next):next>=33&&next<=126))j++;
                else break;
            }
            while(j>i+1&&text.charAt(j-1)==' ')j--;
            q.add(new Command("layout",ru?"ru":"en"));
            q.add(new Command("press",ru?"F23":"F24"));
            q.add(new Command("type",text.substring(i,j)));
            i=j;
        }
        return q;
    }
}
