package com.esp.pult;
import java.util.*;
public class TextPlanTest {
 public static void main(String[] args){
    for(String line:new String[]{"Hello","Привет","Hello Мир 123! Ёж / abc","  A Б  ","123 #@%","a".repeat(140),"Привет, Windows!","abc\tDEF"}){
        for(boolean initial:new boolean[]{false,true}){
            boolean boardRu=initial,hostRu=!initial;
            StringBuilder output=new StringBuilder();
            for(Command c:TextPlan.make(line)){
                String v=c.args[0];
                if(c.name.equals("layout")){if(boardRu!=v.equals("ru"))hostRu=!hostRu;boardRu=v.equals("ru");}
                else if(c.name.equals("press")){
                    if(v.equals("SPACE"))output.append(' ');
                    else if(v.equals("TAB"))output.append('\t');
                    else hostRu=v.equals("F23");
                }else{
                    assert boardRu==hostRu;
                    assert v.equals(v.trim());
                    for(char x:v.toCharArray())if(Character.isLetter(x))assert hostRu==TextPlan.russian(x);
                    output.append(v);
                }
            }
            assert line.equals(output.toString());
        }
    }
    try{TextPlan.make("🙂");throw new AssertionError();}catch(IllegalArgumentException ok){}
    System.out.println("PASS: mixed EN/RU and whitespace, both simulated layout mismatches");
 }
}
