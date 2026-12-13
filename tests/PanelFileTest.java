package com.esp.pult;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Properties;

public final class PanelFileTest {
    public static void main(String[] args) throws Exception {
        Properties data = new Properties();
        data.setProperty("format","pult-panel-1");
        for (int i = 0; i < PanelFile.TILES; i++) {
            data.setProperty("tile" + i, "Кнопка " + i);
            data.setProperty("act" + i, i == 0 ? "#1" : "press CTRL+C");
            data.setProperty("size" + i, i == 0 ? "100" : "64");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PanelFile.write(data, output);
        assert data.equals(PanelFile.read(new ByteArrayInputStream(output.toByteArray())));
        data.setProperty("size1", "300");
        output.reset();
        data.store(output, "");
        try {
            PanelFile.read(new ByteArrayInputStream(output.toByteArray()));
            throw new AssertionError("Invalid size accepted");
        } catch (IOException expected) {}
        System.out.println("PASS: panel round trip with Cyrillic and local macro references");
    }
}
