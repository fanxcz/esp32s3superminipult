package com.esp.pult;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * PULT — пульт ПК через ESP32-S3 (USB HID).
 * Телефон -> Wi-Fi "ESP32-HID-AP" -> плата -> USB -> ПК.
 * Автоподключение: WifiNetworkSpecifier (Android 10+) или legacy addNetwork.
 */
public class MainActivity extends Activity implements WsClient.Listener {

    private static final String SSID = "ESP32-HID-AP";
    private static final String PASS = "12345678";
    private static final String HOST = "192.168.4.1";
    private static final int PORT = 8765;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView statusView, logView, sensLabel, pingView, dashView;
    private Vibrator vibrator;
    private EditText hostView, keyField;
    private SeekBar sensBar;
    private Button connectBtn, absBtn, dragBtn, bleBtn;
    private PadView pad;
    private WsClient client;
    private BleClient ble;
    private boolean useBle = false;
    private String autoIp = null;
    private int wsFailTicks = 0, bleFailTicks = 0;
    private static final int[] ACCENTS = {0xFF66EEAA, 0xFF6AA8FF, 0xFFFFB86A, 0xFFFF7A9E};
    private int accentIdx = 0;
    private int accent() { return ACCENTS[accentIdx]; }
    private boolean langEn = false;
    private String tr(String ru, String en) { return langEn ? en : ru; }

    // палитра тем (light/dark)
    private boolean themeLight;
    private int bgTop, bgBottom, cardBg, cardStroke, inputBg;
    private int textMain, textSub, textHint;
    private void applyTheme(boolean light) {
        themeLight = light;
        if (light) {
            bgTop = 0xFFF2F5F9; bgBottom = 0xFFE4EAF2;
            cardBg = 0xFFFFFFFF; cardStroke = 0xFFD5DEE9;
            inputBg = 0xFFEDF1F7;
            textMain = 0xFF1B2530; textSub = 0xFF5A6B7D; textHint = 0xFF8A99A8;
        } else {
            bgTop = bgTop; bgBottom = bgBottom;
            cardBg = cardBg; cardStroke = cardStroke;
            inputBg = inputBg;
            textMain = textMain; textSub = textSub; textHint = textHint;
        }
    }
    private String pendingCmd = null;
    private ConnectivityManager cm;
    private Network boardNetwork;
    private float sensitivity = 1f;
    private boolean absMode = true;
    private boolean dragOn = false;
    private int padDx, padDy;
    private boolean padFlushScheduled;
    private float curPX = 960f, curPY = 540f;
    private static final float PAD_VW = 1920f, PAD_VH = 1080f;

    private final Runnable padFlush = () -> {
        padFlushScheduled = false;
        if (isConnected() && (padDx != 0 || padDy != 0)) {
            dispatch("move", String.valueOf(padDx), String.valueOf(padDy));
        }
        padDx = 0; padDy = 0;
    };

    // ---------------------------------------------------------------- UI

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        accentIdx = getSharedPreferences("ui", MODE_PRIVATE).getInt("accent", 0) % ACCENTS.length;
        langEn = getSharedPreferences("ui", MODE_PRIVATE).getInt("lang", 0) == 1;
        applyTheme(getSharedPreferences("ui", MODE_PRIVATE).getInt("theme", 0) == 1);
        handleCmdIntent(getIntent());

        ScrollView scroll = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bgTop, bgBottom});
        scroll.setBackground(bg);
        getWindow().setStatusBarColor(bgTop);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(24));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
        int uiFlags = themeLight ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0;
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);

        // ---- шапка ----
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(2), 0, dp(12));
        View logo = new View(this);
        GradientDrawable lg = new GradientDrawable();
        lg.setColor(accent());
        lg.setCornerRadius(dp(7));
        logo.setBackground(lg);
        head.addView(logo, new LinearLayout.LayoutParams(dp(16), dp(16)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        TextView appName = tv("PULT", textMain, 22);
        appName.setTypeface(null, Typeface.BOLD);
        titles.addView(appName);
        titles.addView(tv("ESP32 HID REMOTE · v1.1", textSub, 11));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(head, LP(-1, -2, 0));

        // ---- статус ----
        LinearLayout connCard = card(tr("СОЕДИНЕНИЕ","CONNECTION"));
        statusView = tv("○ ищу плату...", textSub, 14);
        connCard.addView(statusView, LP(-1, -2, 0));
        pingView = tv("ping: —", textHint, 12);
        connCard.addView(pingView, LP(-1, -2, 2));

        LinearLayout ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        hostView = input(HOST, "IP платы");
        ipRow.addView(hostView, new LinearLayout.LayoutParams(0, -2, 1f));
        connectBtn = button("CONNECT", 0xFF2A8C66);
        connectBtn.setOnClickListener(v -> manualConnect());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(90), -2);
        bp.setMargins(dp(6), 0, 0, 0);
        ipRow.addView(connectBtn, bp);
        connCard.addView(ipRow, LP(-1, -2, 4));

        LinearLayout chRow = new LinearLayout(this);
        chRow.setOrientation(LinearLayout.HORIZONTAL);
        Button wifiBtn = button("КАНАЛ: WIFI", 0xFF2A8C66);
        wifiBtn.setOnClickListener(v -> {
            useBle = false;
            wsFailTicks = bleFailTicks = 0;
            wifiBtn.setBackgroundColor(0xFF2A8C66);
            bleBtn.setBackgroundColor(0xFF4A5560);
            bleBtn.setText("КАНАЛ: BLE");
            connectBoard();
        });
        bleBtn = button("КАНАЛ: BLE", 0xFF4A5560);
        bleBtn.setOnClickListener(v -> {
            useBle = true;
            wsFailTicks = bleFailTicks = 0;
            bleBtn.setBackgroundColor(0xFF6A5A8E);
            wifiBtn.setBackgroundColor(0xFF4A5560);
            wifiBtn.setText("КАНАЛ: WIFI");
            startBle();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        cp.setMargins(0, 0, dp(4), 0);
        chRow.addView(wifiBtn, cp);
        LinearLayout.LayoutParams cp2 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        chRow.addView(bleBtn, cp2);
        connCard.addView(chRow, LP(-1, -2, 6));
        root.addView(connCard, LP(-1, -2, 10));

        // ---- трекпад ----
        LinearLayout padCard = card(tr("ТРЕКПАД","TRACKPAD"));
        padCard.addView(tv("тап=ЛКМ • 2 пальца=ПКМ/скролл • 3=СКМ • 3 пальца свайп: ←ALT+TAB →WIN+D ↑WIN+L ↓ДиспТаск", textSub, 11), LP(-1, -2, 0));

        sensLabel = tv("Чувствительность: 1.0x", textSub, 12);
        padCard.addView(sensLabel, LP(-1, -2, 2));
        sensBar = new SeekBar(this);
        sensBar.setMax(25);
        sensBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                sensitivity = Math.max(0.5f, p / 10f);
                sensLabel.setText("Чувствительность: " + String.format("%.1f", sensitivity) + "x");
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        padCard.addView(sensBar, LP(-1, -2, 0));

        pad = new PadView(this, new PadView.Listener() {
            @Override public void onMove(int dx, int dy) {
                padDx += Math.round(dx * sensitivity);
                padDy += Math.round(dy * sensitivity);
                scheduleFlush();
            }
            @Override public void onAbsMove(float nx, float ny) {
                float tx = nx * PAD_VW, ty = ny * PAD_VH;
                int dx = Math.round(tx - curPX), dy = Math.round(ty - curPY);
                curPX = tx; curPY = ty;
                if (dx != 0 || dy != 0) { padDx += dx; padDy += dy; scheduleFlush(); }
            }
            @Override public void onClick() { sendRaw("click"); }
            @Override public void onDoubleClick() { sendRaw("dclick"); }
            @Override public void onRightClick() { sendCmd("click", "r"); }
            @Override public void onMiddleClick() { sendCmd("click", "m"); }
            @Override public void onScroll(float dy) { sendCmd("scroll", String.valueOf(dy > 0 ? -4 : 4)); }
            @Override public void onGesture(int dir) {
                switch (dir) {
                    case 0: sendCmd("press", "ALT+TAB"); break;        // ←
                    case 1: sendCmd("press", "WIN+D"); break;          // →
                    case 2: sendCmd("press", "WIN+L"); break;          // ↑
                    case 3: sendCmd("press", "CTRL+SHIFT+ESC"); break; // ↓
                }
            }
        });
        int padH = Math.min(dp(400), getResources().getDisplayMetrics().heightPixels / 2);
        pad.setAccent(accent());
        padCard.addView(pad, new LinearLayout.LayoutParams(-1, padH, 0f) {{ topMargin = 8; }});

        LinearLayout row1 = btnRow(
                new String[]{"ЛКМ", "ПКМ", "СКМ", "S↑", "S↓"},
                new String[]{"click l", "click r", "click m", "scroll 4", "scroll -4"});
        padCard.addView(row1, LP(-1, -2, 6));

        LinearLayout row2 = btnRow(
                new String[]{"АБС:ВКЛ", "DRAG:ВЫКЛ", "PANIC"},
                null);
        Button bAbs = (Button) row2.getChildAt(0);
        Button bDrag = (Button) row2.getChildAt(1);
        Button bPanic = (Button) row2.getChildAt(2);
        bAbs.setOnClickListener(v -> {
            absMode = !absMode;
            pad.setAbs(absMode);
            bAbs.setText("АБС:" + (absMode ? "ВКЛ" : "ВЫКЛ"));
            bAbs.setBackgroundColor(absMode ? 0xFF2E6E5A : 0xFF4A5560);
        });
        bAbs.setBackgroundColor(0xFF2E6E5A);
        bDrag.setOnClickListener(v -> {
            dragOn = !dragOn;
            sendRaw(dragOn ? "down l" : "up l");
            bDrag.setText("DRAG:" + (dragOn ? "ВКЛ" : "ВЫКЛ"));
            bDrag.setBackgroundColor(dragOn ? 0xFFAA7744 : 0xFF4A5560);
        });
        bPanic.setOnClickListener(v -> { sendRaw("panic"); buzzPanic(); });
        padCard.addView(row2, LP(-1, -2, 4));
        root.addView(padCard, LP(-1, -2, 10));

        // ---- клавиатура ----
        LinearLayout keyCard = card(tr("КЛАВИАТУРА","KEYBOARD"));
        keyField = input("", "текст для ПК...");
        keyCard.addView(keyField, LP(-1, -2, 0));
        LinearLayout krow = btnRow(new String[]{"ПЕЧАТЬ", "ПЛАВНО", "CTRL+C", "CTRL+V", "ENTER"},
                null);
        ((Button) krow.getChildAt(0)).setOnClickListener(v -> printText(false));
        ((Button) krow.getChildAt(1)).setOnClickListener(v -> printText(true));
        ((Button) krow.getChildAt(2)).setOnClickListener(v -> sendCmd("press", "CTRL+C"));
        ((Button) krow.getChildAt(3)).setOnClickListener(v -> sendCmd("press", "CTRL+V"));
        ((Button) krow.getChildAt(4)).setOnClickListener(v -> sendCmd("press", "ENTER"));
        keyCard.addView(krow, LP(-1, -2, 4));
        root.addView(keyCard, LP(-1, -2, 10));

        // ---- команды ----
        LinearLayout cmdCard = card(tr("КОМАНДЫ ПК","PC COMMANDS"));
        String[][] groups = {
            {"WIN+L Блок", "WIN+D Рабстол", "ALT+TAB", "CTRL+SHIFT+ESC ДиспТаск", "PRTSC"},
            {"VOL+", "VOL-", "MUTE", "LOCK", "DESKTOP"},
            {"Блокнот", "Калькулятор", "Проводник", "CMD", "Chrome"},
            {"F1", "F2", "F5", "F11", "ESC"},
            {"CTRL+Z", "CTRL+Y", "CTRL+A", "CTRL+S", "ALT+F4"},
            {"UP", "DOWN", "LEFT", "RIGHT", "SPACE"},
            {"PLAY/PAUSE", "NEXT", "PREV", "STOP", "BRIGHT+"},
        };
        String[][] cmds = {
            {"press WIN+L", "press WIN+D", "press ALT+TAB", "press CTRL+SHIFT+ESC", "press PRTSC"},
            {"volup", "voldown", "mute", "lock", "desktop"},
            {"open notepad.exe", "open calc.exe", "open explorer.exe", "open cmd.exe", "open chrome.exe"},
            {"press F1", "press F2", "press F5", "press F11", "press ESC"},
            {"press CTRL+Z", "press CTRL+Y", "press CTRL+A", "press CTRL+S", "press ALT+F4"},
            {"press UP", "press DOWN", "press LEFT", "press RIGHT", "press SPACE"},
            {"playpause", "next", "prev", "stopmedia", "brightness_up"},
        };
        for (int g = 0; g < groups.length; g++) {
            cmdCard.addView(btnRow(groups[g], cmds[g]), LP(-1, -2, 4));
        }
        root.addView(cmdCard, LP(-1, -2, 10));

        // ---- голос (встроенный синтезатор ОС) ----
        LinearLayout voiceCard = card(tr("ГОЛОС — говорит сам ПК, ничего ставить не надо","VOICE — PC speaks, nothing to install"));
        voiceCard.addView(tv("текст берётся из поля ввода выше; пусто — проверочная фраза", textSub, 11), LP(-1, -2, 0));
        voiceCard.addView(btnRow(new String[]{"WIN RU", "WIN EN", "MAC RU"}, null), LP(-1, -2, 4));
        LinearLayout vrow = (LinearLayout) voiceCard.getChildAt(voiceCard.getChildCount() - 1);
        ((Button) vrow.getChildAt(0)).setOnClickListener(v -> speakWin(true));
        ((Button) vrow.getChildAt(1)).setOnClickListener(v -> speakWin(false));
        ((Button) vrow.getChildAt(2)).setOnClickListener(v -> speakMac(true));
        voiceCard.addView(btnRow(new String[]{"MAC EN", "LIN RU", "LIN EN"}, null), LP(-1, -2, 4));
        LinearLayout vrow2 = (LinearLayout) voiceCard.getChildAt(voiceCard.getChildCount() - 1);
        ((Button) vrow2.getChildAt(0)).setOnClickListener(v -> speakMac(false));
        ((Button) vrow2.getChildAt(1)).setOnClickListener(v -> speakLin(true));
        ((Button) vrow2.getChildAt(2)).setOnClickListener(v -> speakLin(false));
        // фразы озвучки
        tsnipBox = new LinearLayout(this);
        tsnipBox.setOrientation(LinearLayout.VERTICAL);
        voiceCard.addView(tsnipBox, LP(-1, -2, 6));
        rebuildTsnipButtons();
        root.addView(voiceCard, LP(-1, -2, 10));

        // ---- шаблоны команд ----
        LinearLayout tplCard = card(tr("ШАБЛОНЫ — частые команды ПК","TEMPLATES — common PC commands"));
        String[][] tLabels = {
            {"IPCONFIG", "WHOAMI", "TASKLIST", "SYSTEMINFO"},
            {"ВЫКЛ 60с", "ОТМЕНА ВЫКЛ", "DIR C:\\", "TASKMGR"},
        };
        String[][] tCmds = {
            {"open cmd /c ipconfig", "open cmd /c whoami", "open cmd /c tasklist", "open cmd /c systeminfo"},
            {"open shutdown /s /t 60", "open shutdown /a", "open cmd /c dir C:\\", "press CTRL+SHIFT+ESC"},
        };
        for (int g = 0; g < tLabels.length; g++) {
            tplCard.addView(btnRow(tLabels[g], tCmds[g]), LP(-1, -2, 4));
        }
        root.addView(tplCard, LP(-1, -2, 10));

        // ---- макросы ----
        LinearLayout macCard = card(tr("МАКРОСЫ — запиши последовательность","MACROS — record a sequence"));
        LinearLayout macRow = new LinearLayout(this);
        macRow.setOrientation(LinearLayout.HORIZONTAL);
        Button recBtn = button("● ЗАПИСЬ", 0xFF8A4A3A);
        recBtn.setOnClickListener(v -> toggleRecord());
        macRow.addView(recBtn, new LinearLayout.LayoutParams(0, dp(40), 1f));
        macCard.addView(macRow, LP(-1, -2, 0));
        macroBox = new LinearLayout(this);
        macroBox.setOrientation(LinearLayout.VERTICAL);
        macCard.addView(macroBox, LP(-1, -2, 4));
        rebuildMacroButtons();
        root.addView(macCard, LP(-1, -2, 10));

        // ---- фразы (сниппеты) ----
        LinearLayout snipCard = card(tr("ФРАЗЫ — тап вставляет в поле ввода","PHRASES — tap fills input"));
        snipBox = new LinearLayout(this);
        snipBox.setOrientation(LinearLayout.VERTICAL);
        snipCard.addView(snipBox, LP(-1, -2, 0));
        rebuildSnipButtons();
        root.addView(snipCard, LP(-1, -2, 10));

        // ---- профили IP ----
        LinearLayout profCard = card(tr("ПРОФИЛИ — сохранённые адреса плат","PROFILES — saved boards"));
        profBox = new LinearLayout(this);
        profBox.setOrientation(LinearLayout.VERTICAL);
        profCard.addView(profBox, LP(-1, -2, 0));
        LinearLayout profRow = new LinearLayout(this);
        profRow.setOrientation(LinearLayout.HORIZONTAL);
        Button saveProf = button("＋ СОХРАНИТЬ ТЕКУЩИЙ IP", 0xFF3A4650);
        saveProf.setTextColor(textMain);
        saveProf.setOnClickListener(v -> saveProfile());
        profRow.addView(saveProf, new LinearLayout.LayoutParams(-1, dp(40)));
        profCard.addView(profRow, LP(-1, -2, 4));
        rebuildProfButtons();
        // экспорт/импорт
        LinearLayout ioRow = new LinearLayout(this);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        Button exBtn = button("ЭКСПОРТ", 0xFF3A4650);
        exBtn.setTextColor(textMain);
        exBtn.setOnClickListener(v -> exportSettings());
        Button imBtn = button("ИМПОРТ", 0xFF3A4650);
        imBtn.setTextColor(textMain);
        imBtn.setOnClickListener(v -> importSettings());
        ioRow.addView(exBtn, new LinearLayout.LayoutParams(0, dp(38), 1f));
        LinearLayout.LayoutParams imlp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        imlp.setMargins(dp(4), 0, 0, 0);
        ioRow.addView(imBtn, imlp);
        profCard.addView(ioRow, LP(-1, -2, 4));
        Button apkBtn = button("ПОДЕЛИТЬСЯ APK", 0xFF3A4650);
        apkBtn.setTextColor(textMain);
        apkBtn.setTextSize(11);
        apkBtn.setOnClickListener(v -> shareApk());
        profCard.addView(apkBtn, LP(-1, -2, 4));
        root.addView(profCard, LP(-1, -2, 10));

        // ---- дашборд ----
        LinearLayout dashCard = card(tr("ДАШБОРД ПЛАТЫ","BOARD DASHBOARD"));
        dashView = tv("нет данных — жми ОБНОВИТЬ", textSub, 12);
        dashCard.addView(dashView, LP(-1, -2, 0));
        Button dashBtn = button("ОБНОВИТЬ", 0xFF3A4650);
        dashBtn.setTextColor(textMain);
        dashBtn.setOnClickListener(v -> { if (isConnected()) dispatch("stats"); });
        dashCard.addView(dashBtn, LP(-1, -2, 6));
        // акцент темы
        dashCard.addView(tv("АКЦЕНТ", textSub, 11), LP(-1, -2, 8));
        LinearLayout accRow = new LinearLayout(this);
        accRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < ACCENTS.length; i++) {
            final int idx = i;
            Button ab = new Button(this);
            ab.setText("");
            ab.setBackgroundColor(ACCENTS[i]);
            if (i == accentIdx) ab.setText("●");
            ab.setTextColor(0xFF0C1014);
            ab.setOnClickListener(v -> {
                accentIdx = idx;
                getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("accent", idx).apply();
                recreate();
            });
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, dp(36), 1f);
            ap.setMargins(dp(2), 0, dp(2), 0);
            accRow.addView(ab, ap);
        }
        dashCard.addView(accRow, LP(-1, -2, 4));
        // язык
        Button langBtn = button(langEn ? "LANG: EN" : "ЯЗЫК: RU", 0xFF3A4650);
        langBtn.setTextColor(textMain);
        langBtn.setTextSize(11);
        langBtn.setOnClickListener(v -> {
            langEn = !langEn;
            getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("lang", langEn ? 1 : 0).apply();
            recreate();
        });
        dashCard.addView(langBtn, LP(-1, -2, 6));
        // тема
        Button thBtn = button(tr("ТЕМА: ТЁМНАЯ", "THEME: DARK"), 0xFF3A4650);
        thBtn.setTextColor(textMain);
        thBtn.setTextSize(11);
        thBtn.setOnClickListener(v -> {
            themeLight = !themeLight;
            getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("theme", themeLight ? 1 : 0).apply();
            recreate();
        });
        if (themeLight) thBtn.setText(tr("ТЕМА: СВЕТЛАЯ", "THEME: LIGHT"));
        dashCard.addView(thBtn, LP(-1, -2, 4));
        root.addView(dashCard, LP(-1, -2, 10));

        // ---- лог ----
        LinearLayout logCard = card(tr("ЛОГ","LOG"));
        Button histBtn = button("🕘 ИСТОРИЯ КОМАНД", 0xFF3A4650);
        histBtn.setTextColor(textMain);
        histBtn.setTextSize(12);
        histBtn.setOnClickListener(v -> showHistory());
        logCard.addView(histBtn, LP(-1, -2, 0));
        logView = tv("", textSub, 11);
        logView.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        logCard.addView(logView, new LinearLayout.LayoutParams(-1, dp(140)));
        root.addView(logCard, LP(-1, -2, 10));

        requestLocationAndConnect();
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        handleCmdIntent(intent);
    }

    private void handleCmdIntent(android.content.Intent it) {
        if (it == null) return;
        String c = it.getStringExtra("cmd");
        if (c != null && !c.isEmpty()) {
            pendingCmd = c;
            line("виджет: " + c);
        }
    }

    // ---- макросы ----
    private LinearLayout macroBox, snipBox, profBox, tsnipBox;
    private boolean recording;
    private final StringBuilder macroBuf = new StringBuilder();
    private long lastRecTime;

    private void toggleRecord() {
        if (recording) {
            recording = false;
            String data = macroBuf.toString().trim();
            macroBuf.setLength(0);
            if (data.isEmpty()) { line("! макрос пустой"); return; }
            // ищем свободный слот macro0..macro7
            android.content.SharedPreferences p = getSharedPreferences("macros", MODE_PRIVATE);
            int slot = -1;
            for (int i = 0; i < 8; i++) if (!p.contains("m" + i)) { slot = i; break; }
            if (slot < 0) slot = 0;
            p.edit().putString("m" + slot, data).apply();
            line("макрос сохранён (слот " + slot + ")");
            rebuildMacroButtons();
        } else {
            recording = true;
            macroBuf.setLength(0);
            lastRecTime = 0;
            line("● запись макроса — жми кнопки, потом ЗАПИСЬ ещё раз");
        }
    }

    private void recordCmd(String cmd, String[] args) {
        if (!"move".equals(cmd)) pushHistory(cmd, args);
        if (!recording || "move".equals(cmd)) return;
        long now = System.currentTimeMillis();
        long delay = lastRecTime == 0 ? 0 : Math.min(now - lastRecTime, 2000);
        lastRecTime = now;
        macroBuf.append(delay).append('|').append(cmd);
        for (String a : args) macroBuf.append('|').append(a);
        macroBuf.append('\n');
    }

    private void rebuildMacroButtons() {
        if (macroBox == null) return;
        macroBox.removeAllViews();
        android.content.SharedPreferences p = getSharedPreferences("macros", MODE_PRIVATE);
        int count = 0;
        for (int i = 0; i < 8; i++) {
            final String data = p.getString("m" + i, null);
            if (data == null || data.isEmpty()) continue;
            String nm = p.getString("n" + i, "");
            final String name = nm;
            final int slot = i;
            Button b = button((name.isEmpty() ? "МАКРОС " : name + "  ") + "▶", 0xFF6A5A8E);
            b.setOnClickListener(v -> playMacro(data));
            b.setOnLongClickListener(v -> { editMacro(slot, name); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            macroBox.addView(b, lp);
            count++;
        }
        if (count == 0) macroBox.addView(tv("пусто — запиши первый", textHint, 11));
    }

    /** Долгий тап по макросу: переименовать или удалить. */
    private void editMacro(int slot, String curName) {
        final EditText e = new EditText(this);
        e.setText(curName);
        e.setHint("имя макроса");
        new AlertDialog.Builder(this)
                .setTitle("Макрос " + (slot + 1))
                .setView(e)
                .setPositiveButton("Сохранить имя", (d, w) -> {
                    String n = e.getText().toString().trim();
                    getSharedPreferences("macros", MODE_PRIVATE).edit()
                            .putString("n" + slot, n).apply();
                    rebuildMacroButtons();
                })
                .setNeutralButton("Удалить", (d, w) -> {
                    getSharedPreferences("macros", MODE_PRIVATE).edit()
                            .remove("m" + slot).remove("n" + slot).apply();
                    rebuildMacroButtons();
                    line("макрос удалён");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void playMacro(String data) {
        if (!isConnected()) { line("! нет соединения"); return; }
        String[] lines = data.split("\n");
        long[] at = {0};
        for (String ln : lines) {
            String[] parts = ln.split("\\|");
            if (parts.length < 2) continue;
            try { at[0] += Long.parseLong(parts[0]); } catch (Exception ignored) { }
            final String cmd = parts[1];
            final String[] args = java.util.Arrays.copyOfRange(parts, 2, parts.length);
            ui.postDelayed(() -> {
                if (isConnected()) dispatch(cmd, args);
            }, at[0]);
        }
        line("▶ макрос: " + lines.length + " команд");
    }

    // ---- история команд ----
    private void pushHistory(String cmd, String[] args) {
        try {
            StringBuilder b = new StringBuilder(cmd);
            for (String a : args) b.append(' ').append(a);
            String line = b.toString();
            android.content.SharedPreferences p = getSharedPreferences("ui", MODE_PRIVATE);
            String h = line + "\n" + p.getString("history", "");
            // оставляем не больше ~40 строк
            int nl = 0, end = h.length();
            for (int i = 0; i < h.length(); i++) {
                if (h.charAt(i) == '\n' && ++nl >= 40) { end = i; break; }
            }
            if (end < h.length()) h = h.substring(0, end);
            p.edit().putString("history", h).apply();
        } catch (Throwable ignored) { }
    }

    private void showHistory() {
        String h = getSharedPreferences("ui", MODE_PRIVATE).getString("history", "");
        if (h.trim().isEmpty()) { line("история пуста"); return; }
        String[] items = h.split("\n");
        new AlertDialog.Builder(this)
                .setTitle("История команд (тап — повторить)")
                .setItems(items, (d, w) -> sendRaw(items[w]))
                .setNegativeButton("Очистить", (d, w) -> {
                    getSharedPreferences("ui", MODE_PRIVATE).edit().remove("history").apply();
                })
                .show();
    }

    // ---- фразы-сниппеты ----
    private void rebuildSnipButtons() {
        if (snipBox == null) return;
        snipBox.removeAllViews();
        android.content.SharedPreferences p = getSharedPreferences("snips", MODE_PRIVATE);
        int n = 0;
        for (int i = 0; i < 12; i++) {
            final String s = p.getString("s" + i, null);
            if (s == null || s.isEmpty()) continue;
            final String phrase = s;
            final int snipIdx = i;
            Button b = button(phrase, 0xFF2F3E46);
            b.setTextColor(0xFFE8D9A0);
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                keyField.setText(phrase);
                keyField.setSelection(phrase.length());
                buzz();
            });
            b.setOnLongClickListener(v -> {
                p.edit().remove("s" + snipIdx).apply();
                rebuildSnipButtons();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(38));
            lp.setMargins(0, dp(2), 0, dp(2));
            snipBox.addView(b, lp);
            n++;
        }
        Button add = button("＋ ДОБАВИТЬ ФРАЗУ ИЗ ПОЛЯ ВВОДА", 0xFF3A4650);
        add.setTextColor(textMain);
        add.setTextSize(11);
        add.setOnClickListener(v -> {
            String s = keyField.getText().toString().trim();
            if (s.isEmpty()) { line("поле ввода пустое"); return; }
            android.content.SharedPreferences pp = getSharedPreferences("snips", MODE_PRIVATE);
            for (int i = 0; i < 12; i++) {
                if (pp.getString("s" + i, null) == null) {
                    pp.edit().putString("s" + i, s).apply();
                    break;
                }
            }
            rebuildSnipButtons();
            line("фраза сохранена");
        });
        snipBox.addView(add, new LinearLayout.LayoutParams(-1, dp(40)));
        if (n == 0) snipBox.addView(tv("длинный тап по фразе — удалить", textHint, 11), LP(-1, -2, 4));
    }

    // ---- профили IP ----
    private void rebuildProfButtons() {
        if (profBox == null) return;
        profBox.removeAllViews();
        android.content.SharedPreferences p = getSharedPreferences("profiles", MODE_PRIVATE);
        int n = 0;
        for (int i = 0; i < 8; i++) {
            final String s = p.getString("p" + i, null);
            if (s == null || s.isEmpty()) continue;
            String[] kv = s.split("=", 2);
            final String pname = kv.length == 2 ? kv[0] : "плата";
            final String pip = kv.length == 2 ? kv[1] : kv[0];
            final int profIdx = i;
            Button b = button(pname + "  " + pip, 0xFF3A4650);
            b.setTextColor(0xFF9FD0FF);
            b.setOnClickListener(v -> {
                hostView.setText(pip);
                autoIp = pip;
                line("профиль: " + pname + " " + pip);
                if (useBle) startBle(); else startWs(pip, PORT);
            });
            b.setOnLongClickListener(v -> {
                p.edit().remove("p" + profIdx).apply();
                rebuildProfButtons();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            profBox.addView(b, lp);
            n++;
        }
        if (n == 0) profBox.addView(tv("нет сохранённых — жми СОХРАНИТЬ когда подключён", textHint, 11), LP(-1, -2, 4));
    }

    private void saveProfile() {
        String ip = autoIp != null ? autoIp : hostView.getText().toString().trim();
        if (ip.isEmpty()) { line("нет IP"); return; }
        android.content.SharedPreferences p = getSharedPreferences("profiles", MODE_PRIVATE);
        final EditText e = new EditText(this);
        e.setHint("имя профиля");
        new AlertDialog.Builder(this)
                .setTitle("Сохранить профиль " + ip)
                .setView(e)
                .setPositiveButton("OK", (d, w) -> {
                    String nm = e.getText().toString().trim();
                    if (nm.isEmpty()) nm = "плата";
                    for (int i = 0; i < 8; i++) {
                        if (p.getString("p" + i, null) == null) {
                            p.edit().putString("p" + i, nm + "=" + ip).apply();
                            break;
                        }
                    }
                    rebuildProfButtons();
                    line("профиль сохранён: " + nm);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---- голос (встроенный синтезатор целевой ОС) ----

    private String speakOverride = null;

    private String speakSource(boolean ru) {
        if (speakOverride != null) { String t = speakOverride; speakOverride = null; return t; }
        String t = keyField.getText().toString().trim();
        if (!t.isEmpty()) return t;
        return ru ? "Голосовой синтезатор работает" : "Speech synthesis is working";
    }

    // ---- фразы озвучки ----
    private void rebuildTsnipButtons() {
        if (tsnipBox == null) return;
        tsnipBox.removeAllViews();
        android.content.SharedPreferences p = getSharedPreferences("tsnips", MODE_PRIVATE);
        int n = 0;
        for (int i = 0; i < 8; i++) {
            final String s = p.getString("t" + i, null);
            if (s == null || s.isEmpty()) continue;
            final int ti = i;
            Button b = button("🔊 " + s, 0xFF2F3E46);
            b.setTextColor(0xFFFFD9A0);
            b.setTextSize(12);
            b.setOnClickListener(v -> { speakOverride = s; speakWin(true); });
            b.setOnLongClickListener(v -> {
                p.edit().remove("t" + ti).apply();
                rebuildTsnipButtons();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(38));
            lp.setMargins(0, dp(2), 0, dp(2));
            tsnipBox.addView(b, lp);
            n++;
        }
        Button add = button("＋ СОХРАНИТЬ ФРАЗУ ИЗ ПОЛЯ ВВОДА", 0xFF3A4650);
        add.setTextColor(textMain);
        add.setTextSize(11);
        add.setOnClickListener(v -> {
            String s = keyField.getText().toString().trim();
            if (s.isEmpty()) { line("поле ввода пустое"); return; }
            android.content.SharedPreferences pp = getSharedPreferences("tsnips", MODE_PRIVATE);
            for (int i = 0; i < 8; i++) {
                if (pp.getString("t" + i, null) == null) {
                    pp.edit().putString("t" + i, s).apply();
                    break;
                }
            }
            rebuildTsnipButtons();
            line("фраза озвучки сохранена");
        });
        tsnipBox.addView(add, new LinearLayout.LayoutParams(-1, dp(36)));
        if (n == 0) tsnipBox.addView(tv("тап = WIN озвучит, долгий тап = удалить", textHint, 10), LP(-1, -2, 2));
    }

    private static String b64(byte[] b) {
        return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
    }

    /** Windows: SAPI через PowerShell -EncodedCommand (UTF-16LE base64). */
    private void speakWin(boolean ru) {
        String text = speakSource(ru);
        String voices = ru ? "'Microsoft Irina','Microsoft Pavel','Microsoft Ekaterina'"
                           : "'Microsoft David','Microsoft Zira','Microsoft Mark'";
        StringBuilder tries = new StringBuilder();
        for (String v : voices.split(",")) {
            tries.append("try{$s.SelectVoice(").append(v).append(")}catch{}");
        }
        String script = "Add-Type -AssemblyName System.Speech;"
                + "$s=New-Object System.Speech.Synthesis.SpeechSynthesizer;"
                + tries
                + "$s.Speak('" + text.replace("'", "''") + "')";
        String enc = b64(script.getBytes(java.nio.charset.Charset.forName("UTF-16LE")));
        if (enc.length() > 1800) { line("! текст слишком длинный для Win+R"); return; }
        sendRaw("open powershell -NoProfile -WindowStyle Hidden -enc " + enc);
        line("говорит WIN " + (ru ? "RU" : "EN"));
    }

    /** macOS: Spotlight → Terminal → say -v Voice. Текст через base64. */
    private void speakMac(boolean ru) {
        String text = speakSource(ru);
        String voice = ru ? "Milena" : "Samantha";
        String enc = b64(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String cmd = "say -v " + voice + " \"$(echo " + enc + " | base64 -d)\"";
        sendCmd("press", "GUI+SPACE");
        ui.postDelayed(() -> sendCmd("type", "Terminal"), 900);
        ui.postDelayed(() -> sendCmd("press", "ENTER"), 1700);
        ui.postDelayed(() -> sendCmd("type", cmd), 3200);
        ui.postDelayed(() -> sendCmd("press", "ENTER"), 4000);
        line("говорит MAC " + (ru ? "RU" : "EN"));
    }

    /** Linux: Ctrl+Alt+T → spd-say, fallback espeak. Текст через base64. */
    private void speakLin(boolean ru) {
        String text = speakSource(ru);
        String lang = ru ? "ru" : "en";
        String enc = b64(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String sub = "$(echo " + enc + " | base64 -d)";
        String cmd = "spd-say -l " + lang + " \"" + sub + "\" 2>/dev/null || espeak -v " + lang + " \"" + sub + "\"";
        sendCmd("press", "CTRL+ALT+T");
        ui.postDelayed(() -> sendCmd("type", cmd), 1200);
        ui.postDelayed(() -> sendCmd("press", "ENTER"), 2000);
        line("говорит LIN " + (ru ? "RU" : "EN"));
    }

    // ---- экспорт/импорт настроек ----
    private void exportSettings() {
        try {
            StringBuilder sb = new StringBuilder("PULT-ESP-BACKUP v1\n");
            dumpPrefs(sb, "macros");
            dumpPrefs(sb, "snips");
            dumpPrefs(sb, "tsnips");
            dumpPrefs(sb, "profiles");
            dumpPrefs(sb, "ui");
            byte[] data = sb.toString().getBytes("UTF-8");
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "pult-backup.txt");
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                android.net.Uri uri = getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) { line("! нет доступа к Downloads"); return; }
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(data); os.close();
                line("бэкап: Downloads/pult-backup.txt (" + data.length + " б)");
            } else {
                java.io.File dir = android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS);
                java.io.File f = new java.io.File(dir, "pult-backup.txt");
                java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
                fos.write(data); fos.close();
                line("бэкап: " + f.getAbsolutePath());
            }
        } catch (Throwable t) { line("! экспорт: " + t.getMessage()); }
    }

    private void dumpPrefs(StringBuilder sb, String scope) {
        android.content.SharedPreferences p = getSharedPreferences(scope, MODE_PRIVATE);
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            sb.append(scope).append('|').append(e.getKey()).append('|').append(e.getValue()).append('\n');
        }
    }

    private void importSettings() {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("text/*");
            startActivityForResult(it, 42);
        } catch (Throwable t) { line("! импорт: " + t.getMessage()); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 42 || res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            java.io.InputStream is = getContentResolver().openInputStream(data.getData());
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int r;
            while ((r = is.read(buf)) > 0) bos.write(buf, 0, r);
            is.close();
            String txt = bos.toString("UTF-8");
            int n = 0;
            for (String line0 : txt.split("\n")) {
                int p1 = line0.indexOf('|'), p2 = line0.indexOf('|', p1 + 1);
                if (p1 < 0 || p2 < 0) continue;
                String scope = line0.substring(0, p1);
                String key = line0.substring(p1 + 1, p2);
                String val = line0.substring(p2 + 1);
                if (scope.equals("macros") || scope.equals("snips") || scope.equals("tsnips")
                        || scope.equals("profiles") || scope.equals("ui")) {
                    if (scope.equals("ui") && (key.equals("accent") || key.equals("lang"))) {
                        try {
                            getSharedPreferences(scope, MODE_PRIVATE).edit()
                                    .putInt(key, Integer.parseInt(val)).apply();
                        } catch (Throwable ignored) { }
                    } else {
                        getSharedPreferences(scope, MODE_PRIVATE).edit().putString(key, val).apply();
                    }
                    n++;
                }
            }
            line("импорт: " + n + " записей — перезапусти приложение");
        } catch (Throwable t) { line("! импорт: " + t.getMessage()); }
    }

    // ---------------------------------------------------------------- команды

    // вибрация: тик — команда, двойной — ошибка, длинный — PANIC
    private void buzz() { vibrate(new long[]{0, 20}); }
    private void buzzError() { vibrate(new long[]{0, 40, 60, 40}); }
    private void buzzPanic() { vibrate(new long[]{0, 180}); }
    private void vibrate(long[] pattern) {
        try {
            if (vibrator == null) vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vibrator != null && Build.VERSION.SDK_INT >= 26)
                vibrator.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1));
        } catch (Throwable ignored) { }
    }

    private boolean isConnected() {
        return useBle ? (ble != null && ble.isConnected())
                      : (client != null && client.isConnected());
    }

    /** Единая отправка: BLE (текст) или Wi-Fi WS (JSON). */
    private void dispatch(String cmd, String... args) {
        if (useBle) {
            if (ble == null || !ble.isConnected()) { line("! нет BLE-соединения"); return; }
            StringBuilder b = new StringBuilder(cmd);
            for (String a : args) b.append(' ').append(a);
            if (!ble.send(b.toString())) line("! BLE send failed");
            return;
        }
        if (client == null || !client.isConnected()) { line("! нет соединения"); return; }
        client.sendCmd(cmd, args);
    }

    private void sendCmd(String cmd, String... args) {
        recordCmd(cmd, args);
        dispatch(cmd, args);
        if (!"move".equals(cmd)) buzz();
    }
    private void sendRaw(String line0) {
        String[] parts = line0.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String[] args = java.util.Arrays.copyOfRange(parts, 1, parts.length);
        recordCmd(parts[0], args);
        dispatch(parts[0], args);
        buzz();
    }

    /** Копирует установленный APK в Загрузки — для передачи на другие устройства. */
    private void shareApk() {
        try {
            File in = new File(getApplicationInfo().sourceDir);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, "pult-esp.apk");
                v.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PULT");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                try (InputStream is = new FileInputStream(in);
                     OutputStream os = getContentResolver().openOutputStream(uri)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = is.read(buf)) > 0) os.write(buf, 0, r);
                }
                line("APK сохранён: Загрузки/PULT/pult-esp.apk");
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                File out = new File(dir, "pult-esp.apk");
                try (InputStream is = new FileInputStream(in);
                     OutputStream os = new java.io.FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = is.read(buf)) > 0) os.write(buf, 0, r);
                }
                line("APK: " + out.getAbsolutePath());
            }
        } catch (Exception e) {
            line("! apk: " + e.getMessage());
        }
    }

    private void printText(boolean slow) {
        String text = keyField.getText().toString().trim();
        if (text.isEmpty()) { line("! введите текст"); return; }
        sendCmd(slow ? "typed" : "type", slow ? new String[]{text, "12"} : new String[]{text});
        line((slow ? "плавно: " : "печать: ") + text);
        keyField.setText("");
    }

    private void scheduleFlush() {
        if (!padFlushScheduled) {
            padFlushScheduled = true;
            ui.postDelayed(padFlush, 16);
        }
    }

    // ---------------------------------------------------------------- сеть

    private void requestLocationAndConnect() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 1);
            return;
        }
        connectBoard();
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        super.onRequestPermissionsResult(rc, p, g);
        if (rc == 2) {
            if (useBle && ble != null &&
                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)
                    == PackageManager.PERMISSION_GRANTED) {
                ble.start();
            }
            return;
        }
        connectBoard();
    }

    private void connectBoard() {
        statusView.setText("○ подключаюсь к Wi-Fi " + SSID + "...");
        line("подключение к " + SSID);

        // уже в сети платы?
        if (isOnBoardWifi()) {
            line("уже в сети платы");
            startWs(HOST, PORT);
            return;
        }

        // фоновый дозор: как только телефон попадёт в сеть платы — коннектимся
        ui.removeCallbacks(wifiWatchdog);
        ui.postDelayed(wifiWatchdog, 2000);

        if (Build.VERSION.SDK_INT >= 29) {
            try { connectModern(); } catch (Throwable t) {
                line("! авто-Wi-Fi ошибка: " + t.getMessage());
            }
        } else {
            try { connectLegacy(); } catch (Throwable t) {
                line("! авто-Wi-Fi ошибка: " + t.getMessage());
            }
        }
    }

    private void setChannelBtn() {
        if (bleBtn == null) return;
        bleBtn.setText(useBle ? "КАНАЛ: BLE" : "КАНАЛ: WIFI");
        bleBtn.setBackgroundColor(useBle ? 0xFF6A5A8E : 0xFF4A5560);
    }

    private void switchToBle() {
        useBle = true;
        setChannelBtn();
        if (client != null) client.stop();
        line("авто: Wi-Fi мёртв — переключаюсь на BLE");
        startBle();
    }

    private void switchToWifi() {
        useBle = false;
        setChannelBtn();
        if (ble != null) ble.stop();
        line("авто: Wi-Fi вернулся — переключаюсь на WIFI");
        startWs(HOST, PORT);
    }

    private final Runnable wifiWatchdog = new Runnable() {
        @Override public void run() {
            if (!useBle) {
                if (isOnBoardWifi()) {
                    wsFailTicks = 0;
                    if (client == null || !client.isConnected()) {
                        line("телефон в сети платы — подключаюсь");
                        startWs(HOST, PORT);
                    }
                } else if (++wsFailTicks >= 8) {
                    // ~24 сек вне сети платы — переходим на BLE (он работает без Wi-Fi)
                    switchToBle();
                }
            } else if (isOnBoardWifi() && (ble == null || !ble.isConnected())) {
                bleFailTicks++;
                if (bleFailTicks >= 15) { bleFailTicks = 0; switchToWifi(); }
            } else {
                bleFailTicks = 0;
            }
            ui.postDelayed(this, 3000);
        }
    };

    private boolean isOnBoardWifi() {
        try {
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return false;
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
            String s = info != null ? info.getSSID() : "";
            return s != null && s.replace("\"", "").equals(SSID);
        } catch (Throwable t) {
            return false;
        }
    }

    private void connectModern() {
        WifiNetworkSpecifier spec;
        try {
            spec = new WifiNetworkSpecifier.Builder()
                    .setSsid(SSID)
                    .setWpa2Passphrase(PASS)
                    .build();
        } catch (Throwable t) {
            line("! спецификатор Wi-Fi не поддерживается: " + t.getMessage());
            return;
        }
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(spec)
                .build();
        try {
            cm.requestNetwork(req, new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                boardNetwork = network;
                cm.bindProcessToNetwork(network);
                ui.post(() -> {
                    statusView.setText("○ Wi-Fi подключён, WS...");
                    line("Wi-Fi " + SSID + " подключён");
                    startWs(HOST, PORT);
                });
            }
            @Override public void onUnavailable() {
                ui.post(() -> {
                    statusView.setText("! не удалось подключиться к " + SSID);
                    statusView.setTextColor(0xFFEE6677);
                    line("! Wi-Fi " + SSID + " недоступна — подключись вручную в настройках");
                });
            }
            @Override public void onLost(Network network) {
                ui.post(() -> line("! сеть платы потеряна"));
            }
            });
        } catch (Throwable t) {
            line("! запрос Wi-Fi отклонён: " + t.getMessage());
            statusView.setText("! подключи телефон к " + SSID + " вручную");
        }
    }

    @SuppressWarnings("deprecation")
    private void connectLegacy() {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm == null) { line("! Wi-Fi недоступен"); return; }
        if (!wm.isWifiEnabled()) { try { wm.setWifiEnabled(true); } catch (Exception ignored) { } }
        android.net.wifi.WifiConfiguration conf = new android.net.wifi.WifiConfiguration();
        conf.SSID = "\"" + SSID + "\"";
        conf.preSharedKey = "\"" + PASS + "\"";
        conf.allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.WPA_PSK);
        int id;
        try { id = wm.addNetwork(conf); } catch (Exception e) { id = -1; }
        if (id == -1) {
            statusView.setText("! подключи телефон к " + SSID + " вручную");
            line("! авто-Wi-Fi недоступен — выбери " + SSID + " в настройках");
            ui.postDelayed(this::connectBoard, 3000);
            return;
        }
        wm.disconnect();
        wm.enableNetwork(id, true);
        wm.reconnect();
        ui.postDelayed(this::connectBoard, 4000);
    }

    private void manualConnect() {
        String h = hostView.getText().toString().trim();
        if (h.isEmpty()) h = HOST;
        startWs(h, PORT);
    }

    private void startBle() {
        if (ble != null) ble.stop();
        ble = new BleClient(this, new BleClient.Listener() {
            @Override public void onState(String state, String detail) {
                ui.post(() -> {
                    if (state.equals("connected")) {
                        statusView.setText("● BLE подключено: " + detail);
                        statusView.setTextColor(accent());
                        ui.postDelayed(statsTick, 3000);
                        if (pendingCmd != null) {
                            String c = pendingCmd; pendingCmd = null;
                            sendRaw(c);
                        }
                    } else {
                        statusView.setText("○ BLE " + state + ": " + detail);
                        statusView.setTextColor(textSub);
                    }
                });
                line("ble " + state + ": " + detail);
            }
            @Override public void onMessage(String text) {
                line("< " + text);
                parseStats(text);
            }
        });
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        android.Manifest.permission.BLUETOOTH_SCAN,
                        android.Manifest.permission.BLUETOOTH_CONNECT}, 2);
                return;
            }
        }
        ble.start();
    }

    private void startWs(String host, int port) {
        if (client != null) client.stop();
        client = new WsClient(host, port, "ap", this);
        client.start();
    }

    // ---------------------------------------------------------------- WsClient.Listener

    @Override public void onState(String state, String detail) {
        ui.post(() -> {
            if (state.equals("connected")) {
                statusView.setText("● подключено: " + detail);
                statusView.setTextColor(accent());
                ui.postDelayed(statsTick, 3000);
                if (pendingCmd != null) {
                    String c = pendingCmd; pendingCmd = null;
                    sendRaw(c);
                }
            } else {
                statusView.setText("○ " + state + ": " + detail);
                statusView.setTextColor(textSub);
            }
        });
        line(state + ": " + detail);
    }

    @Override public void onMessage(String text) {
        line("< " + text);
        parseStats(text);
    }

    @Override public void onLatency(double ms) {
        ui.post(() -> pingView.setText(String.format("ping: %.0f ms", ms)));
    }

    /** Парсит ответ stats (JSON) и обновляет дашборд. */
    private void parseStats(String text) {
        try {
            Map<String, Object> m = Json.parseObject(text);
            String inner = Json.str(m.get("reply"));
            if (inner.isEmpty()) inner = text;
            Map<String, Object> s = Json.parseObject(inner);
            if (!s.containsKey("uptime_ms")) return;
            long upMs = (long) Json.dbl(s.get("uptime_ms"), 0);
            String info = String.format(
                    "uptime: %d мин %02d сек\nheap: %s байт | t°: %s°C\nWi-Fi ch: %s | клиентов: %s | ip: %s",
                    upMs / 60000, (upMs / 1000) % 60,
                    Json.str(s.get("free_heap")), Json.str(s.get("temp_c")),
                    Json.str(s.get("channel")), Json.str(s.get("clients")),
                    Json.str(s.get("ip"))) + "\nrssi: " + Json.str(s.get("rssi"));
            ui.post(() -> dashView.setText(info));
        } catch (Throwable ignored) { }
    }

    private final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (isConnected()) dispatch("stats");
            ui.postDelayed(this, 10000);
        }
    };

    private void line(String s) {
        if (s.startsWith("!")) buzzError();
        ui.post(() -> {
            logView.append(s + "\n");
            android.text.Editable e = logView.getEditableText();
            if (e.length() > 20000) e.delete(0, e.length() / 2);
            // автоскролл вниз
            logView.post(() -> {
                try {
                    int ty = logView.getLayout() != null
                            ? logView.getLayout().getLineTop(logView.getLineCount()) - logView.getHeight()
                            : 0;
                    logView.scrollTo(0, Math.max(0, ty));
                } catch (Throwable ignored) { }
            });
        });
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (client != null) client.stop();
        if (ble != null) ble.stop();
    }

    // ---------------------------------------------------------------- виджеты

    private TextView tv(String text, int color, float size) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(size);
        return t;
    }

    private LinearLayout.LayoutParams LP(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(0, top, 0, 0);
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(cardBg);
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), cardStroke);
        c.setBackground(gd);
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView t = tv(title, accent(), 12);
        t.setTypeface(null, Typeface.BOLD);
        t.setLetterSpacing(0.14f);
        c.addView(t);
        return c;
    }

    private EditText input(String value, String hint) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextColor(textMain);
        e.setHintTextColor(textHint);
        e.setTextSize(14);
        e.setSingleLine(true);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(inputBg);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), cardStroke);
        e.setBackground(gd);
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        return e;
    }

    private Button button(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(textMain);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(10));
        b.setBackground(gd);
        return b;
    }

    private LinearLayout btnRow(String[] labels, String[] cmds) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            Button b = button(labels[i], 0xFF3A4650);
            b.setTextColor(textMain);
            final int idx = i;
            if (cmds != null) {
                b.setOnClickListener(v -> sendRaw(cmds[idx]));
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1f);
            p.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(b, p);
        }
        return row;
    }

    /** Трекпад: чёрный, тап/двойной/ПКМ/СКМ/скролл, ABS-режим. */
    private static final class PadView extends View {
        interface Listener {
            void onMove(int dx, int dy);
            void onClick();
            void onDoubleClick();
            void onRightClick();
            void onMiddleClick();
            void onScroll(float dy);
            void onAbsMove(float nx, float ny);
            void onGesture(int dir); // 0=← 1=→ 2=↑ 3=↓ (3 пальца)
        }
        private final Listener listener;
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float lastX = -100, lastY = -100, curX = -100, curY = -100;
        private float px1 = -100, py1 = -100;
        private float downX, downY, lastMidY;
        private long downTime, lastTap;
        private boolean multi;
        private int maxPointers = 1;
        private boolean abs;
        private float gestSX, gestSY, gestCX, gestCY;
        private boolean gestArmed, gestFired;

        void setAbs(boolean b) { abs = b; }
        void setAccent(int c) { dot.setColor(c); invalidate(); }

        PadView(Context c, Listener l) {
            super(c);
            listener = l;
            grid.setColor(0xFF1A1A1A);
            grid.setStrokeWidth(1);
            dot.setColor(0xFF66EEAA);
            dot.setStyle(Paint.Style.FILL);
            label.setColor(0xFF2A2A2A);
            label.setTextSize(24);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(0xFF000000);
            gd.setCornerRadius(12);
            setBackground(gd);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            for (int x = 0; x < w; x += 32) c.drawLine(x, 0, x, h, grid);
            for (int y = 0; y < h; y += 32) c.drawLine(0, y, w, y, grid);
            c.drawLine(w / 2f, 0, w / 2f, h, grid);
            c.drawLine(0, h / 2f, w, h / 2f, grid);
            if (curX >= 0) {
                dot.setAlpha(60);
                c.drawCircle(curX, curY, 26, dot);
                dot.setAlpha(255);
                c.drawCircle(curX, curY, 12, dot);
            }
            c.drawText("⊙", w / 2f - 14, h / 2f + 9, label);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            float x = e.getX(), y = e.getY();
            long now = System.currentTimeMillis();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = lastX = curX = x;
                    downY = lastY = curY = y;
                    downTime = now;
                    multi = false;
                    maxPointers = 1;
                    if (abs && getWidth() > 0) listener.onAbsMove(x / getWidth(), y / getHeight());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    multi = true;
                    maxPointers = Math.max(maxPointers, e.getPointerCount());
                    if (e.getPointerCount() >= 2) { px1 = e.getX(1); py1 = e.getY(1); }
                    if (e.getPointerCount() >= 3 && !gestArmed) {
                        gestArmed = true;
                        gestFired = false;
                        float sx = 0, sy = 0;
                        for (int i = 0; i < Math.min(3, e.getPointerCount()); i++) {
                            sx += e.getX(i); sy += e.getY(i);
                        }
                        int n = Math.min(3, e.getPointerCount());
                        gestSX = sx / n; gestSY = sy / n;
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (e.getPointerCount() >= 3 && gestArmed) {
                        float cx = 0, cy = 0;
                        for (int i = 0; i < Math.min(3, e.getPointerCount()); i++) {
                            cx += e.getX(i); cy += e.getY(i);
                        }
                        int n = Math.min(3, e.getPointerCount());
                        cx /= n; cy /= n;
                        if (!gestFired) {
                            float dx = cx - gestSX, dy = cy - gestSY;
                            if (Math.abs(dx) > 70 || Math.abs(dy) > 70) {
                                gestFired = true;
                                if (Math.abs(dx) > Math.abs(dy)) listener.onGesture(dx < 0 ? 0 : 1);
                                else listener.onGesture(dy < 0 ? 2 : 3);
                            }
                        }
                    } else if (e.getPointerCount() == 2 && multi) {
                        // два пальца: вертикаль вместе = скролл, иначе = движение курсора
                        float x1 = e.getX(1), y1 = e.getY(1);
                        float dx0 = x - lastX, dy0 = y - lastY;
                        float dx1 = x1 - px1, dy1 = y1 - py1;
                        lastX = x; lastY = y; px1 = x1; py1 = y1;
                        boolean vert = Math.signum(dy0) == Math.signum(dy1)
                                && Math.abs(dy0) + Math.abs(dy1) > Math.abs(dx0) + Math.abs(dx1);
                        if (vert) {
                            if (Math.abs(dy0 + dy1) > 8) listener.onScroll((dy0 + dy1) / 2);
                        } else {
                            boolean p0 = Math.abs(dx0) + Math.abs(dy0) >= Math.abs(dx1) + Math.abs(dy1);
                            float mx = p0 ? dx0 : dx1, my = p0 ? dy0 : dy1;
                            if (mx != 0 || my != 0) listener.onMove((int) mx, (int) my);
                        }
                    } else if (abs && getWidth() > 0) {
                        listener.onAbsMove(x / getWidth(), y / getHeight());
                        curX = x; curY = y;
                        invalidate();
                    } else {
                        int dx = (int) (x - lastX);
                        int dy = (int) (y - lastY);
                        if (dx != 0 || dy != 0) listener.onMove(dx, dy);
                        lastX = x; lastY = y;
                        curX = x; curY = y;
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    float dist = (float) Math.hypot(x - downX, y - downY);
                    if (dist < 14 && now - downTime < 350) {
                        if (maxPointers >= 3) listener.onMiddleClick();
                        else if (maxPointers == 2) listener.onRightClick();
                        else if (now - lastTap < 350) listener.onDoubleClick();
                        else listener.onClick();
                        lastTap = now;
                    }
                    multi = false;
                    gestArmed = false;
                    curX = curY = -100;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    multi = false;
                    gestArmed = false;
                    curX = curY = -100;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    invalidate();
                    return true;
            }
            return super.onTouchEvent(e);
        }

        private static float averageY(MotionEvent e) {
            float sum = 0;
            int n = Math.min(e.getPointerCount(), 2);
            for (int i = 0; i < n; i++) sum += e.getY(i);
            return sum / n;
        }
    }
}
