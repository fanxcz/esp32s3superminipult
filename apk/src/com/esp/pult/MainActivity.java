package com.esp.pult;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int BG = 0xFF0D151D, PANEL = 0xFF15222E, CONTROL = 0xFF243646;
    private static final int TEXT = 0xFFE9F2FA, MUTED = 0xFFACBFCE, ACCENT = 0xFF83F3CA;
    private static final int ERROR = 0xFFFFB8AB, OUTLINE = 0xFF354D5D;
    private static final String DEFAULT_HOST = "192.168.4.1";
    private static final int DEFAULT_PORT = 8765;
    private static final String[] TABS = {"Пульт", "Ввод", "Макросы", "Плата"};
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> journal = new ArrayDeque<>();
    private final Object playback = new Object();
    private SharedPreferences prefs;
    private Link link;
    private int generation;
    private boolean active, ready, connectedBefore, desired = true;
    private String mode, host, channel = "", phase = "Подготовка подключения";
    private int port, tab;
    private boolean motionHint;
    private String latestStats = "Подключите плату, чтобы увидеть её показатели.";
    private String draft = "";
    private TextView status, statusDetail, feedback, statsView, journalView;
    private Button[] navButtons;
    private LinearLayout body;
    private ScrollView scroll;
    private EditText textField;
    private JSONArray recording;
    private long lastRecorded;

    private final Runnable reconnect = () -> connect(mode.equals("ble") ? "ble" : "wifi");
    private final Runnable telemetry = () -> {
        send(new Command("stats"), false);
        scheduleStats();
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("remote_v2", MODE_PRIVATE);
        mode = prefs.getString("mode", "auto");
        host = prefs.getString("host", DEFAULT_HOST);
        port = prefs.getInt("port", DEFAULT_PORT);
        if (state != null) {
            tab = Math.max(0, Math.min(TABS.length - 1, state.getInt("tab")));
            draft = state.getString("draft", "");
            desired = state.getBoolean("desired", true);
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        if (desired) connect(mode.equals("ble") ? "ble" : "wifi");
        else updateStatus("Отключено", false);
    }

    @Override protected void onStop() {
        active = false;
        disconnect();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", tab);
        state.putString("draft", textField == null ? draft : textField.getText().toString());
        state.putBoolean("desired", desired);
        super.onSaveInstanceState(state);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        render();
    }

    private void build() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setPadding(dp(13), dp(6), dp(13), dp(4));
        LinearLayout header = row();
        TextView title = label("Пульт ESP32", 25, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("Сброс HID", ERROR, () -> {
            ui.removeCallbacksAndMessages(playback);
            recording = null;
            if (tab == 2) render();
            send(new Command("panic"), true);
        }));
        root.addView(header);

        LinearLayout connection = card();
        status = label("", 16, ACCENT);
        status.setTypeface(null, Typeface.BOLD);
        statusDetail = label("", 13, MUTED);
        connection.addView(status);
        connection.addView(statusDetail);
        connection.setOnClickListener(v -> select(3));
        connection.setFocusable(true);
        add(root, connection, 5);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = column();
        body.setPadding(0, dp(7), 0, dp(10));
        body.setFocusableInTouchMode(true);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        feedback = label("", 13, MUTED);
        feedback.setVisibility(View.GONE);
        feedback.setMaxLines(2);
        root.addView(feedback, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout navigation = row();
        navButtons = new Button[TABS.length];
        for (int i = 0; i < TABS.length; i++) {
            final int screen = i;
            navButtons[i] = button(TABS[i], TEXT, () -> select(screen));
            weighted(navigation, navButtons[i]);
        }
        add(root, navigation, 4);
        setContentView(root);
        updateStatus(phase, ready);
        render();
    }

    private void select(int screen) {
        if (screen == tab) return;
        var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(body.getWindowToken(), 0);
        tab = screen;
        render();
    }

    private void render() {
        if (textField != null) draft = textField.getText().toString();
        textField = null;
        statsView = null;
        journalView = null;
        body.removeAllViews();
        for (int i = 0; i < navButtons.length; i++) {
            style(navButtons[i], i == tab ? ACCENT : CONTROL, i == tab ? BG : TEXT);
            navButtons[i].setSelected(i == tab);
        }
        switch (tab) {
            case 0: remote(); break;
            case 1: typing(); break;
            case 2: macros(); break;
            case 3: device(); break;
            default: throw new IllegalStateException();
        }
        body.requestFocus();
        scroll.scrollTo(0, 0);
    }

    private void remote() {
        LinearLayout mouse = section("Мышь");
        Trackpad pad = new Trackpad(this, new Trackpad.Gestures() {
            public void move(int x, int y) { send(new Command("move", "" + x, "" + y), false); }
            public void scroll(int n) { send(new Command("scroll", "" + n), false); }
            public void key(String key) { send(new Command("press", key), true); }
            public void click() { send(new Command("click", "l"), true); }
        });
        pad.setBackground(shape(0xFF101D27, 16, OUTLINE));
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        mouse.addView(pad, new LinearLayout.LayoutParams(-1, dp(landscape ? 164 : 230)));
        add(mouse, label("Один палец — курсор и клик · два — прокрутка", 13, MUTED), 7);
        keys(mouse, new String[]{"Левый", "Средний", "Правый"}, new String[]{"click l", "click m", "click r"});
        keys(mouse, new String[]{"Двойной клик", "Зажать левую", "Отпустить"},
                new String[]{"dclick l", "down l", "up l"});
        TextView speedLabel = label("Чувствительность", 13, MUTED);
        add(mouse, speedLabel, 7);
        SeekBar speed = new SeekBar(this);
        speed.setMax(30);
        speed.setProgress(prefs.getInt("speed", 9));
        speed.setContentDescription("Чувствительность трекпада");
        speed.setProgressTintList(ColorStateList.valueOf(ACCENT));
        speed.setThumbTintList(ColorStateList.valueOf(ACCENT));
        pad.setSensitivity(0.5f + speed.getProgress() / 10f);
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                pad.setSensitivity(0.5f + progress / 10f);
                if (user) prefs.edit().putInt("speed", progress).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        mouse.addView(speed);

        LinearLayout media = section("Звук и воспроизведение");
        keys(media, new String[]{"Тише", "Без звука", "Громче"}, new String[]{"voldown", "mute", "volup"});
        keys(media, new String[]{"Назад", "Пуск / пауза", "Вперёд"}, new String[]{"prev", "playpause", "next"});

        LinearLayout windows = section("Окна ПК");
        keys(windows, new String[]{"Смена окна", "Рабочий стол", "Блокировка"},
                new String[]{"alt_tab", "desktop", "lock"});
        keys(windows, new String[]{"Диспетчер задач", "Снимок экрана"}, new String[]{"taskmgr", "press PRTSC"});
        add(windows, label("Жесты тремя пальцами: ← смена окна, → рабочий стол, ↑ блокировка, ↓ диспетчер задач.", 13, MUTED), 7);
    }

    private void typing() {
        LinearLayout card = section("Напечатать на ПК");
        textField = input("Текст", draft, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        textField.setMinLines(3);
        textField.setMaxLines(6);
        card.addView(textField);
        LinearLayout actions = row();
        weighted(actions, button("Отправить", ACCENT, () -> {
            String text = textField.getText().toString();
            if (text.trim().isEmpty()) notice("Введите текст", false);
            else if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) notice("Отправляйте по одной строке", false);
            else run("type " + text);
        }));
        weighted(actions, button("Сохранить фразу", TEXT, this::savePhrase));
        add(card, actions, 6);
        add(card, label("В прошивке из GitHub кириллица использует русскую раскладку ПК и Alt+Shift.", 13, MUTED), 7);
        LinearLayout phrases = section("Сохранённые фразы");
        SharedPreferences store = getSharedPreferences("snips", MODE_PRIVATE);
        int count = 0;
        for (int i = 0; i < 12; i++) {
            String phrase = store.getString("s" + i, "");
            if (phrase.isEmpty()) continue;
            count++;
            String key = "s" + i;
            Button item = button(phrase, TEXT, () -> {
                textField.setText(phrase);
                textField.setSelection(phrase.length());
            });
            item.setMaxLines(2);
            item.setOnLongClickListener(v -> confirmDelete("Удалить фразу?", () -> {
                store.edit().remove(key).apply();
                render();
            }));
            add(phrases, item, 4);
        }
        if (count == 0) phrases.addView(label("Здесь появятся сохранённые фразы.", 14, MUTED));
        LinearLayout keyboard = section("Клавиши");
        keys(keyboard, new String[]{"Esc", "Tab", "Enter", "⌫"},
                new String[]{"press ESC", "press TAB", "press ENTER", "press BACKSPACE"});
        keys(keyboard, new String[]{"←", "↑", "↓", "→"},
                new String[]{"press LEFT", "press UP", "press DOWN", "press RIGHT"});
        keys(keyboard, new String[]{"Копировать", "Вставить", "Отменить"},
                new String[]{"press CTRL+C", "press CTRL+V", "press CTRL+Z"});
        keys(keyboard, new String[]{"Русская", "Английская", "Сменить"},
                new String[]{"layout ru", "layout en", "layout toggle"});
    }

    private void savePhrase() {
        String text = textField.getText().toString().trim();
        if (text.isEmpty()) {
            notice("Введите фразу", false);
            return;
        }
        SharedPreferences store = getSharedPreferences("snips", MODE_PRIVATE);
        for (int i = 0; i < 12; i++) {
            if (!store.contains("s" + i)) {
                store.edit().putString("s" + i, text).apply();
                render();
                notice("Фраза сохранена", false);
                return;
            }
        }
        notice("Список заполнен. Удерживайте фразу для удаления.", false);
    }

    private void macros() {
        LinearLayout card = section("Запись макроса");
        add(card, label(recording == null
                ? "Начните запись, затем используйте кнопки пульта или клавиатуры."
                : "Запись идёт · действия с мышью и клавишами сохраняются, движение курсора пропускается.",
                14, MUTED), 0);
        LinearLayout controls = row();
        weighted(controls, button(recording == null ? "Начать запись" : "Сохранить запись", ACCENT, this::toggleRecording));
        weighted(controls, button("Остановить запуск", TEXT, () -> {
            ui.removeCallbacksAndMessages(playback);
            send(new Command("panic"), true);
        }));
        add(card, controls, 8);
        LinearLayout saved = section("Сохранённые макросы");
        SharedPreferences store = getSharedPreferences("macros", MODE_PRIVATE);
        boolean empty = true;
        for (int i = 0; i < 8; i++) {
            final int slot = i;
            String value = store.getString("m" + i, "");
            if (value.isEmpty()) continue;
            empty = false;
            String name = store.getString("n" + i, "");
            if (name.isEmpty()) name = "Макрос " + (i + 1);
            String currentName = name;
            LinearLayout holder = row();
            weighted(holder, button("▶  " + name, TEXT, () -> play(value)));
            holder.addView(button("Правка", TEXT, () -> {
                EditText edit = input("Название", currentName, InputType.TYPE_CLASS_TEXT);
                new AlertDialog.Builder(this).setTitle("Название макроса").setView(edit)
                        .setPositiveButton("Сохранить", (dialog, which) -> {
                            store.edit().putString("n" + slot, edit.getText().toString().trim()).apply();
                            render();
                        }).setNeutralButton("Удалить", (dialog, which) -> confirmDelete("Удалить макрос?", () -> {
                            store.edit().remove("m" + slot).remove("n" + slot).apply();
                            render();
                        })).setNegativeButton("Отмена", null).show();
            }));
            add(saved, holder, 4);
        }
        if (empty) saved.addView(label("Макросов пока нет.", 14, MUTED));
    }

    private void toggleRecording() {
        if (recording == null) {
            if (!ready) {
                notice("Сначала подключите плату", true);
                return;
            }
            ui.removeCallbacksAndMessages(playback);
            recording = new JSONArray();
            lastRecorded = 0;
            render();
            notice("Запись началась", false);
            return;
        }
        JSONArray result = recording;
        if (result.length() == 0) {
            recording = null;
            render();
            notice("Запись пуста", false);
            return;
        }
        SharedPreferences store = getSharedPreferences("macros", MODE_PRIVATE);
        int slot = 0;
        while (slot < 8 && store.contains("m" + slot)) slot++;
        if (slot == 8) {
            notice("Все слоты заняты. Удалите макрос и нажмите «Сохранить запись».", true);
            return;
        }
        final int index = slot;
        EditText name = input("Название", "Макрос " + (index + 1), InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this).setTitle("Сохранить макрос").setView(name)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    store.edit().putString("m" + index, result.toString())
                            .putString("n" + index, name.getText().toString().trim()).apply();
                    recording = null;
                    render();
                    notice("Макрос сохранён", false);
                }).setNegativeButton("Продолжить запись", null)
                .setNeutralButton("Удалить запись", (dialog, which) -> {
                    recording = null;
                    render();
                }).show();
    }

    private JSONArray macroData(String stored) throws JSONException {
        if (stored.startsWith("[")) return new JSONArray(stored);
        JSONArray result = new JSONArray();
        for (String line : stored.split("\n")) {
            String[] parts = line.split("\\|", -1);
            if (parts.length < 2) throw new JSONException("строка макроса повреждена");
            String[] args = java.util.Arrays.copyOfRange(parts, 2, parts.length);
            result.put(new Command(parts[1], args).json(0).put("delay", Long.parseLong(parts[0])));
        }
        return result;
    }

    private void play(String stored) {
        if (!ready || recording != null) {
            notice(recording != null ? "Сначала завершите запись" : "Сначала подключите плату", true);
            return;
        }
        ui.removeCallbacksAndMessages(playback);
        try {
            JSONArray steps = macroData(stored);
            if (steps.length() > 100) throw new JSONException("слишком много шагов");
            int session = generation;
            long time = SystemClock.uptimeMillis();
            for (int i = 0; i < steps.length(); i++) {
                JSONObject step = steps.getJSONObject(i);
                Command command = Command.fromJson(step);
                time += Math.max(i == 0 ? 0 : 35, Math.min(2_000, step.optLong("delay")));
                ui.postAtTime(() -> {
                    if (session != generation || !send(command, true)) ui.removeCallbacksAndMessages(playback);
                }, playback, time);
            }
            notice("Запущен макрос · шагов: " + steps.length(), false);
        } catch (JSONException | IllegalArgumentException error) {
            ui.removeCallbacksAndMessages(playback);
            notice("Этот макрос не удалось прочитать", true);
        }
    }

    private void device() {
        LinearLayout connection = section("Подключение");
        add(connection, label("Wi-Fi: подключите телефон к ESP32-HID-AP в настройках. Заводской пароль — 12345678. Если Android спросит, оставаться ли в сети без интернета, выберите «Да».", 13, MUTED), 0);
        add(connection, button("Открыть настройки Wi-Fi", TEXT,
                () -> startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS))), 7);
        EditText address = input("Адрес платы", host, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText portField = input("Порт", "" + port, InputType.TYPE_CLASS_NUMBER);
        address.setContentDescription("Адрес платы");
        portField.setContentDescription("Порт WebSocket");
        LinearLayout endpoints = row();
        endpoints.addView(address, new LinearLayout.LayoutParams(0, -2, 2.5f));
        endpoints.addView(portField, new LinearLayout.LayoutParams(0, -2, 1));
        add(connection, endpoints, 8);
        LinearLayout modes = row();
        weighted(modes, button("Авто", mode.equals("auto") ? ACCENT : TEXT,
                () -> choose("auto", address, portField)));
        weighted(modes, button("Wi-Fi", mode.equals("wifi") ? ACCENT : TEXT,
                () -> choose("wifi", address, portField)));
        weighted(modes, button("Bluetooth", mode.equals("ble") ? ACCENT : TEXT,
                () -> choose("ble", address, portField)));
        add(connection, modes, 5);
        add(connection, button("Отключить", TEXT, () -> {
            desired = false;
            disconnect();
            updateStatus("Отключено", false);
        }), 5);
        add(connection, label("В режиме «Авто» приложение пробует Bluetooth после ошибки Wi-Fi, если разрешение уже выдано.", 13, MUTED), 8);

        LinearLayout profiles = section("Профили");
        SharedPreferences store = getSharedPreferences("profiles", MODE_PRIVATE);
        for (int i = 0; i < 8; i++) {
            String key = "p" + i;
            String raw = store.getString(key, "");
            if (raw.isEmpty()) continue;
            String[] parts = raw.split("=", 3);
            String name = parts.length >= 2 ? parts[0] : "Плата";
            String ip = parts.length >= 2 ? parts[1] : parts[0];
            String storedPort = parts.length >= 3 ? parts[2] : "" + DEFAULT_PORT;
            Button saved = button(name + " · " + ip, TEXT, () -> {
                address.setText(ip);
                portField.setText(storedPort);
                choose("wifi", address, portField);
            });
            saved.setOnLongClickListener(v -> confirmDelete("Удалить профиль?", () -> {
                store.edit().remove(key).apply();
                render();
            }));
            add(profiles, saved, 4);
        }
        add(profiles, button("Сохранить адрес как профиль", TEXT, () -> {
            String ip = address.getText().toString().trim();
            int number = parsePort(portField.getText().toString());
            if (!validAddress(ip) || number < 1) {
                notice("Проверьте адрес и порт платы", true);
                return;
            }
            int slot = 0;
            while (slot < 8 && store.contains("p" + slot)) slot++;
            if (slot == 8) {
                notice("Все слоты заняты. Удерживайте профиль для удаления.", true);
                return;
            }
            String key = "p" + slot;
            EditText name = input("Название профиля", ip, InputType.TYPE_CLASS_TEXT);
            new AlertDialog.Builder(this).setTitle("Сохранить профиль").setView(name)
                    .setPositiveButton("Сохранить", (dialog, which) -> {
                        String value = name.getText().toString().trim().replace('=', ' ');
                        store.edit().putString(key, value + "=" + ip + "=" + number).apply();
                        render();
                    }).setNegativeButton("Отмена", null).show();
        }), 5);

        LinearLayout telemetryCard = section("Показатели платы");
        statsView = label(latestStats, 14, TEXT);
        telemetryCard.addView(statsView);
        keys(telemetryCard, new String[]{"Обновить", "Проверить связь"}, new String[]{"stats", "ping"});

        LinearLayout console = section("Команды и журнал");
        EditText line = input("Например: status", "", InputType.TYPE_CLASS_TEXT);
        line.setSingleLine(true);
        console.addView(line);
        add(console, button("Выполнить", ACCENT, () -> run(line.getText().toString())), 5);
        journalView = label(journalText(), 12, MUTED);
        journalView.setTypeface(Typeface.MONOSPACE);
        journalView.setTextIsSelectable(true);
        add(console, journalView, 8);
    }

    private void choose(String selected, EditText address, EditText portField) {
        String ip = address.getText().toString().trim();
        int number = parsePort(portField.getText().toString());
        if (!selected.equals("ble") && (!validAddress(ip) || number < 1)) {
            notice("Укажите IPv4 или имя платы и порт от 1 до 65535", true);
            return;
        }
        if (!selected.equals("ble")) {
            host = ip;
            port = number;
        }
        mode = selected;
        desired = true;
        prefs.edit().putString("mode", mode).putString("host", host).putInt("port", port).apply();
        render();
        if (mode.equals("ble") && !bleAllowed()) {
            disconnect();
            updateStatus("Разрешите поиск Bluetooth-устройств", false);
            requestPermissions(blePermissions(), 41);
        } else {
            connect(mode.equals("ble") ? "ble" : "wifi");
        }
    }

    private static boolean validAddress(String value) {
        return value.length() <= 253 && value.matches("[a-zA-Z0-9](?:[a-zA-Z0-9.-]*[a-zA-Z0-9])?");
    }

    private static int parsePort(String text) {
        try {
            int value = Integer.parseInt(text.trim());
            return value >= 1 && value <= 65535 ? value : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private String[] blePermissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    private boolean bleAllowed() {
        for (String permission : blePermissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != 41 || !mode.equals("ble")) return;
        if (bleAllowed()) {
            if (active && desired) connect("ble");
        } else {
            desired = false;
            updateStatus("Bluetooth · доступ запрещён", false);
            notice("Управление разрешениями доступно в настройках Android.", true);
        }
    }

    private void connect(String type) {
        disconnect();
        if (!active || !desired) return;
        channel = type;
        if (type.equals("ble") && !bleAllowed()) {
            updateStatus("Bluetooth · откройте «Плата» и разрешите поиск", false);
            return;
        }
        int session = generation;
        Link.Listener listener = new Link.Listener() {
            @Override public void state(String message, boolean available, boolean ended) {
                ui.post(() -> {
                    if (session != generation || !active) return;
                    boolean wasReady = ready;
                    updateStatus(message, available);
                    appendJournal(message);
                    if (available) {
                        connectedBefore = true;
                        send(new Command("stats"), false);
                        scheduleStats();
                    } else if (ended) {
                        ui.removeCallbacksAndMessages(playback);
                        ui.removeCallbacks(telemetry);
                        setStats("Связь прервана. Последние ответы доступны в журнале.");
                        if (message.contains("прошивка")) return;
                        if (mode.equals("auto") && type.equals("wifi") && bleAllowed()) {
                            ui.postDelayed(() -> {
                                if (session == generation) connect("ble");
                            }, 850);
                        } else if (wasReady || connectedBefore) {
                            ui.postDelayed(reconnect, 4_000);
                        }
                    }
                });
            }

            @Override public void reply(Command command, String reply, long milliseconds) {
                ui.post(() -> {
                    if (session == generation && ready) onReply(command, reply, milliseconds);
                });
            }
        };
        link = type.equals("ble") ? new BleLink(this, listener)
                : new WifiLink(getSystemService(ConnectivityManager.class), host, port, listener);
        link.start();
    }

    private void scheduleStats() {
        ui.removeCallbacks(telemetry);
        if (ready && active) ui.postDelayed(telemetry, 15_000);
    }

    private void disconnect() {
        generation++;
        ready = false;
        ui.removeCallbacksAndMessages(null);
        if (link != null) link.close();
        link = null;
    }

    private void updateStatus(String detail, boolean available) {
        phase = detail;
        ready = available;
        status.setText(available ? "●  Плата на связи" : "○  Плата не подключена");
        status.setTextColor(available ? ACCENT : MUTED);
        statusDetail.setText(detail);
    }

    private boolean run(String raw) {
        try {
            return send(Command.parse(raw), true);
        } catch (IllegalArgumentException error) {
            notice(error.getMessage(), true);
            return false;
        }
    }

    private boolean send(Command command, boolean report) {
        if (!ready || link == null) {
            if (report || (command.isMotion() && !motionHint)) {
                motionHint = command.isMotion();
                notice("Подключите ESP32 в разделе «Плата».", true);
            }
            return false;
        }
        motionHint = false;
        String error = link.send(command);
        if (error != null) {
            if (command.name.equals("stats")) setStats(error);
            if (report) notice(error, true);
            return false;
        }
        if (report && !command.isMotion()) {
            appendJournal("› " + command.raw());
            if (recording != null && isRecordable(command) && recording.length() < 100) {
                long time = SystemClock.uptimeMillis();
                long delay = lastRecorded == 0 ? 0 : Math.min(time - lastRecorded, 2000);
                lastRecorded = time;
                try {
                    recording.put(command.json(0).put("delay", delay));
                    if (recording.length() == 100) notice("Достигнут предел записи · 100 шагов", false);
                } catch (JSONException ignored) { }
            }
        }
        return true;
    }

    private static boolean isRecordable(Command command) {
        switch (command.name) {
            case "stats": case "status": case "ping": case "help": case "panic":
                return false;
            default: return true;
        }
    }

    private void onReply(Command command, String raw, long duration) {
        String reply = raw.trim();
        if (command.isMotion()) return;
        if (command.name.equals("ping")) {
            statusDetail.setText(phase + "  ·  " + duration + " мс");
            return;
        }
        if (command.name.equals("stats")) {
            try {
                JSONObject values = new JSONObject(reply);
                long seconds = values.getLong("uptime_ms") / 1000;
                String temperature = values.optString("temp_c", "—");
                setStats(String.format(Locale.getDefault(),
                        "Время работы   %d мин %02d с\nПамять   %s байт\nТемпература   %s °C\n"
                        + "Канал Wi-Fi   %s     RSSI   %s\nКлиенты   %s     Станции   %s\nIP платы   %s",
                        seconds / 60, seconds % 60, values.optString("free_heap", "—"), temperature,
                        values.optString("channel", "—"), values.optString("rssi", "—"),
                        values.optString("clients", "—"), values.optString("stations", "—"), values.optString("ip", "—")));
            } catch (JSONException error) {
                String hint = channel.equals("ble")
                        ? "Ответ статистики неполный или не поддерживается. Проверьте через Wi-Fi."
                        : "Плата вернула некорректную статистику. См. журнал.";
                setStats(hint);
                appendJournal("‹ stats: " + reply);
            }
            return;
        }
        boolean error = reply.startsWith("unknown") || reply.startsWith("usage") || reply.startsWith("err");
        appendJournal("‹ " + (reply.isEmpty() ? "пустой ответ" : reply));
        if (error) notice(reply, true);
        else if (!reply.isEmpty() && !reply.equals("ok")) notice(reply, false);
        else if (command.name.equals("type")) notice("Плата приняла текст", false);
        else if (command.name.equals("panic")) notice("Плата отпустила клавиши и кнопки", false);
    }

    private void setStats(String value) {
        latestStats = value;
        if (statsView != null) statsView.setText(value);
    }

    private void appendJournal(String line) {
        if (journal.size() == 35) journal.removeFirst();
        journal.addLast(line.substring(0, Math.min(line.length(), 280)).replace('\r', ' ').replace('\n', ' '));
        if (journalView != null) journalView.setText(journalText());
    }

    private String journalText() {
        return journal.isEmpty() ? "Ответы платы появятся здесь." : String.join("\n", journal);
    }

    private void notice(String message, boolean error) {
        feedback.setText(message);
        feedback.setTextColor(error ? ERROR : ACCENT);
        feedback.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideNotice);
        ui.postDelayed(hideNotice, 4_000);
    }

    private final Runnable hideNotice = () -> feedback.setVisibility(View.GONE);

    private boolean confirmDelete(String title, Runnable remove) {
        new AlertDialog.Builder(this).setTitle(title).setPositiveButton("Удалить", (dialog, which) -> remove.run())
                .setNegativeButton("Отмена", null).show();
        return true;
    }

    private LinearLayout section(String title) {
        LinearLayout result = card();
        TextView heading = label(title, 18, TEXT);
        heading.setTypeface(null, Typeface.BOLD);
        result.addView(heading);
        heading.setPadding(0, 0, 0, dp(7));
        add(body, result, 8);
        return result;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout result = column();
        result.setBackground(shape(PANEL, 17, OUTLINE));
        result.setPadding(dp(13), dp(10), dp(13), dp(10));
        return result;
    }

    private void keys(LinearLayout card, String[] labels, String[] commands) {
        LinearLayout group = row();
        for (int i = 0; i < labels.length; i++) {
            String command = commands[i];
            weighted(group, button(labels[i], TEXT, () -> run(command)));
        }
        add(card, group, 6);
    }

    private void add(LinearLayout box, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        box.addView(child, params);
    }

    private void weighted(LinearLayout row, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginEnd(dp(3));
        row.addView(view, params);
    }

    private TextView label(String content, int size, int color) {
        TextView text = new TextView(this);
        text.setText(content);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private EditText input(String hint, String value, int type) {
        EditText field = new EditText(this);
        field.setTextColor(TEXT);
        field.setHintTextColor(MUTED);
        field.setTextSize(15);
        field.setPadding(dp(11), dp(10), dp(11), dp(10));
        field.setBackground(shape(BG, 10, OUTLINE));
        field.setHint(hint);
        field.setInputType(type);
        field.setText(value);
        return field;
    }

    private Button button(String text, int color, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(13);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(5), dp(5), dp(5), dp(5));
        style(button, CONTROL, color);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void style(Button button, int background, int color) {
        button.setTextColor(color);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x447AB5B5), shape(background, 10, 0), null));
    }

    private GradientDrawable shape(int color, int corner, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(corner));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
