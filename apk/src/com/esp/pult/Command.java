package com.esp.pult;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class Command {
    final long created=System.nanoTime();
    final String name;
    final String[] args;

    Command(String name, String... args) {
        this.name = name.toLowerCase(Locale.ROOT);
        this.args = args.clone();
        if (!this.name.matches("[a-z][a-z0-9_]*") || args.length > 8 || this.name.length() > 63) {
            throw new IllegalArgumentException(Lang.t("Проверьте имя и аргументы команды","Check command name and arguments"));
        }
        for (String arg : args) {
            if (arg.getBytes(StandardCharsets.UTF_8).length > 255) {
                throw new IllegalArgumentException(Lang.t("Аргумент команды длиннее 255 байт (лимит прошивки)","Invalid command argument"));
            }
        }
        byte[] line = bytes();
        if (line.length > 550 || raw().indexOf(0) >= 0) {
            throw new IllegalArgumentException(Lang.t("Команда слишком длинная или содержит нулевой байт","Command too long"));
        }
    }

    static Command parse(String line) {
        String[] parts = line.trim().split("\\s+", 2);
        String name = parts[0].toLowerCase(Locale.ROOT);
        if (parts.length == 1) return new Command(name);
        if (name.equals("move") || name.equals("game") || name.equals("move_smooth") || name.equals("drag")
                || name.equals("typed") || name.equals("at") || name.equals("setnet")
                || name.equals("settime") || name.equals("sdwrite")) {
            int limit = name.equals("sdwrite") ? 2 : name.equals("at") ? 2 : 8;
            return new Command(name, parts[1].split("\\s+", limit));
        }
        return new Command(name, parts[1]);
    }

    static Command fromJson(JSONObject json) throws JSONException {
        JSONArray values = json.getJSONArray("args");
        String[] args = new String[values.length()];
        for (int i = 0; i < args.length; i++) args[i] = values.getString(i);
        return new Command(json.getString("cmd"), args);
    }

    JSONObject json(int id) throws JSONException {
        return new JSONObject().put("id", id).put("cmd", name).put("args", new JSONArray(Arrays.asList(args)));
    }

    static void checkStatus(String reply) throws java.io.IOException {
        String status = reply.trim().toLowerCase(Locale.ROOT);
        if (status.equals("pong")) throw new java.io.IOException(Lang.t("прошивка перепутала команды. Установите исправленную версию","Firmware restarted"));
        if (!status.startsWith("ssid=")) throw new java.io.IOException(Lang.t("устройство не ответило на status","Device did not respond"));
    }

    static void checkPing(String reply) throws java.io.IOException {
        String ping = reply.trim().toLowerCase(Locale.ROOT);
        if (ping.startsWith("echo=")) throw new java.io.IOException(Lang.t("прошивка перепутала команды. Установите исправленную версию","Firmware restarted"));
        if (!ping.equals("pong")) throw new java.io.IOException(Lang.t("устройство не ответило на ping","Device unavailable"));
    }

    String raw() { return args.length == 0 ? name : name + " " + String.join(" ", args); }
    byte[] bytes() { return raw().getBytes(StandardCharsets.UTF_8); }
    Command mergeMotion(Command next) {
        if (!isMotion() || !name.equals(next.name) || args.length != next.args.length) return null;
        int expected = name.equals("move") ? 2 : 1;
        if (args.length != expected) return null;
        String[] result = new String[expected];
        int limit = name.equals("move") ? 4096 : 127;
        for (int i = 0; i < expected; i++) {
            try {
                long sum = (long) Integer.parseInt(args[i]) + Integer.parseInt(next.args[i]);
                if (sum < -limit || sum > limit) return null;
                result[i] = Long.toString(sum);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return new Command(name, result);
    }

    boolean isMotion() { return name.equals("move") || name.equals("scroll"); }
}
