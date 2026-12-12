package com.esp.pult;
final class Lang {
    static String t(String ru,String en) {
        return "ru".equals(java.util.Locale.getDefault().getLanguage()) ? ru : en;
    }
}
