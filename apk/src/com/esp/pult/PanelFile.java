package com.esp.pult;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

final class PanelFile {
    static final int TILES = 8;
    static final String[] FIELDS = {"tile", "act", "size"};
    private static final String[] DEFAULTS = {"+", "", "64"};

    static Properties snapshot(android.content.SharedPreferences prefs, int page) {
        Properties data = new Properties();
        data.setProperty("format", "pult-panel-1");
        for (int tile = 0; tile < TILES; tile++) {
            for (int field = 0; field < FIELDS.length; field++) {
                String name = FIELDS[field];
                data.setProperty(name + tile, prefs.getString(name + (page * TILES + tile), DEFAULTS[field]));
            }
        }
        return data;
    }

    static void write(Properties data, OutputStream output) throws IOException {
        validate(data);
        data.store(output, "Pult panel");
    }

    static Properties read(InputStream input) throws IOException {
        byte[] bytes = new byte[65_537];
        int length = 0;
        while (length < bytes.length) {
            int read = input.read(bytes, length, bytes.length - length);
            if (read < 0) break;
            length += read;
        }
        if (length == bytes.length) throw new IOException("Panel file too large");
        Properties data = new Properties();
        data.load(new ByteArrayInputStream(bytes, 0, length));
        validate(data);
        return data;
    }

    private static void validate(Properties data) throws IOException {
        if (!"pult-panel-1".equals(data.getProperty("format")) || data.size() != 1 + TILES * FIELDS.length)
            throw new IOException("Invalid panel file");
        for (int i = 0; i < TILES; i++) {
            String title = data.getProperty("tile" + i);
            String action = data.getProperty("act" + i);
            String size = data.getProperty("size" + i);
            if (title == null || title.length() > 512 || action == null || action.length() > 600
                    || action.chars().anyMatch(c -> c < 32)
                    || !("64".equals(size) || "100".equals(size)))
                throw new IOException("Invalid tile");
            if (!action.trim().isEmpty() && !action.matches("#[1-8]")) Command.parse(action);
        }
    }
}
