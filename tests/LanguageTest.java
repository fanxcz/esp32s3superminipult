package com.esp.pult;
import java.util.Locale;
public class LanguageTest {
    public static void main(String[] args) {
        for (String tag : new String[]{"ru-RU","ru-KZ","en-US","en-GB","es-MX","de-DE","fr-FR","zh-CN","ar-EG","ja-JP"}) {
            Locale.setDefault(Locale.forLanguageTag(tag));
            String expected = java.util.Map.of("ru","Пульт","de","Fernbedienung","es","Mando","fr","Télécommande","zh","遥控").getOrDefault(tag.substring(0,2),"Remote");
            if (!Lang.t("Пульт","Remote").equals(expected)) throw new AssertionError(tag);
        }
        System.out.println("PASS: language selection for 10 locales");
    }
}
