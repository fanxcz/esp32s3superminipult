package com.esp.pult;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;

/** A data-only panel. No macros, paths or arbitrary command strings. */
final class NativePanel {
    static final int LIMIT = 4096;
    String name;
    final ArrayList<Key> keys = new ArrayList<>();

    static final class Key {
        String label, type;
        int mod = -1, code = -1;
        Boolean wide;
        byte[] report;

        void validate(boolean v2) {
            require(label != null && mod >= 0 && mod <= 15);
            require((type != null) == v2 && (wide != null) == v2);
            if ("media".equals(type)) {
                require(mod == 0);
                report = NativeV6Packet.media(code);
            } else {
                require(!v2 || "key".equals(type));
                report = NativeV6Packet.key(mod, code);
            }
        }
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid Pult panel");
    }

    private static String text(JsonReader reader, int limit) throws IOException {
        require(reader.peek() == JsonToken.STRING);
        String s = reader.nextString();
        require(s.length() <= limit && !s.trim().isEmpty());
        for (int i = 0; i < s.length();) {
            int c = s.codePointAt(i);
            require(c >= 32 && c != 127 && (c < 0xd800 || c > 0xdfff));
            i += Character.charCount(c);
        }
        return s;
    }

    private static int number(JsonReader reader) throws IOException {
        require(reader.peek() == JsonToken.NUMBER);
        return reader.nextInt();
    }

    private static Key key(JsonReader reader) throws IOException {
        HashSet<String> seen = new HashSet<>();
        Key key = new Key();
        reader.beginObject();
        while (reader.hasNext()) {
            String field = reader.nextName();
            require(seen.add(field));
            switch (field) {
                case "label": key.label = text(reader, 24); break;
                case "type": key.type = text(reader, 5); break;
                case "code": key.code = number(reader); break;
                case "mod": key.mod = number(reader); break;
                case "wide": key.wide = reader.nextBoolean(); break;
                default: throw new IllegalArgumentException(field);
            }
        }
        reader.endObject();
        return key;
    }

    static NativePanel parse(String raw) throws IOException {
        NativePanel panel = new NativePanel();
        HashSet<String> seen = new HashSet<>();
        try (JsonReader reader = new JsonReader(new StringReader(raw))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                require(seen.add(field));
                switch (field) {
                    case "version": require(number(reader) == 2); break;
                    case "name": panel.name = text(reader, 32); break;
                    case "buttons":
                        reader.beginArray();
                        while (reader.hasNext()) {
                            require(panel.keys.size() < 12);
                            panel.keys.add(key(reader));
                        }
                        reader.endArray();
                        break;
                    default: throw new IllegalArgumentException(field);
                }
            }
            reader.endObject();
            require(reader.peek() == JsonToken.END_DOCUMENT);
        }
        require(panel.name != null && seen.contains("buttons"));
        for (Key key : panel.keys) key.validate(seen.contains("version"));
        return panel;
    }
}
