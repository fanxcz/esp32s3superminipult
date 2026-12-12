package com.esp.pult;
final class Lang {
    static String t(String ru,String en) {
        String lang=java.util.Locale.getDefault().getLanguage();
        if(lang.equals("ru"))return ru;
        int n;
        switch(lang){
            case "de":n=0;break;
            case "es":n=1;break;
            case "fr":n=2;break;
            case "zh":n=3;break;
            default:return en;
        }
        String key=en.trim();
        if(key.isEmpty())return en;
        int i=en.indexOf(key);
        return en.substring(0,i)+Translations.lookup(key,n)+en.substring(i+key.length());
    }
}
