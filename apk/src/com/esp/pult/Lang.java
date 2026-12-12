package com.esp.pult;
final class Lang {
    static String t(String ru,String en) {
        return "en".equals(java.util.Locale.getDefault().getLanguage()) ? en : ru;
    }
}
