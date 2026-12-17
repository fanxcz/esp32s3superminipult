package com.esp.pult;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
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
import android.widget.Switch;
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
    private int BG = 0xFF080F1D, PANEL = 0xFF111E32, CONTROL = 0xFF203551;
    private int TEXT = 0xFFE9F2FA, MUTED = 0xFFACBFCE, ACCENT = 0xFF75E6D0;
    private static final int ERROR = 0xFFFFB8AB, OUTLINE = 0xFF2C4260;
    private static final String DEFAULT_HOST = "192.168.4.1";
    private static final int DEFAULT_PORT = 8765;
    private final String[] TABS = {Lang.t("Пульт","Remote"), Lang.t("Ввод","Input"), Lang.t("Макросы","Macros"), Lang.t("Плата","Board"), Lang.t("Режимы","Modes")};
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> journal = new ArrayDeque<>();
    private final Object playback = new Object();
    private SharedPreferences prefs;
    private Link link;
    private int generation;
    private boolean active, ready, connectedBefore, desired = true;
    private String mode, host, channel = "", phase = Lang.t("Подготовка подключения","Connecting…");
    private int port, tab;
    private boolean motionHint;
    private String latestStats = Lang.t("Подключите плату, чтобы увидеть её показатели.","Connect the board");
    private String draft = "";
    private TextView status, statusDetail, feedback, statsView, journalView;
    private Button[] navButtons;
    private Button holdButton;
    private boolean leftHeld;
    private boolean holdPending;
    private LinearLayout body;
    private ScrollView scroll;
    private EditText textField;
    private JSONArray recording;
    private long lastRecorded;

    private final Runnable reconnect = () -> connect(mode.equals("auto") ? channel : mode);
    private final android.content.BroadcastReceiver bluetoothState = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (!active || !desired || (!mode.equals("ble") && !channel.equals("ble"))) return;
            int state = intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1);
            if (state == android.bluetooth.BluetoothAdapter.STATE_OFF) {
                disconnect();
                updateStatus(Lang.t("Bluetooth выключен","Bluetooth is off"), false);
            } else if (state == android.bluetooth.BluetoothAdapter.STATE_ON && !ready) {
                connect("ble");
            }
        }
    };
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
        if(prefs.getBoolean("black",false)){BG=0xff000000;PANEL=0xff101010;CONTROL=0xff222222;}
        int theme=prefs.getInt("tone",0);
        if(theme==1)ACCENT=0xffa4caff;
        if(theme==2)ACCENT=0xffffc08e;
        if(theme==3 && Build.VERSION.SDK_INT>=31)ACCENT=getColor(android.R.color.system_accent1_200);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
        if(state==null && !prefs.getBoolean("intro4",false)){
            prefs.edit().putBoolean("intro4",true).apply();
            guide(0);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        android.content.IntentFilter bluetooth = new android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(bluetoothState, bluetooth, android.content.Context.RECEIVER_EXPORTED);
        else registerReceiver(bluetoothState, bluetooth);
        transfer.removeCallbacks(streamTick);streamTick.run();
        if(busy)return;
        checkUpdate(false);
        if (desired) connect(mode.equals("ble") ? "ble" : "wifi");
        else updateStatus(Lang.t("Отключено","Disconnected"), false);
    }

    @Override protected void onStop() {
        stopModes();
        active = false;
        unregisterReceiver(bluetoothState);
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
        TextView title = label(Lang.t("Пульт 6 · Архив","Pult 6 · Legacy"), 23, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("V6",ACCENT,()->startActivity(new Intent(this,NativeV6Activity.class))),new LinearLayout.LayoutParams(dp(52),dp(48)));
        header.addView(button("?",ACCENT,()->guide(0)),new LinearLayout.LayoutParams(dp(48),dp(48)));
        header.addView(button(Lang.t("Сброс HID","Reset HID"), ERROR, () -> {
            stopModes();
            ui.removeCallbacksAndMessages(playback);
            recording = null;
            if (tab == 2 || tab == 4) render();
            send(new Command("panic"), true);
        }));
        root.addView(header);

        LinearLayout connection = card();
        status = label("", 16, ACCENT);
        status.setTypeface(null, Typeface.BOLD);
        statusDetail = label("", 13, MUTED);
        connection.addView(status);
        statusDetail.setMaxLines(2);
        statusDetail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        connection.addView(statusDetail);
        connection.setOnLongClickListener(v->{new AlertDialog.Builder(this).setMessage(statusDetail.getText()).setPositiveButton(android.R.string.ok,null).show();return true;});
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
        if(screen!=1)cancelText();
        if (screen == tab){if(screen==3){panel=0;render();}return;}
        var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(body.getWindowToken(), 0);
        tab = screen;
        render();
    }

    private void render() {
        if (textField != null) draft = textField.getText().toString();
        textField = null;
        transfer.removeCallbacks(streamTick);streamState=storageState=null;
        monitor.views.clear();info=result=debug=live=logEvents=null;bar=null;
        statsView = null;
        journalView = null;
        holdButton = null;
        stopModes();
        padState=padAck=null;
        body.removeAllViews();
        body.setAlpha(.65f);body.animate().alpha(1f).setDuration(155).start();
        for (int i = 0; i < navButtons.length; i++) {
            style(navButtons[i], i == tab ? ACCENT : CONTROL, i == tab ? BG : TEXT);
            navButtons[i].setSelected(i == tab);
        }
        switch (tab) {
            case 0: remote(); break;
            case 1: typing(); break;
            case 2: macros(); break;
            case 3: device(); break;
            case 4: modes();break;
            default: throw new IllegalStateException();
        }
        scheduleStats();
        body.requestFocus();
        scroll.scrollTo(0, 0);
    }

    private int page,selected=-1,buttons;
    private int[] axes=new int[4];
    private long lastRtt;
    private String pin="";
    private android.hardware.SensorManager sensors;
    private android.hardware.SensorEventListener sensor;
    private final Runnable repeatGame=()->game();
    private TextView padState,padAck;
    private String previousCombo="",castIP="";
    private boolean keyboardPad;
    private int padAccepted;
    private long nextPulse;
    private final Object padTest=new Object();
    private void game(){
        ui.removeCallbacks(repeatGame);
        if(padState!=null)padState.setText("L  "+axes[0]+" / "+axes[1]+"     R  "+axes[2]+" / "+axes[3]+"    ·    "+Integer.bitCount(buttons)+Lang.t(" кноп."," btn"));
        if(!active||!ready){
            if(padAck!=null)padAck.setText(Lang.t("Подключите ESP32 в разделе Плата","Connect ESP32 under Board"));
            return;
        }
        if(keyboardPad && page==0){
            String combo=PadKeys.combo(axes,buttons);
            long now=SystemClock.uptimeMillis();
            if(!combo.isEmpty()){
                if(!combo.equals(previousCombo)||now>=nextPulse){
                    send(new Command("press",combo),false);
                    nextPulse=now+95;
                }
                ui.postDelayed(repeatGame,Math.max(1,nextPulse-now));
            }
            previousCombo=combo;
            return;
        }
        if(!send(new Command("game",""+axes[0],""+axes[1],""+axes[2],""+axes[3],""+buttons),false)&&padAck!=null)
            padAck.setText(Lang.t("Команда не отправлена · проверьте соединение","Send failed · check connection"));
        if((axes[0]|axes[1]|axes[2]|axes[3]|buttons)!=0)ui.postDelayed(repeatGame,200);
    }
    private void testGame(){
        if(!ready){notice(Lang.t("Подключите плату","Connect the board first"),true);return;}
        new AlertDialog.Builder(this).setTitle(Lang.t("Проверить геймпад?","Test gamepad?"))
        .setMessage(Lang.t("Откройте свойства контроллера в joy.cpl на ПК. Тест подвигaет обе оси каждого стика, нажмёт A и B и вернёт управление в центр. Закройте игру перед проверкой.","Close the game. Open controller properties in joy.cpl. The test moves both sticks, presses A and B, then returns to neutral."))
        .setNegativeButton(Lang.t("Отмена","Cancel"),null).setPositiveButton(Lang.t("Начать","Start"),(d,w)->{
            stopModes();padAccepted=0;
            int[][] states={{110,0,0,0,0},{0,-110,0,0,0},{0,0,-110,0,0},{0,0,0,110,0},{0,0,0,0,1},{0,0,0,0,2},{0,0,0,0,0}};
            long t=SystemClock.uptimeMillis();
            for(int[] step:states){
                ui.postAtTime(()->{
                    if(active&&ready&&tab==4&&page==0){
                        System.arraycopy(step,0,axes,0,4);buttons=step[4];game();
                    }
                },padTest,t);
                t+=490;
            }
        }).show();
    }
    private void stopModes(){
        ui.removeCallbacksAndMessages(padTest);previousCombo="";
        if(sensor!=null)sensors.unregisterListener(sensor);
        sensor=null;
        if((axes[0]|axes[1]|axes[2]|axes[3]|buttons)!=0){
            axes=new int[4];buttons=0;game();
        }
        ui.removeCallbacks(repeatGame);
    }
    private void sense(boolean steering,Button view){
        if(sensor!=null){stopModes();view.setText(steering?Lang.t("Включить руль","Start wheel"):Lang.t("Включить аэромышь","Start air mouse"));return;}
        sensors=getSystemService(android.hardware.SensorManager.class);
        android.hardware.Sensor input=sensors.getDefaultSensor(steering?1:4);
        if(input==null){notice(Lang.t("Датчик недоступен","Sensor unavailable"),true);return;}
        sensor=new android.hardware.SensorEventListener(){
            long last;
            float zero,rx,ry;
            public void onAccuracyChanged(android.hardware.Sensor s,int accuracy){}
            public void onSensorChanged(android.hardware.SensorEvent e){
                int rotation=getWindowManager().getDefaultDisplay().getRotation();
                float x=e.values[0],y=e.values[1];
                float side=rotation==1?-y:rotation==2?-x:rotation==3?y:x;
                if(last==0){last=e.timestamp;zero=side;return;}
                float dt=Math.min(.06f,(e.timestamp-last)*1e-9f);last=e.timestamp;
                if(!ready)return;
                if(steering){
                    int value=Math.max(-127,Math.min(127,Math.round((zero-side)*22)));
                    if(Math.abs(value)<6)value=0;
                    if(value!=axes[0]){axes[0]=value;game();}
                }else{
                    float yaw=e.values[2];
                    if(Math.abs(yaw)>.025f)rx-=yaw*dt*860;
                    if(Math.abs(side)>.025f)ry-=side*dt*860;
                    int dx=(int)rx,dy=(int)ry;rx-=dx;ry-=dy;
                    if(dx!=0||dy!=0)send(new Command("move",""+dx,""+dy),false);
                }
            }
        };
        if(!sensors.registerListener(sensor,input,16000)){sensor=null;notice(Lang.t("Нет данных датчика","No sensor data"),true);return;}
        view.setText(Lang.t("Остановить","Stop"));
    }
    private TextView streamState,storageState;
    private final Runnable streamTick=new Runnable(){
        public void run(){
            if(!active||streamState==null)return;
            ScreenServer srv=ScreenService.server;
            String value=ScreenService.status+(srv==null?"":Lang.t(" · зрителей "," · viewers ")+srv.viewers.get()+"\n"+srv.address);
            if(!value.contentEquals(streamState.getText()))streamState.setText(value);
            transfer.postDelayed(this,800);
        }
    };
    private void capture(){
        if(ScreenService.running||busy)return;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},93);return;
        }
        requestScreen();
    }
    private void requestScreen(){
        java.util.Map<String,String> channels=Channels.list(this);
        if(channels.isEmpty()){
            new AlertDialog.Builder(this).setTitle(Lang.t("Нет адреса Wi-Fi","No Wi-Fi address"))
                .setMessage(Lang.t("Подключитесь к роутеру или включите раздачу интернета на телефоне. Если точка доступа уже включена, подключите к ней зрителя и попробуйте снова.","Join a local Wi-Fi network"))
                .setPositiveButton(Lang.t("Повторить","Retry"),(d,w)->requestScreen()).setNegativeButton(Lang.t("Отмена","Cancel"),null).show();
            return;
        }
        String[] ips=channels.keySet().toArray(new String[0]),labels=new String[ips.length];
        for(int i=0;i<ips.length;i++)labels[i]=channels.get(ips[i])+"  ·  "+ips[i];
        new AlertDialog.Builder(this).setTitle(Lang.t("В какой сети показывать экран?","Choose a network for sharing"))
            .setItems(labels,(d,i)->{castIP=ips[i];startCapture();}).setNegativeButton(Lang.t("Отмена","Cancel"),null).show();
    }
    private void startCapture(){
        startActivityForResult(getSystemService(android.media.projection.MediaProjectionManager.class).createScreenCaptureIntent(),320);
    }
    private int otaLimit=-1;
    private String layoutInfo(){
        if(otaLimit==0)return Lang.t("STORAGE · 2 МиБ · обновление через USB","STORAGE · 2 MiB · USB updates");
        if(otaLimit==1600)return Lang.t("FULL · 651,5 КиБ · OTA до 1600 КиБ","FULL · 651.5 KiB · OTA up to 1600 KiB");
        return Lang.t("Изменение размера диска — только через USB","Resizing erases the drive. Back up files first.");
    }
    private String diskStatus=Lang.t("Для сведений о диске нужна прошивка 3.2","Connect to view drive information");
    private void castPanel(){
        LinearLayout c=section(Lang.t("Экран телефона → браузер","Share phone screen"));
        streamState=label("",14,ACCENT);
        streamState.setTextIsSelectable(true);add(c,streamState,4);
        add(c,label(Lang.t("Для эфира ESP32 не нужна. Выберите Wi-Fi роутера, раздачу телефона или частную VPN. Зритель должен иметь доступ к выбранному адресу. Откройте ссылку в браузере зрителя. Передаётся изображение без звука. Все, у кого есть ссылка в этой сети, смогут смотреть эфир до остановки. HTTP без шифрования.","No ESP32 required. Choose Wi-Fi and open the link on another device on that network. Only share it with trusted viewers."),13,MUTED),6);
        setting(c,Lang.t("До 1280 пикселей вместо 800 · со следующего запуска","1280 pixels instead of 800 · next session"),"hd",false,b->{});
        LinearLayout actions=row();
        weighted(actions,button(Lang.t("Начать эфир","Go live"),ACCENT,this::capture));
        weighted(actions,button(Lang.t("Остановить","Stop"),ERROR,()->stopService(new Intent(this,ScreenService.class))));
        add(c,actions,6);
        add(c,button(Lang.t("Сменить сеть эфира","Change network"),TEXT,()->{
            if(!ScreenService.running){capture();return;}
            stopService(new Intent(this,ScreenService.class));
            transfer.postDelayed(()->{if(active&&streamState!=null)capture();},650);
        }),4);
        add(c,button(Lang.t("Скопировать ссылку","Copy link"),TEXT,()->{
            ScreenServer server=ScreenService.server;
            if(server==null){notice(Lang.t("Сначала запустите эфир","Start sharing first"),true);return;}
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(Lang.t("Эфир","Live"),server.address));
            notice(Lang.t("Ссылка скопирована","Link copied"),false);
        }),4);
        add(c,label(Lang.t("Выберите отдельное окно в системном диалоге, если доступно. При показе всего экрана скрывайте уведомления и не открывайте пароли. Остановка также доступна в уведомлении.","Select a window or screen"),13,MUTED),6);
        LinearLayout drive=section(Lang.t("USB-накопитель","USB drive"));
        storageState=label(diskStatus,14,ACCENT);add(drive,storageState,4);
        add(drive,label(Lang.t("Размер внутреннего PULT зависит от разметки. Для microSD используйте Disk-Mode.bat. Перед обновлением или отключением безопасно извлеките накопитель.","Internal drive size"),13,MUTED),6);
        add(drive,button(Lang.t("Отправить файлы на плату","Send files to board"),ACCENT,()->{
            if (!validAddress(host)) {
                notice(Lang.t("Проверьте адрес платы","Check the board address"),true);
                return;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,new android.net.Uri.Builder()
                    .scheme("http").encodedAuthority(host).path("/files").build()));
            } catch (android.content.ActivityNotFoundException error) {
                notice(Lang.t("Откройте /files в браузере","Open /files in your browser"),true);
            }
        }),4);
        add(drive,button(Lang.t("Обновить состояние","Refresh status"),TEXT,()->run("stats")),4);
        transfer.removeCallbacks(streamTick);streamTick.run();
    }
    private void modes(){
        LinearLayout chooser=section(Lang.t("Режим управления","Control mode"));
        add(chooser,button(Lang.t("Эфир и USB-накопитель","Live and USB drive"),ACCENT,()->{page=6;render();}),2);
        String[] names={Lang.t("Геймпад","Gamepad"),Lang.t("Руль","Wheel"),Lang.t("Аэромышь","Air mouse"),Lang.t("Слайды","Slides"),Lang.t("Браузер","Browser"),Lang.t("Панели","Panels")};
        for(int i=0;i<6;i+=3){
            LinearLayout row=row();
            for(int j=i;j<i+3;j++){int n=j;
                weighted(row,button(names[j],page==j?ACCENT:TEXT,()->{page=n;render();}));
            }
            add(chooser,row,3);
        }
        if(page==6){castPanel();return;}
        LinearLayout c=section(names[page]);
        if(page<2){
            keyboardPad=page==0 && prefs.getBoolean("keyboardPad",false);
            if(page==0){
                LinearLayout modes=row();
                weighted(modes,button("USB HID",!keyboardPad?ACCENT:TEXT,()->{prefs.edit().putBoolean("keyboardPad",false).apply();render();}));
                weighted(modes,button(Lang.t("Клавиши WASD","WASD keys"),keyboardPad?ACCENT:TEXT,()->{prefs.edit().putBoolean("keyboardPad",true).apply();render();}));
                add(c,modes,2);
            }
            padState=label("L  0 / 0     R  0 / 0",13,MUTED);add(c,padState,3);
            padAck=label(ready?Lang.t("Плата на связи · коснитесь стика","Connected · touch a stick"):Lang.t("Нет связи с платой","Board offline"),12,ACCENT);add(c,padAck,3);
        }
        if(page==0){
            LinearLayout sticks=row();
            for(int i=0;i<4;i+=2){
                int a=i;
                sticks.addView(new Stick(this,(x,y)->{int oldX=axes[a],oldY=axes[a+1];axes[a]=PadKeys.axis(x,prefs.getBoolean("dead",false),false);
                    axes[a+1]=PadKeys.axis(y,prefs.getBoolean("dead",false),prefs.getBoolean("invert",false));if(oldX!=axes[a]||oldY!=axes[a+1])game();}),new LinearLayout.LayoutParams(0,dp(144),1));
            }
            add(c,sticks,4);
        }
        if(page==1||page==2){
            add(c,label(page==1?Lang.t("Держите телефон ровно при включении. Наклон задаёт ось X.","Hold phone level to start. Tilt to steer."):Lang.t("Поворачивайте телефон влево и вправо, наклоняйте для движения по вертикали.","Turn left or right and tilt to move vertically."),14,MUTED),4);
            Button b=button(page==1?Lang.t("Включить руль","Start wheel"):Lang.t("Включить аэромышь","Start air mouse"),ACCENT,()->{});
            b.setOnClickListener(v->sense(page==1,b));add(c,b,6);
            if(page==2)keys(c,new String[]{Lang.t("Левый","Left"),Lang.t("Правый","Right")},new String[]{"click l","click r"});
        }
        if(page<2){
            String[] names2=keyboardPad?PadKeys.keys:new String[]{"A","B","X","Y","L","R","Select","Start","LT","RT","L3","R3"};
            int[] bits=PadKeys.mapping(!keyboardPad && page==0 && prefs.getBoolean("sequential",false));
            for(int j=0;j<names2.length;j+=4){
                LinearLayout r=row();
                for(int i=j;i<j+4;i++){
                    int bit=1<<bits[i];
                    Button b=button(names2[i],TEXT,()->{});
                    b.setOnTouchListener((v,e)->{
                        int a=e.getActionMasked();
                        if(a==0||a==1||a==3){
                            v.getParent().requestDisallowInterceptTouchEvent(a==0);
                            if(a==0)buttons|=bit;else buttons&=~bit;
                            v.setPressed(a==0);style(b,a==0?ACCENT:CONTROL,a==0?BG:TEXT);game();
                        }
                        return true;
                    });weighted(r,b);
                }add(c,r,4);
            }
            if(page==0){
                if(!keyboardPad)setting(c,Lang.t("Кнопки подряд 1–12","Sequential buttons 1–12"),"sequential",false,v->{stopModes();render();});
                setting(c,Lang.t("Мёртвая зона осей 20%","20% axis dead zone"),"dead",false,v->stopModes());
                setting(c,Lang.t("Инверсия Y","Invert Y"),"invert",false,v->stopModes());
            }
            if(keyboardPad)add(c,label(Lang.t("Левый стик — WASD, правый — стрелки. Клавиши повторяются короткими нажатиями. Используйте в игре с клавиатурным управлением.","Left stick sends WASD, right sends arrows. Keys repeat as short taps."),13,MUTED),8);
            else{
                add(c,label(Lang.t("Стандартный USB HID. Для проверки в Windows откройте Win + R → joy.cpl → Свойства.","Standard USB HID, no XInput. Test with joy.cpl on Windows."),13,MUTED),8);
                if(page==0)add(c,button(Lang.t("Тест стиков и кнопок","Test sticks and buttons"),ACCENT,this::testGame),6);
            }
            add(c,button(Lang.t("Стоп · вернуть в центр","Stop · center sticks"),ERROR,()->{stopModes();send(new Command("panic"),true);render();}),5);
        }
        if(page==3){
            keys(c,new String[]{Lang.t("← Назад","← Back"),Lang.t("Далее →","Next →")},new String[]{"press PGUP","press PGDN"});
            keys(c,new String[]{Lang.t("С начала","From start"),Lang.t("С текущего","Resume"),Lang.t("Выход","Exit")},new String[]{"press F5","press SHIFT+F5","press ESC"});
            keys(c,new String[]{Lang.t("Первый","First"),Lang.t("Экран","Screen"),Lang.t("Последний","Last")},new String[]{"press HOME","press B","press END"});
        }
        if(page==4){
            keys(c,new String[]{Lang.t("Назад","Back"),Lang.t("Вперёд","Forward"),Lang.t("Обновить","Refresh")},new String[]{"press ALT+LEFT","press ALT+RIGHT","press CTRL+R"});
            keys(c,new String[]{Lang.t("Новая","New"),Lang.t("Сменить","Switch"),Lang.t("Закрыть","Close")},new String[]{"press CTRL+T","press CTRL+TAB","press CTRL+W"});
            keys(c,new String[]{Lang.t("Адрес","Address"),Lang.t("Найти","Find"),Lang.t("Вернуть","Restore")},new String[]{"press CTRL+L","press CTRL+F","press CTRL+SHIFT+T"});
        }
        if(page==5)deck(c);
    }
    private void deck(LinearLayout c){
        int n=prefs.getInt("deck",0);
        LinearLayout files = row();
        weighted(files,button(Lang.t("Экспорт листа","Export page"),TEXT,()->pickPanelFile(n,true)));
        weighted(files,button(Lang.t("Импорт листа","Import page"),TEXT,()->pickPanelFile(n,false)));
        add(c,files,4);
        LinearLayout backups = row();
        weighted(backups,button(Lang.t("Копия всех панелей","Back up all panels"),TEXT,()->pickDeck(true)));
        weighted(backups,button(Lang.t("Восстановить всё","Restore all panels"),TEXT,()->pickDeck(false)));
        add(c,backups,4);
        LinearLayout bar=row();
        for(int i=0;i<3;i++){int j=i;weighted(bar,button(Lang.t("Лист ","Page ")+(i+1),i==n?ACCENT:TEXT,()->{prefs.edit().putInt("deck",j).apply();selected=-1;render();}));}
        add(c,bar,4);
        add(c,button(Lang.t("Шаблон панели","Panel template"),ACCENT,()->templates(n)),4);
        add(c,label(selected<0?Lang.t("Удерживайте плитку для настройки.","Hold a tile to edit it"):Lang.t("Выберите вторую плитку для обмена.","Select the other tile"),13,MUTED),6);
        for(int i=0;i<8;i+=2){
            LinearLayout row=row();
            for(int j=i;j<i+2;j++){
                int k=n*8+j;
                String name=prefs.getString("tile"+k,"+"),cmd=prefs.getString("act"+k,"");
                Button b=button(name,k==selected?ACCENT:TEXT,()->{
                    if(selected>=0){
                        SharedPreferences.Editor ed=prefs.edit();
                        for(String key:new String[]{"tile","act","size"}){
                            String def=key.equals("size")?"64":key.equals("tile")?"+":"";
                            ed.putString(key+selected,prefs.getString(key+k,def)).putString(key+k,prefs.getString(key+selected,def));
                        }
                        ed.apply();selected=-1;render();
                    }else if(cmd.isEmpty())editTile(k);
                    else if(cmd.matches("#[1-8]")){
                        String data=getSharedPreferences("macros",MODE_PRIVATE).getString("m"+(Integer.parseInt(cmd.substring(1))-1),"");
                        if(data.isEmpty())notice(Lang.t("Макрос ещё не записан","Macro missing"),true);else play(data);
                    }else run(cmd);
                });
                b.setMinimumHeight(dp(Integer.parseInt(prefs.getString("size"+k,"64"))));
                b.setOnLongClickListener(v->{editTile(k);return true;});
                weighted(row,b);
            }add(c,row,5);
        }
    }
    private static final int PANEL_EXPORT = 410, PANEL_IMPORT = 413;

    private void pickPanelFile(int page, boolean export) {
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(export ? "text/plain" : "*/*");
        if (export) picker.putExtra(Intent.EXTRA_TITLE, "Pult-panel-" + (page + 1) + ".pultpanel.txt");
        startActivityForResult(picker, (export ? PANEL_EXPORT : PANEL_IMPORT) + page);
    }

    private void panelFile(int page, boolean export, android.net.Uri uri) {
        new Thread(() -> {
            try {
                if (export) {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri,"wt")) {
                        PanelFile.write(PanelFile.snapshot(prefs,page),out);
                    }
                    runOnUiThread(() -> notice(Lang.t("Лист сохранён","Page saved"),false));
                    return;
                }
                java.util.Properties data;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    data = PanelFile.read(in);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                        .setTitle(Lang.t("Заменить лист ","Replace page ") + (page + 1) + "?")
                        .setMessage(Lang.t("Файл заменит восемь кнопок. Ссылки #1–#8 используют местные макросы. Импорт ничего не запускает.",
                                "This replaces eight buttons. Links #1–#8 use local macros. Import does not run any actions."))
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(android.R.string.ok,(dialog,which)->{
                            SharedPreferences.Editor editor = prefs.edit();
                            for (int tile = 0; tile < PanelFile.TILES; tile++)
                                for (String field : PanelFile.FIELDS)
                                    editor.putString(field + (page * PanelFile.TILES + tile),data.getProperty(field + tile));
                            editor.apply();
                            selected = -1;
                            render();
                        }).show();
                });
            } catch (java.io.IOException | RuntimeException error) {
                runOnUiThread(() -> notice(Lang.t("Ошибка файла панели","Panel file error"),true));
            }
        },"panel-file").start();
    }

    private static final int EXPORT_DECK = 416, IMPORT_DECK = 417;

    private void pickDeck(boolean export) {
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(export ? "application/json" : "*/*");
        if (export) picker.putExtra(Intent.EXTRA_TITLE,"Pult-Backup.json");
        startActivityForResult(picker,export ? EXPORT_DECK : IMPORT_DECK);
    }

    private void deckFile(android.net.Uri uri, boolean export) {
        new Thread(() -> {
            try {
                SharedPreferences macros = getSharedPreferences("macros",MODE_PRIVATE);
                if (export) {
                    JSONObject backup = new JSONObject().put("format","pult-deck-1");
                    JSONArray pages = new JSONArray();
                    for (int page = 0; page < 3; page++) {
                        java.util.Properties panel = PanelFile.snapshot(prefs,page);
                        PanelFile.validate(panel);
                        JSONObject row = new JSONObject();
                        for (String key : panel.stringPropertyNames()) {
                            if (!key.equals("format")) row.put(key,panel.getProperty(key));
                        }
                        pages.put(row);
                    }
                    JSONArray entries = new JSONArray();
                    for (int i = 0; i < 8; i++) {
                        String body = macros.getString("m"+i,"");
                        entries.put(new JSONObject().put("name",macros.getString("n"+i,""))
                                .put("steps",body.isEmpty()?new JSONArray():macroData(body)));
                    }
                    backup.put("pages",pages).put("macros",entries);
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri,"wt")) {
                        out.write(backup.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    runOnUiThread(() -> notice(Lang.t("Копия сохранена","Backup saved"),false));
                    return;
                }
                JSONObject backup;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int size;
                    while ((size = in.read(chunk)) > 0) {
                        if (data.size() + size > 5_000_000) throw new java.io.IOException();
                        data.write(chunk,0,size);
                    }
                    backup = new JSONObject(new String(data.toByteArray(),java.nio.charset.StandardCharsets.UTF_8));
                }
                if (!backup.getString("format").equals("pult-deck-1")) throw new JSONException("Invalid format");
                JSONArray pages = backup.getJSONArray("pages"), entries = backup.getJSONArray("macros");
                if (pages.length()!=3 || entries.length()!=8) throw new JSONException("Invalid counts");
                for (int page = 0; page < 3; page++) {
                    java.util.Properties panel = new java.util.Properties();
                    panel.setProperty("format","pult-panel-1");
                    JSONObject row = pages.getJSONObject(page);
                    for (int tile = 0; tile < PanelFile.TILES; tile++)
                        for (String field : PanelFile.FIELDS) panel.setProperty(field+tile,row.getString(field+tile));
                    PanelFile.validate(panel);
                }
                for (int i = 0; i < 8; i++) {
                    JSONObject entry = entries.getJSONObject(i);
                    JSONArray steps = entry.getJSONArray("steps");
                    if (entry.getString("name").length()>512 || steps.length()>100) throw new JSONException("Invalid macro");
                    for (int step=0;step<steps.length();step++) Command.fromJson(steps.getJSONObject(step));
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this).setTitle(Lang.t("Восстановить панели?","Restore panels?"))
                        .setMessage(Lang.t("Будут заменены три листа и восемь слотов макросов.",
                                "This replaces three pages and eight macro slots."))
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(android.R.string.ok,(dialog,which)->{
                            SharedPreferences.Editor panelEdit=prefs.edit(), macroEdit=macros.edit();
                            for (int page=0;page<3;page++){
                                JSONObject row=pages.optJSONObject(page);
                                for (int tile=0;tile<PanelFile.TILES;tile++)
                                    for(String field:PanelFile.FIELDS)
                                        panelEdit.putString(field+(page*PanelFile.TILES+tile),row.optString(field+tile));
                            }
                            for (int i=0;i<8;i++){
                                JSONObject entry=entries.optJSONObject(i);
                                JSONArray steps=entry.optJSONArray("steps");
                                if(steps.length()==0)macroEdit.remove("n"+i).remove("m"+i);
                                else macroEdit.putString("n"+i,entry.optString("name")).putString("m"+i,steps.toString());
                            }
                            ui.removeCallbacksAndMessages(playback);
                            macroEdit.apply();
                            panelEdit.apply();
                            selected=-1;
                            render();
                        }).show();
                });
            } catch (Exception error) {
                runOnUiThread(()->notice(Lang.t("Ошибка копии панелей","Panel backup error"),true));
            }
        },"deck-backup").start();
    }

    private void editTile(int k){
        LinearLayout box=column();
        EditText name=input(Lang.t("Название","Name"),prefs.getString("tile"+k,""),1);
        EditText cmd=input(Lang.t("press CTRL+C или #1 для макроса","press CTRL+C or #1 for macro 1"),prefs.getString("act"+k,""),1);
        add(box,button(Lang.t("Выбрать действие","Choose action"),ACCENT,()->{
            String[] list={"click l","click r","press SPACE","press ENTER","press CTRL+C","press CTRL+V","press CTRL+Z","press F5","press ESC","press LEFT","press RIGHT","#1","#2","#3","#4","#5","#6","#7","#8"};
            new AlertDialog.Builder(this).setItems(list,(dlg,i)->{cmd.setText(list[i]);if(name.length()==0)name.setText(list[i]);}).show();
        }),4);
        add(box,name,4);add(box,cmd,4);
        Switch large=new Switch(this);large.setText(Lang.t("Крупная кнопка","Large button"));large.setChecked(prefs.getString("size"+k,"64").equals("100"));add(box,large,4);
        new AlertDialog.Builder(this).setTitle(Lang.t("Плитка","Tile")).setView(box).setPositiveButton(Lang.t("Сохранить","Save"),(d,w)->{
            String a=cmd.getText().toString().trim(),t=name.getText().toString().trim();
            prefs.edit().putString("tile"+k,a.isEmpty()?"+":t.isEmpty()?a:t).putString("act"+k,a).putString("size"+k,large.isChecked()?"100":"64").apply();render();
        }).setNeutralButton(Lang.t("Переместить","Move"),(d,w)->{selected=k;render();}).setNegativeButton(Lang.t("Отмена","Cancel"),null).show();
    }

    private void remote() {
        LinearLayout strip=row();
        weighted(strip,button(Lang.t("Слайды","Slides"),TEXT,()->{page=3;select(4);}));
        weighted(strip,button(Lang.t("Геймпад","Gamepad"),ACCENT,()->{page=0;select(4);}));
        weighted(strip,button(Lang.t("Панели","Panels"),TEXT,()->{page=5;select(4);}));
        add(body,strip,6);
        LinearLayout mouse = section(Lang.t("Мышь","Mouse"));
        Trackpad pad = new Trackpad(this, new Trackpad.Gestures() {
            public void extra(String raw){send(Command.parse(raw),false);}
            public void move(int x, int y) { send(new Command("move", "" + x, "" + y), false); }
            public void scroll(int n) { send(new Command("scroll", "" + n), false); }
            public void key(String key) { send(new Command("press", key), true); }
            public void click(String button) { send(new Command("click", button), true); }
        });
        pad.setBackground(shape(0xFF081528, 16, OUTLINE));
        pad.setStabilization(prefs.getBoolean("stabilize", true));
        pad.setReverseScroll(prefs.getBoolean("reverse_scroll", false));
        pad.setShortcuts(prefs.getBoolean("three_fingers", true));
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        mouse.addView(pad, new LinearLayout.LayoutParams(-1, dp(landscape ? 164 : 230)));
        add(mouse, label(Lang.t("Один палец — курсор и клик · два — прокрутка и правый клик","One finger moves and taps. Two scroll or right-click."), 13, MUTED), 7);
        keys(mouse, new String[]{Lang.t("Левый","Left"), Lang.t("Средний","Middle"), Lang.t("Правый","Right")}, new String[]{"click l", "click m", "click r"});
        LinearLayout mouseActions = row();
        weighted(mouseActions, button(Lang.t("Двойной клик","Double click"), TEXT, () -> run("dclick l")));
        holdButton = button("", ACCENT, () -> {
            if (holdPending) return;
            holdPending = send(new Command(leftHeld ? "up" : "down", "l"), true);
            updateHoldButton();
        });
        weighted(mouseActions, holdButton);
        updateHoldButton();
        add(mouse, mouseActions, 6);
        keys(mouse, new String[]{Lang.t("Назад","Back"), Lang.t("Вперёд","Forward")}, new String[]{"click b", "click f"});
        TextView speedLabel = label("", 13, MUTED);
        add(mouse, speedLabel, 7);
        SeekBar speed = new SeekBar(this);
        speed.setMax(30);
        speed.setProgress(prefs.getInt("speed", 9));
        speedLabel.setText(speedText(speed.getProgress()));
        speed.setContentDescription(Lang.t("Чувствительность трекпада","Sensitivity"));
        speed.setProgressTintList(ColorStateList.valueOf(ACCENT));
        speed.setThumbTintList(ColorStateList.valueOf(ACCENT));
        pad.setSensitivity(0.5f + speed.getProgress() / 10f);
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                pad.setSensitivity(0.5f + progress / 10f);
                speedLabel.setText(speedText(progress));
                if (user) prefs.edit().putInt("speed", progress).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        mouse.addView(speed);
        setting(mouse, Lang.t("Удерживать направление прямого жеста","Lock straight movements"), "stabilize", true, pad::setStabilization);
        setting(mouse, Lang.t("Обратная прокрутка","Reverse scrolling"), "reverse_scroll", false, pad::setReverseScroll);
        setting(mouse, Lang.t("Сочетания тремя пальцами","Three-finger shortcuts"), "three_fingers", true, pad::setShortcuts);

        pad.precise=prefs.getBoolean("precise",false);
        pad.acceleration=prefs.getBoolean("accel",false);
        pad.dragEnabled=prefs.getBoolean("tapdrag",false);
        pad.advanced=prefs.getBoolean("advanced",false);
        pad.inertia=prefs.getBoolean("glide",false);
        pad.haptic=prefs.getBoolean("buzz",true);
        pad.interval=prefs.getBoolean("fast",true)?8:20;
        Button expand=button(Lang.t("На весь экран","Full screen"),ACCENT,()->{
            android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
            mouse.removeView(pad);LinearLayout full=column();full.setBackgroundColor(BG);
            full.addView(pad,new LinearLayout.LayoutParams(-1,0,1));
            keys(full,new String[]{Lang.t("Левый","Left"),Lang.t("Средний","Middle"),Lang.t("Правый","Right")},new String[]{"click l","click m","click r"});
            add(full,button(Lang.t("Свернуть","Collapse"),ACCENT,dialog::dismiss),4);
            dialog.setContentView(full);dialog.setOnDismissListener(d->{full.removeView(pad);if(active)render();});dialog.show();
        });
        mouse.addView(expand,1,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout opts=section(Lang.t("Жесты и скорость","Gestures and speed"));
        setting(opts,Lang.t("Интервал 8 мс вместо 20","8 ms interval instead of 20"),"fast",true,v->pad.interval=v?8:20);
        setting(opts,Lang.t("Точное наведение","Precision mode"),"precise",false,v->pad.precise=v);
        setting(opts,Lang.t("Ускорение курсора","Pointer acceleration"),"accel",false,v->pad.acceleration=v);
        setting(opts,Lang.t("Двойное касание и перетаскивание","Double tap and drag"),"tapdrag",false,v->pad.dragEnabled=v);
        setting(opts,Lang.t("Инерция прокрутки","Scroll inertia"),"glide",false,v->pad.inertia=v);
        setting(opts,Lang.t("Масштаб и горизонтальная прокрутка · 3.0","Zoom and horizontal scroll · 3.0"),"advanced",false,v->pad.advanced=v);
        setting(opts,Lang.t("Отклик при касании","Haptics"),"buzz",true,v->pad.haptic=v);
        add(opts,label(Lang.t("Четыре пальца открывают обзор окон, если включены сочетания жестами.","Four fingers open task view when gestures are enabled."),13,MUTED),4);
        LinearLayout media = section(Lang.t("Звук и воспроизведение","Media"));
        keys(media, new String[]{Lang.t("Тише","Quieter"), Lang.t("Без звука","Mute"), Lang.t("Громче","Louder")}, new String[]{"voldown", "mute", "volup"});
        keys(media, new String[]{Lang.t("Назад","Back"), Lang.t("Пуск / пауза","Play / pause"), Lang.t("Вперёд","Forward")}, new String[]{"prev", "playpause", "next"});
        keys(media, new String[]{Lang.t("Стоп","Stop"), Lang.t("Яркость −","Dim"), Lang.t("Яркость +","Brighten")},
                new String[]{"stopmedia", "brightness_down", "brightness_up"});

        LinearLayout windows = section(Lang.t("Окна ПК","Windows"));
        keys(windows, new String[]{Lang.t("Смена окна","Switch app"), Lang.t("Рабочий стол","Desktop"), Lang.t("Блокировка","Lock")},
                new String[]{"alt_tab", "desktop", "lock"});
        keys(windows, new String[]{Lang.t("Диспетчер задач","Task manager"), Lang.t("Снимок экрана","Screenshot")}, new String[]{"taskmgr", "press PRTSC"});
        add(windows, label(Lang.t("Жесты тремя пальцами: ← смена окна, → рабочий стол, ↑ блокировка, ↓ диспетчер задач.","Three fingers · ← switch app, → desktop, ↑ lock, ↓ task manager."), 13, MUTED), 7);
    }

    private static String speedText(int progress) {
        return String.format(Locale.getDefault(), Lang.t("Чувствительность ×%.1f","Sensitivity ×%.1f"), 0.5f + progress / 10f);
    }

    private void updateHoldButton() {
        if (holdButton == null) return;
        holdButton.setText(holdPending ? Lang.t("Жду плату…","Waiting for board…") : leftHeld ? Lang.t("Отпустить левую","Release left") : Lang.t("Зажать левую","Hold left"));
        holdButton.setEnabled(!holdPending);
    }

    private void setting(LinearLayout card, String title, String key, boolean initial,
                         java.util.function.Consumer<Boolean> action) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setTextColor(TEXT);
        toggle.setTextSize(13);
        toggle.setMinHeight(dp(44));
        toggle.setChecked(prefs.getBoolean(key, initial));
        toggle.setOnCheckedChangeListener((view, enabled) -> {
            prefs.edit().putBoolean(key, enabled).apply();
            action.accept(enabled);
        });
        add(card, toggle, 2);
    }

    private final ArrayDeque<Command> textQueue=new ArrayDeque<>();
    private Command textPending;
    private final Runnable textStep=this::nextText;
    private final Runnable textTimeout=()->{cancelText();notice(Lang.t("Печать остановлена · нет ответа","Typing stopped · timeout"),true);};
    private void cancelText(){
        textQueue.clear();textPending=null;
        ui.removeCallbacks(textStep);ui.removeCallbacks(textTimeout);
    }
    private void nextText(){
        if(!active||!ready||tab!=1){cancelText();return;}
        textPending=textQueue.poll();
        if(textPending==null){notice(Lang.t("Плата приняла текст","Text accepted"),false);return;}
        if(!send(textPending,true)){cancelText();return;}
        ui.postDelayed(textTimeout,6000);
    }
    private void sendWindowsText(String s){
        if(!ready){notice(Lang.t("Подключите плату","Connect the board"),true);return;}
        if(textPending!=null||!textQueue.isEmpty())return;
        try{textQueue.addAll(TextPlan.make(s));}
        catch(IllegalArgumentException ex){
            notice(Lang.t("До 512 знаков: английский, русский, цифры и ASCII","Up to 512 characters: English, Russian, digits and ASCII"),true);return;
        }
        nextText();
    }
    private void typing() {
        LinearLayout num=section("NumPad · USB 3.0");
        for(String line:new String[]{"789","456","123"}){
            String[] digits=line.split("(?<=.)");
            keys(num,digits,new String[]{"press KP"+digits[0],"press KP"+digits[1],"press KP"+digits[2]});
        }
        keys(num,new String[]{"0",".","Enter"},new String[]{"press KP0","press KPDOT","press KPENTER"});
        keys(num,new String[]{"Num Lock","−","+"},new String[]{"press NUMLOCK","press KPMINUS","press KPPLUS"});
        LinearLayout card = section(Lang.t("Напечатать на ПК","Type on PC"));
        textField = input(Lang.t("Текст","Text"), draft, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        textField.setMinLines(3);
        textField.setMaxLines(6);
        card.addView(textField);
        LinearLayout actions = row();
        weighted(actions, button(Lang.t("Отправить","Send"), ACCENT, () -> {
            String text = textField.getText().toString();
            if (text.trim().isEmpty()) notice(Lang.t("Введите текст","Enter text"), false);
            else if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) notice(Lang.t("Отправляйте по одной строке","Send one line at a time"), false);
            else if(prefs.getBoolean("windowsLayout",false))sendWindowsText(text);
            else run("type " + text);
        }));
        weighted(actions, button(Lang.t("Сохранить фразу","Save phrase"), TEXT, this::savePhrase));
        add(card, actions, 6);
        add(card,button(Lang.t("Исправить EN ↔ RU один раз","Fix swapped EN / RU once"),ACCENT,()->{
            cancelText();run("press ALT+SHIFT");
        }),5);
        setting(card,Lang.t("Windows · автосмена с Input-4.0.bat","Windows · sync with Input-4.0.bat"),"windowsLayout",false,v->cancelText());
        add(card,label(Lang.t("Если Hello печатается как Руддщ, исправьте раскладку один раз и повторите ввод. Для автосмены запустите Input-4.0.bat на ПК, включите переключатель и выберите поле ввода на ПК. Нужны EN (США) и RU, Caps Lock выключен.","If Hello appears as Руддщ, fix the layout once and retry. For automatic switching, run Input-4.0.bat on Windows, enable sync and focus the target field. Use US and Russian keyboards with Caps Lock off."),13,MUTED),4);
        add(card,button(Lang.t("Остановить печать","Stop typing"),ERROR,()->{cancelText();run("panic");}),4);
        add(card, label(Lang.t("В прошивке из GitHub кириллица использует русскую раскладку ПК и Alt+Shift.","Cyrillic requires Russian keyboard layout and Alt+Shift on the PC."), 13, MUTED), 7);
        LinearLayout phrases = section(Lang.t("Сохранённые фразы","Saved phrases"));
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
            item.setOnLongClickListener(v -> confirmDelete(Lang.t("Удалить фразу?","Delete phrase?"), () -> {
                store.edit().remove(key).apply();
                render();
            }));
            add(phrases, item, 4);
        }
        if (count == 0) phrases.addView(label(Lang.t("Здесь появятся сохранённые фразы.","Saved phrases appear here"), 14, MUTED));
        LinearLayout keyboard = section(Lang.t("Клавиши","Keys"));
        keys(keyboard, new String[]{"Esc", "Tab", "Enter", "⌫"},
                new String[]{"press ESC", "press TAB", "press ENTER", "press BACKSPACE"});
        keys(keyboard, new String[]{"←", "↑", "↓", "→"},
                new String[]{"press LEFT", "press UP", "press DOWN", "press RIGHT"});
        keys(keyboard, new String[]{Lang.t("Копировать","Copy"), Lang.t("Вставить","Paste"), Lang.t("Отменить","Undo")},
                new String[]{"press CTRL+C", "press CTRL+V", "press CTRL+Z"});
        keys(keyboard, new String[]{Lang.t("Русская","Russian"), Lang.t("Английская","English"), Lang.t("Сменить","Switch")},
                new String[]{"layout ru", "layout en", "layout toggle"});
        keys(keyboard, new String[]{"Home", "End", "PgUp", "PgDn"},
                new String[]{"press HOME", "press END", "press PAGEUP", "press PAGEDOWN"});
        keys(keyboard, new String[]{Lang.t("Искать","Search"), Lang.t("Выделить всё","Select all"), Lang.t("Вырезать","Cut")},
                new String[]{"press CTRL+F", "press CTRL+A", "press CTRL+X"});
        add(keyboard, button(Lang.t("Функциональные клавиши F1–F12","Function keys"), TEXT, this::functionKeys), 6);
    }

    private void functionKeys() {
        String[] names = new String[12];
        for (int i = 0; i < names.length; i++) names[i] = "F" + (i + 1);
        new AlertDialog.Builder(this).setTitle(Lang.t("Функциональные клавиши","Function keys"))
                .setItems(names, (dialog, index) -> run("press " + names[index]))
                .setNegativeButton(Lang.t("Закрыть","Close"), null).show();
    }

    private void savePhrase() {
        String text = textField.getText().toString().trim();
        if (text.isEmpty()) {
            notice(Lang.t("Введите фразу","Enter phrase"), false);
            return;
        }
        SharedPreferences store = getSharedPreferences("snips", MODE_PRIVATE);
        for (int i = 0; i < 12; i++) {
            if (!store.contains("s" + i)) {
                store.edit().putString("s" + i, text).apply();
                render();
                notice(Lang.t("Фраза сохранена","Phrase saved"), false);
                return;
            }
        }
        notice(Lang.t("Список заполнен. Удерживайте фразу для удаления.","List full"), false);
    }

    private void macros() {
        LinearLayout card = section(Lang.t("Запись макроса","Record macro"));
        add(card, label(recording == null
                ? Lang.t("Начните запись, затем используйте кнопки пульта или клавиатуры.","Start recording, then use the controls.")
                : Lang.t("Запись идёт · действия с мышью и клавишами сохраняются, движение курсора пропускается.","Recording mouse and keyboard actions"),
                14, MUTED), 0);
        LinearLayout controls = row();
        weighted(controls, button(recording == null ? Lang.t("Начать запись","Record") : Lang.t("Сохранить запись","Save recording"), ACCENT, this::toggleRecording));
        weighted(controls, button(Lang.t("Остановить запуск","Stop playback"), TEXT, () -> {
            ui.removeCallbacksAndMessages(playback);
            send(new Command("panic"), true);
        }));
        add(card, controls, 8);
        LinearLayout saved = section(Lang.t("Сохранённые макросы","Saved macros"));
        SharedPreferences store = getSharedPreferences("macros", MODE_PRIVATE);
        boolean empty = true;
        for (int i = 0; i < 8; i++) {
            final int slot = i;
            String value = store.getString("m" + i, "");
            if (value.isEmpty()) continue;
            empty = false;
            String name = store.getString("n" + i, "");
            if (name.isEmpty()) name = Lang.t("Макрос ","Macro ") + (i + 1);
            String currentName = name;
            LinearLayout holder = row();
            weighted(holder, button("▶  " + name, TEXT, () -> play(value)));
            holder.addView(button(Lang.t("Правка","Edit"), TEXT, () -> {
                EditText edit = input(Lang.t("Название","Name"), currentName, InputType.TYPE_CLASS_TEXT);
                new AlertDialog.Builder(this).setTitle(Lang.t("Название макроса","Macro name")).setView(edit)
                        .setPositiveButton(Lang.t("Сохранить","Save"), (dialog, which) -> {
                            store.edit().putString("n" + slot, edit.getText().toString().trim()).apply();
                            render();
                        }).setNeutralButton(Lang.t("Удалить","Delete"), (dialog, which) -> confirmDelete(Lang.t("Удалить макрос?","Delete macro?"), () -> {
                            store.edit().remove("m" + slot).remove("n" + slot).apply();
                            render();
                        })).setNegativeButton(Lang.t("Отмена","Cancel"), null).show();
            }));
            add(saved, holder, 4);
        }
        if (empty) saved.addView(label(Lang.t("Макросов пока нет.","No macros yet"), 14, MUTED));
    }

    private void toggleRecording() {
        if (recording == null) {
            if (!ready) {
                notice(Lang.t("Сначала подключите плату","Connect the board first"), true);
                return;
            }
            ui.removeCallbacksAndMessages(playback);
            recording = new JSONArray();
            lastRecorded = 0;
            render();
            notice(Lang.t("Запись началась","Recording started"), false);
            return;
        }
        JSONArray result = recording;
        if (result.length() == 0) {
            recording = null;
            render();
            notice(Lang.t("Запись пуста","Empty recording"), false);
            return;
        }
        SharedPreferences store = getSharedPreferences("macros", MODE_PRIVATE);
        int slot = 0;
        while (slot < 8 && store.contains("m" + slot)) slot++;
        if (slot == 8) {
            notice(Lang.t("Все слоты заняты. Удалите макрос и нажмите «Сохранить запись».","All slots full. Delete a macro and save again."), true);
            return;
        }
        final int index = slot;
        EditText name = input(Lang.t("Название","Name"), Lang.t("Макрос ","Macro ") + (index + 1), InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this).setTitle(Lang.t("Сохранить макрос","Save macro")).setView(name)
                .setPositiveButton(Lang.t("Сохранить","Save"), (dialog, which) -> {
                    store.edit().putString("m" + index, result.toString())
                            .putString("n" + index, name.getText().toString().trim()).apply();
                    recording = null;
                    render();
                    notice(Lang.t("Макрос сохранён","Macro saved"), false);
                }).setNegativeButton(Lang.t("Продолжить запись","Resume recording"), null)
                .setNeutralButton(Lang.t("Удалить запись","Discard"), (dialog, which) -> {
                    recording = null;
                    render();
                }).show();
    }

    private JSONArray macroData(String stored) throws JSONException {
        if (stored.startsWith("[")) return new JSONArray(stored);
        JSONArray result = new JSONArray();
        for (String line : stored.split("\n")) {
            String[] parts = line.split("\\|", -1);
            if (parts.length < 2) throw new JSONException(Lang.t("строка макроса повреждена","Invalid macro line"));
            String[] args = java.util.Arrays.copyOfRange(parts, 2, parts.length);
            result.put(new Command(parts[1], args).json(0).put("delay", Long.parseLong(parts[0])));
        }
        return result;
    }

    private void play(String stored) {
        if (!ready || recording != null) {
            notice(recording != null ? Lang.t("Сначала завершите запись","Finish recording first") : Lang.t("Сначала подключите плату","Connect the board first"), true);
            return;
        }
        ui.removeCallbacksAndMessages(playback);
        try {
            JSONArray steps = macroData(stored);
            if (steps.length() > 100) throw new JSONException(Lang.t("слишком много шагов","Too many steps"));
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
            notice(Lang.t("Запущен макрос · шагов: ","Running macro · steps ") + steps.length(), false);
        } catch (JSONException | IllegalArgumentException error) {
            ui.removeCallbacksAndMessages(playback);
            notice(Lang.t("Этот макрос не удалось прочитать","Cannot read macro"), true);
        }
    }

    private final Monitor monitor=new Monitor();
    private int panel,interval=2,progress,errors,replies;
    private String board="—",otaStatus=Lang.t("Образ пока не выбран","No image selected"),diag="",exportData,selectedName="";
    private TextView result,info,debug,live;
    private android.widget.ProgressBar bar;
    private Firmware selectedImage;
    private boolean busy,reading;
    private final Handler transfer=new Handler(Looper.getMainLooper());
    private void toolsPanel(){
        LinearLayout menu=row();
        String[] pages={Lang.t("Связь","Connection"),Lang.t("Графики","Charts"),Lang.t("Отладка","Debug"),Lang.t("Прошивка","Firmware")};
        for(int i=0;i<4;i++){
            int index=i;
            weighted(menu,button(pages[i],panel==index?ACCENT:TEXT,()->{panel=index;render();if(ready)send(new Command("stats"),false);}));
        }
        add(body,menu,4);
        if(panel==0)return;
        if(panel==1){
            LinearLayout options=section(Lang.t("Мониторинг","Monitoring"));
            LinearLayout rate=row();
            for(int seconds:new int[]{1,2,5,10}){
                weighted(rate,button(seconds+Lang.t(" с"," s"),interval==seconds?ACCENT:TEXT,()->{interval=seconds;render();}));
            }
            add(options,rate,0);
            LinearLayout actions=row();
            weighted(actions,button(monitor.paused?Lang.t("Продолжить","Resume"):Lang.t("Пауза","Pause"),ACCENT,()->{monitor.paused=!monitor.paused;render();}));
            weighted(actions,button(Lang.t("Сброс","Reset"),TEXT,monitor::clear));
            weighted(actions,button("CSV",TEXT,()->export(monitor.csv(),true)));
            add(options,actions,4);
            LinearLayout range=row();
            for(int count:new int[]{30,60,300})weighted(range,button(""+count,count==monitor.window?ACCENT:TEXT,()->{monitor.window=count;render();}));
            add(options,label(Lang.t("Последние измерения · до 300 в памяти","Recent samples · up to 300 in memory"),12,MUTED),7);
            add(options,range,2);
            add(options,label(Lang.t("RTT — время ответа на запрос статистики. Сигнал выводится с 3.1 при одном клиенте Wi-Fi. Ошибки и пропуски считаются с запуска платы.","RTT measures the time to fetch board statistics."),12,MUTED),6);
            for(int i=0;i<monitor.names.length;i++){
                LinearLayout tile=card();
                tile.addView(monitor.new Plot(this,i),new LinearLayout.LayoutParams(-1,dp(144)));
                add(body,tile,8);
            }
        }else if(panel==2){
            LinearLayout c=section(Lang.t("Состояние и ошибки","Status and errors"));
            debug=label(diag,14,TEXT);debug.setTextIsSelectable(true);add(c,debug,2);
            live=label("",13,ACCENT);add(c,live,4);counts();
            keys(c,new String[]{Lang.t("Связь","Connection"),"USB",Lang.t("Сводка","Summary")},new String[]{"ping","mouse_diag","stats"});
            add(c,button(Lang.t("Проверить связь · 10 запросов","Test connection · 10 requests"),ACCENT,()->{
                if(!ready){notice(Lang.t("Нет подключения","Disconnected"),true);return;}
                if(pings>0)return;
                pings=10;totalPing=0;worst=0;send(new Command("ping"),false);
            }),4);
            add(c,button(Lang.t("Сохранить отчёт без текста команд","Save report without command text"),TEXT,()->export(Lang.t("Пульт 6 · Архив · ","Pult 6 · Legacy · ")+channel+"\n"+diag+"\n"+latestStats+"\n"+live.getText()+"\n"+String.join("\n",events),false)),4);
            LinearLayout logs=section(Lang.t("События сеанса","Session events"));
            logEvents=label(String.join("\n",events),12,MUTED);
            logEvents.setTextIsSelectable(true);add(logs,logEvents,4);
            add(logs,button(Lang.t("Очистить счётчики и события","Clear counters and events"),TEXT,()->{events.clear();replies=errors=0;render();}),4);
        }else{
            LinearLayout c=section(Lang.t("Обновление по Wi-Fi","Wi-Fi update"));
            info=label(Lang.t("Плата ","Board ")+board+"  ·  "+host+"\n"+layoutInfo(),14,ACCENT);add(c,info,2);
            add(c,label(Lang.t("Подключитесь к Wi-Fi платы. Если PIN ещё не задан, один раз запустите Set-PIN.bat через USB. Введите PIN в разделе «Связь».","Join board Wi-Fi. Set a PIN once over USB with Set-PIN.bat, then enter it under Connection."),13,MUTED),6);
            add(c,button(Lang.t("Встроенная прошивка 5.0.0","Bundled firmware 5.0.0"),ACCENT,()->loadImage(null)),10);
            add(c,button(Lang.t("Выбрать свой файл .bin","Choose .bin file"),TEXT,()->{
                if(!busy&&!reading)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),310);
            }),5);
            bar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);bar.setProgress(progress);bar.setProgressTintList(ColorStateList.valueOf(ACCENT));add(c,bar,10);
            result=label(otaStatus,14,TEXT);result.setTextIsSelectable(true);add(c,result,8);
            add(c,button(Lang.t("Установить на ESP32-S3","Install on ESP32-S3"),ACCENT,this::confirmImage),8);
            add(c,label(Lang.t("Подходит только образ приложения до 1600 КиБ с SHA-256. Проверка целостности не устанавливает автора файла. Не загружайте чужие сборки, если не доверяете источнику.","Only ESP32-S3 application images that fit the OTA partition are supported."),13,MUTED),8);
            add(c,label(Lang.t("Во время отправки оставьте приложение открытым и не выключайте питание платы. После перезапуска при необходимости снова выберите сеть ESP32.","Keep the app open and power connected during upload."),13,MUTED),7);
        }
    }
    private int pings;
    private long totalPing,worst;
    private final ArrayDeque<String> events=new ArrayDeque<>();
    private TextView logEvents;
    private void event(String line){
        if(events.size()>=80)events.removeFirst();
        events.addLast(android.text.format.DateFormat.format("HH:mm:ss",System.currentTimeMillis())+"  "+line);
        if(logEvents!=null)logEvents.setText(String.join("\n",events));
    }
    private void counts(){
        if(live!=null)live.setText(Lang.t("Ответов ","Replies ")+replies+Lang.t("   ·   Ошибок ","   · Errors ")+errors+"   ·   "+channel);
    }
    private void statsExtra(JSONObject v,long ms){
        board=v.optString("fw","—");
        otaLimit=v.optInt("ota_kib",-1);
        diskStatus=v.has("disk")?v.optString("disk")+"  ·  "+(v.optInt("ejected")==1?Lang.t("извлечён","ejected"):v.optLong("blocks")==0?Lang.t("носитель недоступен","drive unavailable"):(v.optLong("blocks")/2)+Lang.t(" КиБ"," KiB"))+Lang.t("  ·  ошибок ","  · errors ")+v.optInt("io_errors"):Lang.t("Для сведений о диске нужна прошивка 3.2","Connect to view drive information");
        diskStatus+="\n"+layoutInfo();
        if(storageState!=null)storageState.setText(diskStatus);
        monitor.record(v,ms,host+"/"+channel);
        String image=v.optString("image","");
        diag=Lang.t("Прошивка ","Firmware ")+board+Lang.t("   ·   Раздел ","   · Partition ")+v.optString("slot","—")+"\nUSB "+(v.optBoolean("usb")?Lang.t("подключён","connected"):Lang.t("отключён","offline"))+"   ·   RTT "+ms+Lang.t(" мс\nОтчётов мыши "," ms\nMouse reports ")+v.optString("hid_sent","—")+Lang.t("   ·   Ошибок ","   · Errors ")+v.optString("hid_err","—")+Lang.t("\nМинимум памяти ","\nMinimum heap ")+v.optString("min_heap","—")+Lang.t(" Б\nКод перезапуска "," B\nReset code ")+v.optString("reset","—")+"   ·   PIN "+(v.has("pin_set")?(v.optInt("pin_set")==1?Lang.t("включён","on"):Lang.t("выключен","off")):"—")+Lang.t("\nSHA образа ","\nImage SHA ")+(image.isEmpty()?"—":image);
        diag+="\n"+Lang.t("Движок / протокол: ","Engine / protocol: ")+v.optString("engine","—")+" / "+v.optString("protocol","—");
        if(debug!=null)debug.setText(diag);
        if(info!=null)info.setText(Lang.t("Плата ","Board ")+board+"  ·  "+host+"\n"+layoutInfo());
        String pending=prefs.getString("verify:"+host,"");
        if(!busy&&!pending.isEmpty()&&channel.equals("wifi")){
            if(pending.equals(image)){
                ota(Lang.t("Плата загрузила выбранный образ · версия ","Selected image booted · version ")+board,100);
                prefs.edit().remove("verify:"+host).apply();
            }else if(!image.isEmpty()){
                ota(Lang.t("Запущен другой образ. Версия ","Different image running. Version ")+board+Lang.t(". Проверьте раздел в отладке.",". Check partition under Debug."),0);
                prefs.edit().remove("verify:"+host).apply();
            }else if(selectedImage==null){
                ota(Lang.t("Плата на связи · ","Board online · ")+board+Lang.t(". Эта версия не сообщает SHA образа; запись не подтверждена.",". Image SHA unavailable; update not verified."),0);
                prefs.edit().remove("verify:"+host).apply();
            }
        }
    }
    private void export(String text,boolean csv){
        exportData=text;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(csv?"text/csv":"text/plain").putExtra(Intent.EXTRA_TITLE,"Pult-"+System.currentTimeMillis()+(csv?".csv":".txt")),311);
    }
    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(request==320){
            if(code==RESULT_OK&&data!=null){
                startForegroundService(new Intent(this,ScreenService.class).putExtra("ip",castIP).putExtra("grant",data).putExtra("hd",prefs.getBoolean("hd",false)));
            }else notice(Lang.t("Эфир отменён","Sharing cancelled"),false);
            return;
        }
        if(code!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if (request == EXPORT_DECK || request == IMPORT_DECK) {
            deckFile(uri,request == EXPORT_DECK);
            return;
        }
        if (request >= PANEL_EXPORT && request < PANEL_IMPORT + 3) {
            boolean export = request < PANEL_IMPORT;
            panelFile(request - (export ? PANEL_EXPORT : PANEL_IMPORT), export, uri);
            return;
        }
        if(request==401||request==402){settingsFile(request,uri);return;}
        if(request==310)loadImage(uri);
        if(request==311 && exportData!=null){
            String copy=exportData;
            new Thread(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    out.write(copy.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    transfer.post(()->notice(Lang.t("Файл сохранён","File saved"),false));
                }catch(Exception e){transfer.post(()->notice(Lang.t("Ошибка сохранения","Save failed"),true));}
            }).start();
        }
    }
    private void ota(String text,int n){
        otaStatus=text;progress=n;
        if(result!=null)result.setText(text);
        if(bar!=null)bar.setProgress(n);
    }
    private void loadImage(android.net.Uri uri){
        if(busy||reading)return;
        reading=true;selectedImage=null;ota(Lang.t("Проверяю образ…","Checking image…"),0);
        new Thread(()->{
            try{
                String name=Lang.t("Пульт 5.0.0 · встроенный","Pult 5.0.0 · bundled");
                if(uri!=null){
                    name=Lang.t("Файл с телефона","Local file");
                    try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
                        if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
                    }
                }
                Firmware file=new Firmware(uri==null?getAssets().open("esp32_hid.ino.bin"):getContentResolver().openInputStream(uri));
                String title=name;
                transfer.post(()->{
                    reading=false;selectedName=title;selectedImage=file;
                    ota(title+"\n"+file.bytes.length+Lang.t(" Б · ESP32-S3\nSHA-256 файла\n"," B · ESP32-S3\nFile SHA-256\n")+file.hash,0);
                });
            }catch(Exception e){transfer.post(()->{reading=false;ota(Lang.t("Файл отклонён · ","File rejected · ")+e.getMessage(),0);});}
        }).start();
    }
    private void confirmImage(){
        if(busy||reading)return;
        if(otaLimit<0){notice(Lang.t("Сначала получите сведения о разметке платы","Read the board partition information first"),true);return;}
        if(otaLimit==0){notice(Lang.t("STORAGE обновляется только по USB","STORAGE requires USB update"),true);return;}
        if(otaLimit>0 && selectedImage!=null && selectedImage.bytes.length>otaLimit*1024){notice(Lang.t("Файл больше раздела OTA","Image exceeds OTA partition"),true);return;}
        if(ScreenService.running){notice(Lang.t("Остановите эфир перед обновлением","Stop sharing before update"),true);return;}
        if(selectedImage==null){notice(Lang.t("Сначала выберите прошивку","Select firmware first"),true);return;}
        if(!ready||!(link instanceof WifiLink)||((WifiLink)link).network==null){notice(Lang.t("Нужно подключение к плате по Wi-Fi","Connect via board Wi-Fi"),true);return;}
        if(!pin.matches("[0-9]{8}")||!((WifiLink)link).authorized){
            notice(Lang.t("Установите PIN через USB и подключитесь с ним в разделе Связь","Set PIN via USB and reconnect"),true);return;
        }
        Firmware file=selectedImage;
        WifiLink connection=(WifiLink)link;
        new AlertDialog.Builder(this).setTitle(Lang.t("Обновить ","Update ")+host+"?")
            .setMessage(selectedName+Lang.t("\nТекущая версия ","\nCurrent version ")+board+Lang.t("\n\nСначала безопасно извлеките USB-диск. Зажмите BOOT перед нажатием «Отправить». Отпустите при появлении прогресса. Не нажимайте RESET. Своя прошивка может отключить пульт и OTA.","\n\nSafely eject the USB drive first. Hold BOOT before tapping Send. Release when progress starts. Do not press RESET. Custom firmware may disable remote control and OTA."))
            .setNegativeButton(Lang.t("Отмена","Cancel"),null).setPositiveButton(Lang.t("Отправить","Send"),(d,w)->{
                if(link==connection && ready&&!busy)flash(file,connection.network);
                else notice(Lang.t("Соединение изменилось","Connection changed"),true);
            }).show();
    }
    private void flash(Firmware file,android.net.Network net){
        busy=true;
        String target=host,secret=pin;
        disconnect();updateStatus(Lang.t("Идёт обновление","Update in progress"),false);
        ota(Lang.t("Проверяю OTA · держите BOOT","Checking OTA · hold BOOT"),0);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        android.app.ProgressDialog dialog=new android.app.ProgressDialog(this);
        dialog.setTitle(Lang.t("Запись прошивки","Writing firmware"));dialog.setMessage(Lang.t("Держите BOOT до начала передачи","Hold BOOT until transfer starts"));
        dialog.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        dialog.setCancelable(false);dialog.show();
        new Thread(()->{
            String message;boolean ok=false;
            try{
                java.net.URL endpoint=new java.net.URL("http",target,80,"/ota");
                file.upload(()->(java.net.HttpURLConnection)net.openConnection(endpoint,java.net.Proxy.NO_PROXY),secret,n->transfer.post(()->{
                    String line=n==100?Lang.t("Ожидаю подтверждения платы","Waiting for confirmation"):Lang.t("Передача · ","Transfer · ")+n+" %";
                    dialog.setMessage(n>0?Lang.t("Отпустите BOOT. Не отключайте питание.","Release BOOT. Keep power connected."):Lang.t("Держите BOOT","Hold BOOT"));
                    dialog.setProgress(n);ota(line,n);
                }));
                ok=true;message=Lang.t("Запись подтверждена. Жду перезапуска и проверки образа…","Write confirmed. Waiting for restart and verification.");
                prefs.edit().putString("verify:"+target,file.image).commit();
            }catch(Exception e){message=Lang.t("Запись не подтверждена · ","Write unconfirmed · ")+e.getMessage()+Lang.t(". Проверьте версию перед повтором.",". Check version before retrying.");}
            boolean success=ok;String done=message;
            transfer.post(()->{
                busy=false;if(isDestroyed())return;
                dialog.dismiss();getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                ota(done,success?100:0);event(done);
                if(success)selectedImage=null;
                if(active)ui.postDelayed(()->{if(active&&desired&&!busy)connect("wifi");},success?4500:1800);
            });
        },"Pult-OTA").start();
    }

    private boolean checking;
    private static final String REPO="fanxcz/pultesp32s3";
    private void checkUpdate(boolean manual){
        if(checking || (!manual && (!prefs.getBoolean("autoUpdate",true) ||
            System.currentTimeMillis()-prefs.getLong("checkedAt",0)<86400000L)))return;
        android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
        if(!manual && (caps==null || !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)))return;
        checking=true;
        new Thread(()->{
            javax.net.ssl.HttpsURLConnection c=null;
            int code=0;
            try{
                c=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://raw.githubusercontent.com/"+REPO+"/main/updates.json").openConnection();
                c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);
                try(java.io.InputStream in=c.getInputStream()){
                    byte[] data=new byte[4096];int n=0,r;
                    while(n<data.length && (r=in.read(data,n,data.length-n))>0)n+=r;
                    if(n<data.length){
                        org.json.JSONObject info=new org.json.JSONObject(new String(data,0,n,"UTF-8"));
                        code=info.optString("channel","stable").equals("stable")?info.getInt("versionCode"):installedVersion();
                    }
                }
            }catch(Exception ignored){}finally{if(c!=null)c.disconnect();}
            final int remote=code;
            runOnUiThread(()->{
                checking=false;
                if(!active||isDestroyed()||isFinishing())return;
                if(remote>0)prefs.edit().putLong("checkedAt",System.currentTimeMillis()).apply();
                if(remote>installedVersion()){
                    new android.app.AlertDialog.Builder(this).setTitle(Lang.t("Есть обновление Пульта","Pult update available"))
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton("GitHub",(d,w)->{
                            try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/"+REPO+"#readme")));}
                            catch(android.content.ActivityNotFoundException e){notice(Lang.t("Нет браузера","No browser"),true);}
                        }).show();
                }else if(manual)android.widget.Toast.makeText(this,remote>0?Lang.t("Установлена последняя версия","Up to date"):Lang.t("GitHub недоступен. Проверьте интернет","Cannot reach GitHub. Check internet access"),1).show();
            });
        },"update-check").start();
    }
    private int installedVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionCode;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){return Integer.MAX_VALUE;}
    }
    private void guide(int step){
        String[] titles={Lang.t("Подключите плату","Plug in the board"),Lang.t("Подключите телефон","Connect your phone"),Lang.t("Проверьте управление","Test the controls")};
        String[] hints={Lang.t("Подключите ESP32-S3 к ПК USB-кабелем передачи данных без BOOT. Для передачи файлов нужна прошивка 5.0.0.","Use a USB data cable to connect the ESP32-S3 to your PC without holding BOOT. For file transfer, install firmware 5.0.0."),
            Lang.t("Выберите сеть ESP32-HID-AP и останьтесь в сети без интернета. Заводской пароль 12345678. Смените его после подключения.","Join ESP32-HID-AP and stay connected without internet. The default password is 12345678. Change it after setup."),
            Lang.t("Откройте поиск и подтвердите адрес платы. Если включён PIN, введите его в разделе связи. Проведите пальцем по трекпаду.","Find the board and confirm its address. If a PIN is enabled, enter it under Connection. Swipe on the trackpad.")};
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle((step+1)+" / 3    "+titles[step]).setMessage(hints[step])
            .setNegativeButton(Lang.t("Закрыть","Close"),null)
            .setPositiveButton(step==2?Lang.t("Найти плату","Find board"):Lang.t("Далее →","Next →"),(d,w)->{
                if(step<2)guide(step+1);else{panel=0;select(3);discover();}
            });
        if(step==1)b.setNeutralButton("Wi-Fi",(d,w)->{guide(2);startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));});
        if(step==2)b.setNeutralButton(Lang.t("Трекпад","Trackpad"),(d,w)->select(0));
        b.show();
    }

    private boolean searching;
    private void discover(){
        if(searching||busy)return;
        searching=true;
        notice(Lang.t("Ищу сигнал платы · 5 с","Listening for board · 5 s"),false);
        new Thread(()->{
            String found=null;
            try(java.net.DatagramSocket sock=new java.net.DatagramSocket(8767)){
                sock.setSoTimeout(550);
                long until=SystemClock.elapsedRealtime()+5000;
                while(SystemClock.elapsedRealtime()<until){
                    java.net.DatagramPacket pkt=new java.net.DatagramPacket(new byte[512],512);
                    try{sock.receive(pkt);}catch(java.net.SocketTimeoutException timeout){continue;}
                    if(!LocalAddress.privateIp(pkt.getAddress())||!(pkt.getAddress() instanceof java.net.Inet4Address))continue;
                    try{
                        JSONObject j=new JSONObject(new String(pkt.getData(),0,pkt.getLength(),"UTF-8"));
                        if("esp32-hid".equals(j.optString("type"))&&"ESP32-S3".equals(j.optString("name"))&&
                           pkt.getAddress().getHostAddress().equals(j.optString("ip"))&&j.optInt("port")==DEFAULT_PORT){
                            found=j.getString("ip");break;
                        }
                    }catch(JSONException ignore){}
                }
            }catch(java.io.IOException ignore){}
            String ip=found;
            runOnUiThread(()->{
                searching=false;
                if(!active||isFinishing()||isDestroyed()||busy)return;
                if(ip==null){notice(Lang.t("Сигнал не найден. Проверьте Wi-Fi или введите адрес вручную.","No beacon. Check Wi-Fi or enter the address manually."),true);return;}
                new AlertDialog.Builder(this).setTitle("ESP32-S3 · "+ip).setMessage(Lang.t("Проверьте сеть и адрес своей платы.","Check your network and board address."))
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton("Wi-Fi",(d,w)->{
                        pin="";
                        choose("wifi",input("",ip,1),input("",""+DEFAULT_PORT,2));
                    }).show();
            });
        },"board-discovery").start();
    }

    private void settingsFile(int request,android.net.Uri uri){
        new Thread(()->{
            try{
                if(request==401){
                    try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        PreferencesFile.save(prefs.getAll(),out);
                    }
                    runOnUiThread(()->notice(Lang.t("Файл сохранён","File saved"),false));return;
                }
                java.util.Map<String,Object> values;
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){values=PreferencesFile.read(in);}
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()||busy)return;
                    new AlertDialog.Builder(this).setTitle(Lang.t("Применить настройки из файла?","Apply settings from file?"))
                        .setMessage(Lang.t("Число настроек","Settings count")+" · "+values.size())
                        .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                            SharedPreferences.Editor ed=prefs.edit();
                            for(String key:(PreferencesFile.FLAGS+" speed tone").split(" "))ed.remove(key);
                            for(String k:values.keySet()){
                                Object v=values.get(k);
                                if(v instanceof Boolean)ed.putBoolean(k,(Boolean)v);else ed.putInt(k,(Integer)v);
                            }
                            ed.apply();recreate();
                        }).show();
                });
            }catch(Exception e){runOnUiThread(()->notice(Lang.t("Ошибка файла настроек","Settings file error"),true));}
        },"settings-file").start();
    }
    private void templates(int n){
        String[] titles={Lang.t("Слайды","Slides"),Lang.t("Браузер","Browser"),Lang.t("Редактор","Editor")};
        String[][] keys={{"F5","SHIFT+F5","LEFT","RIGHT","HOME","END","B","ESC"},{"CTRL+T","CTRL+W","ALT+LEFT","ALT+RIGHT","CTRL+L","CTRL+F","CTRL+TAB","F5"},{"CTRL+C","CTRL+V","CTRL+Z","CTRL+Y","CTRL+A","CTRL+F","CTRL+S","CTRL+P"}};
        new AlertDialog.Builder(this).setTitle(Lang.t("Шаблон панели","Panel template")).setItems(titles,(d,i)->
            new AlertDialog.Builder(this).setTitle(titles[i]).setMessage(Lang.t("Заменить 8 кнопок на этом листе?","Replace all 8 buttons on this page?"))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(a,b)->{
                    SharedPreferences.Editor ed=prefs.edit();
                    for(int j=0;j<8;j++){
                        int k=n*8+j;
                        ed.putString("tile"+k,keys[i][j]).putString("act"+k,"press "+keys[i][j]).putString("size"+k,"64");
                    }
                    ed.apply();selected=-1;render();
                }).show()).show();
    }
    private void device() {
        toolsPanel();if(panel!=0)return;
        LinearLayout quick=section(Lang.t("Быстрый старт","Quick start"));
        add(quick,button(Lang.t("Найти плату","Find board"),ACCENT,this::discover),3);
        add(quick,button(Lang.t("Обучение","Walkthrough"),TEXT,()->guide(0)),4);
        LinearLayout updates=section("Pult 6 · GitHub");
        add(updates,button(Lang.t("Проверить обновления","Check for updates"),ACCENT,()->checkUpdate(true)),3);
        setting(updates,Lang.t("Проверять раз в день","Check daily"),"autoUpdate",true,v->{});
        LinearLayout files=section(Lang.t("Копия настроек","Settings backup"));
        add(files,label(Lang.t("Оформление, жесты и геймпад. Без PIN, адресов, панелей и макросов.","Appearance, gestures and gamepad. Excludes PIN, addresses, panels and macros."),13,MUTED),4);
        LinearLayout tools=row();
        weighted(tools,button(Lang.t("Экспорт","Export"),TEXT,()->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE,"Pult-settings.txt"),401)));
        weighted(tools,button(Lang.t("Импорт","Import"),TEXT,()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain"),402)));
        add(files,tools,4);
        LinearLayout theme=section(Lang.t("Оформление","Appearance"));
        LinearLayout colors=row();
        String[] tones={Lang.t("Мята","Mint"),Lang.t("Небо","Sky"),Lang.t("Персик","Peach"),Lang.t("Система","System")};
        for(int i=0;i<(Build.VERSION.SDK_INT>=31?4:3);i++){
            int t=i;weighted(colors,button(tones[i],ACCENT,()->{prefs.edit().putInt("tone",t).apply();recreate();}));
        }add(theme,colors,4);
        setting(theme,"AMOLED","black",false,v->recreate());
        LinearLayout security=section(Lang.t("Доступ по Wi-Fi","Wi-Fi access"));
        EditText code=input(Lang.t("PIN из 8 цифр, если задан","8-digit PIN if configured"),pin,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        add(security,code,4);
        add(security,button(Lang.t("Применить PIN и подключиться","Apply PIN and connect"),ACCENT,()->{
            String entered=code.getText().toString().trim();
            if(!entered.isEmpty()&&!entered.matches("[0-9]{8}")){notice(Lang.t("PIN состоит из восьми цифр","Enter eight digits"),true);return;}
            pin=entered;desired=true;mode="wifi";prefs.edit().putString("mode",mode).apply();connect("wifi");
        }),4);
        add(security,label(Lang.t("PIN задаётся через Set-PIN.bat и хранится в приложении до закрытия приложения или смены темы. Веб-пульт и OTA доступны по адресу http://","Set a PIN with Set-PIN.bat. Re-enter it after closing the app or changing themes. Web remote and OTA at http://")+host+"/",13,MUTED),6);
        LinearLayout connection = section(Lang.t("Подключение","Connection"));
        add(connection, label(Lang.t("Wi-Fi: подключите телефон к ESP32-HID-AP в настройках. Заводской пароль — 12345678. Если Android спросит, оставаться ли в сети без интернета, выберите «Да».","Join ESP32-HID-AP in Wi-Fi settings. Default password 12345678. Stay connected without internet."), 13, MUTED), 0);
        add(connection, button(Lang.t("Открыть настройки Wi-Fi","Wi-Fi settings"), TEXT,
                () -> startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS))), 7);
        EditText address = input(Lang.t("Адрес платы","Board address"), host, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText portField = input(Lang.t("Порт","Port"), "" + port, InputType.TYPE_CLASS_NUMBER);
        address.setContentDescription(Lang.t("Адрес платы","Board address"));
        portField.setContentDescription(Lang.t("Порт WebSocket","WebSocket port"));
        LinearLayout endpoints = row();
        endpoints.addView(address, new LinearLayout.LayoutParams(0, -2, 2.5f));
        endpoints.addView(portField, new LinearLayout.LayoutParams(0, -2, 1));
        add(connection, endpoints, 8);
        add(connection, button(Lang.t("Подставить адрес по умолчанию","Default address"), TEXT, () -> {
            address.setText(DEFAULT_HOST);
            portField.setText(String.valueOf(DEFAULT_PORT));
        }), 5);
        LinearLayout modes = row();
        weighted(modes, button(Lang.t("Авто","Auto"), mode.equals("auto") ? ACCENT : TEXT,
                () -> choose("auto", address, portField)));
        weighted(modes, button("Wi-Fi", mode.equals("wifi") ? ACCENT : TEXT,
                () -> choose("wifi", address, portField)));
        weighted(modes, button("Bluetooth", mode.equals("ble") ? ACCENT : TEXT,
                () -> choose("ble", address, portField)));
        add(connection, modes, 5);
        if (prefs.contains("bleBoard")) {
            add(connection, button(Lang.t("Выбрать другую плату BLE","Choose another BLE board"),TEXT,()->{
                prefs.edit().remove("bleBoard").apply();
                choose("ble",address,portField);
            }),4);
        }
        add(connection, button(Lang.t("Отключить","Disconnect"), TEXT, () -> {
            desired = false;
            disconnect();
            updateStatus(Lang.t("Отключено","Disconnected"), false);
        }), 5);
        add(connection, label(Lang.t("В режиме «Авто» приложение пробует Bluetooth после ошибки Wi-Fi, если разрешение уже выдано.","Auto tries Bluetooth if Wi-Fi fails and Bluetooth permission has already been granted."), 13, MUTED), 8);

        LinearLayout profiles = section(Lang.t("Профили","Profiles"));
        SharedPreferences store = getSharedPreferences("profiles", MODE_PRIVATE);
        for (int i = 0; i < 8; i++) {
            String key = "p" + i;
            String raw = store.getString(key, "");
            if (raw.isEmpty()) continue;
            String[] parts = raw.split("=", 3);
            String name = parts.length >= 2 ? parts[0] : Lang.t("Плата","Board");
            String ip = parts.length >= 2 ? parts[1] : parts[0];
            String storedPort = parts.length >= 3 ? parts[2] : "" + DEFAULT_PORT;
            Button saved = button(name + " · " + ip, TEXT, () -> {
                address.setText(ip);
                portField.setText(storedPort);
                choose("wifi", address, portField);
            });
            saved.setOnLongClickListener(v -> confirmDelete(Lang.t("Удалить профиль?","Delete profile?"), () -> {
                store.edit().remove(key).apply();
                render();
            }));
            add(profiles, saved, 4);
        }
        add(profiles, button(Lang.t("Сохранить адрес как профиль","Save address as profile"), TEXT, () -> {
            String ip = address.getText().toString().trim();
            int number = parsePort(portField.getText().toString());
            if (!validAddress(ip) || number < 1) {
                notice(Lang.t("Проверьте адрес и порт платы","Check board address and port"), true);
                return;
            }
            int slot = 0;
            while (slot < 8 && store.contains("p" + slot)) slot++;
            if (slot == 8) {
                notice(Lang.t("Все слоты заняты. Удерживайте профиль для удаления.","All slots full. Hold a profile to delete it."), true);
                return;
            }
            String key = "p" + slot;
            EditText name = input(Lang.t("Название профиля","Profile name"), ip, InputType.TYPE_CLASS_TEXT);
            new AlertDialog.Builder(this).setTitle(Lang.t("Сохранить профиль","Save profile")).setView(name)
                    .setPositiveButton(Lang.t("Сохранить","Save"), (dialog, which) -> {
                        String value = name.getText().toString().trim().replace('=', ' ');
                        store.edit().putString(key, value + "=" + ip + "=" + number).apply();
                        render();
                    }).setNegativeButton(Lang.t("Отмена","Cancel"), null).show();
        }), 5);

        LinearLayout telemetryCard = section(Lang.t("Показатели платы","Board metrics"));
        statsView = label(latestStats, 14, TEXT);
        telemetryCard.addView(statsView);
        keys(telemetryCard, new String[]{Lang.t("Обновить","Refresh"), Lang.t("Проверить связь","Test connection")}, new String[]{"stats", "ping"});

        LinearLayout test = section(Lang.t("Проверка мыши","Mouse test"));
        add(test, label(Lang.t("Стрелки по очереди проверяют горизонталь и вертикаль на ПК.","Use arrows to check horizontal and vertical movement."), 13, MUTED), 0);
        keys(test, new String[]{"←", "↑", "↓", "→"},
                new String[]{"move -40 0", "move 0 -40", "move 0 40", "move 40 0"});
        keys(test, new String[]{Lang.t("Левый клик","Left click"), Lang.t("Правый клик","Right click"), Lang.t("Колесо","Wheel")},
                new String[]{"click l", "click r", "scroll 3"});
        add(test, button(Lang.t("Проверить USB-отчёты","Check USB reports"), TEXT, () -> run("mouse_diag")), 6);

        LinearLayout console = section(Lang.t("Команды и журнал","Commands and log"));
        EditText line = input(Lang.t("Например: status","Example · status"), "", InputType.TYPE_CLASS_TEXT);
        line.setSingleLine(true);
        console.addView(line);
        add(console, button(Lang.t("Выполнить","Run"), ACCENT, () -> run(line.getText().toString())), 5);
        journalView = label(journalText(), 12, MUTED);
        journalView.setTypeface(Typeface.MONOSPACE);
        journalView.setTextIsSelectable(true);
        add(console, journalView, 8);
        LinearLayout logActions = row();
        weighted(logActions, button(Lang.t("Копировать","Copy"), TEXT, () -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("ESP32", journalText()));
        }));
        weighted(logActions, button(Lang.t("Очистить","Clear"), TEXT, () -> {
            journal.clear();
            journalView.setText(journalText());
        }));
        add(console, logActions, 5);
    }

    private void choose(String selected, EditText address, EditText portField) {
        String ip = address.getText().toString().trim();
        int number = parsePort(portField.getText().toString());
        if (!selected.equals("ble") && (!validAddress(ip) || number < 1)) {
            notice(Lang.t("Укажите IPv4 или имя платы и порт от 1 до 65535","Enter IPv4 or hostname and port 1–65535"), true);
            return;
        }
        if (!selected.equals("ble")) {
            if(!host.equals(ip)||port!=number){pin="";board="—";diag="";monitor.clear();}
            host = ip;
            port = number;
        }
        mode = selected;
        desired = true;
        prefs.edit().putString("mode", mode).putString("host", host).putInt("port", port).apply();
        render();
        if (mode.equals("ble") && !bleAllowed()) {
            disconnect();
            updateStatus(Lang.t("Разрешите поиск Bluetooth-устройств","Allow Bluetooth discovery"), false);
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

    private boolean bluetoothEnabled() {
        android.bluetooth.BluetoothManager manager = getSystemService(android.bluetooth.BluetoothManager.class);
        return manager != null && manager.getAdapter() != null && manager.getAdapter().isEnabled();
    }

    private boolean bleAllowed() {
        for (String permission : blePermissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if(code==93){requestScreen();return;}
        if (code != 41 || !mode.equals("ble")) return;
        if (bleAllowed()) {
            if (active && desired) connect("ble");
        } else {
            desired = false;
            updateStatus(Lang.t("Bluetooth · доступ запрещён","Bluetooth access denied"), false);
            notice(Lang.t("Управление разрешениями доступно в настройках Android.","Manage permissions in Android settings"), true);
        }
    }

    private void connect(String type) {
        disconnect();
        if (!active || !desired || busy) return;
        channel = type;
        updateStatus(type.equals("ble") ? Lang.t("Bluetooth · подключение","Bluetooth · connecting") : Lang.t("Wi-Fi · подключение","Wi-Fi · connecting"), false);
        if (type.equals("ble") && !bleAllowed()) {
            updateStatus(Lang.t("Bluetooth · откройте «Плата» и разрешите поиск","Allow Bluetooth under Board"), false);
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
                        setStats(Lang.t("Связь прервана. Последние ответы доступны в журнале.","Disconnected. Recent replies are in the log."));
                        if (message.contains(Lang.t("прошивка","firmware")) || message.contains("PIN")) return;
                        if (mode.equals("auto") && type.equals("wifi") && bleAllowed()) {
                            ui.postDelayed(() -> {
                                if (session == generation) connect("ble");
                            }, 850);
                        } else if (desired && (!type.equals("ble") || bluetoothEnabled())) {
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
        link = type.equals("ble") ? new BleLink(this, prefs, listener)
                : new WifiLink(getSystemService(ConnectivityManager.class), host, port, listener);
        if(link instanceof WifiLink)((WifiLink)link).pin=pin;
        link.start();
    }

    private void scheduleStats() {
        ui.removeCallbacks(telemetry);
        if (ready && active && !(tab==3 && panel==1 && monitor.paused))
            ui.postDelayed(telemetry,tab==3 && panel==1 ? interval*1000 : tab==3 && panel==2 ? 3000 : 15000);
    }

    private void disconnect() {
        cancelText();
        generation++;
        ready = false;
        ui.removeCallbacksAndMessages(null);
        if (link != null) link.close();
        link = null;
    }

    private void updateStatus(String detail, boolean available) {
        if(!available){
            cancelText();pings=0;padAccepted=0;ui.removeCallbacksAndMessages(padTest);ui.removeCallbacks(repeatGame);
            axes=new int[4];buttons=0;previousCombo="";
        }
        if(padAck!=null)padAck.setText(available?Lang.t("Плата подключена","Board connected"):Lang.t("Нет связи с платой","Board offline"));
        event(available?Lang.t("Подключено · ","Connected · ")+channel:Lang.t("Нет связи · ","Offline · ")+channel);
        if(!available)otaLimit=-1;
        phase = detail;
        ready = available;
        if (!available) {
            leftHeld = holdPending = false;
            updateHoldButton();
        }
        status.setText(available ? Lang.t("●  Плата на связи","●  Board online") : Lang.t("○  Плата не подключена","○  Board offline"));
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
        if(command.name.equals("panic"))cancelText();
        if (!ready || link == null) {
            if (report || (command.isMotion() && !motionHint)) {
                motionHint = command.isMotion();
                notice(Lang.t("Подключите ESP32 в разделе «Плата».","Connect ESP32 under Board."), true);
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
        if (leftHeld && command.name.equals("move")) {
            ui.removeCallbacks(clearHold);
            ui.postDelayed(clearHold, 12000);
        }
        if (report && !command.isMotion()) {
            appendJournal("› " + command.name + " · " + command.args.length + Lang.t(" арг."," args"));
            if (recording != null && isRecordable(command) && recording.length() < 100) {
                long time = SystemClock.uptimeMillis();
                long delay = lastRecorded == 0 ? 0 : Math.min(time - lastRecorded, 2000);
                lastRecorded = time;
                try {
                    recording.put(command.json(0).put("delay", delay));
                    if (recording.length() == 100) notice(Lang.t("Достигнут предел записи · 100 шагов","Recording limit · 100 steps"), false);
                } catch (JSONException ignored) { }
            }
        }
        return true;
    }

    private static boolean isRecordable(Command command) {
        switch (command.name) {
            case "stats": case "status": case "ping": case "help": case "panic": case "mouse_diag":
                return false;
            default: return true;
        }
    }

    private void onReply(Command command, String raw, long duration) {
        String reply = raw.trim();
        replies++;
        if(command==textPending){
            ui.removeCallbacks(textTimeout);
            textPending=null;
            boolean ok=command.name.equals("layout")?reply.equals("layout="+command.args[0]):reply.equals("ok");
            if(!ok){cancelText();notice(Lang.t("Печать остановлена","Typing stopped")+" · "+reply,true);return;}
            if(textQueue.isEmpty()){notice(Lang.t("Плата приняла текст","Text accepted"),false);return;}
            ui.postDelayed(textStep,command.name.equals("press")&&command.args[0].startsWith("F")?350:12);
            return;
        }
        if(reply.startsWith("err")||reply.startsWith("usage")||reply.startsWith("unknown")||reply.isEmpty()){
            errors++;event(command.name+Lang.t(" · ошибка ответа · "," · reply error · ")+duration+Lang.t(" мс"," ms"));
        }
        if(!command.isMotion()||replies%20==0)counts();
        if(command.name.equals("ping")&&pings>0){
            totalPing+=duration;worst=Math.max(worst,duration);
            if(--pings>0)send(new Command("ping"),false);
            else event(Lang.t("10 запросов · среднее ","10 requests · mean ")+totalPing/10.0+Lang.t(" мс · максимум "," ms · max ")+worst+Lang.t(" мс"," ms"));
            return;
        }
        if(command.name.equals("mouse_diag") && reply.startsWith("USB="))event(reply);
        if(SystemClock.uptimeMillis()-lastRtt>500){
            lastRtt=SystemClock.uptimeMillis();statusDetail.setText(phase+"  ·  RTT "+duration+Lang.t(" мс"," ms"));
        }
        if(command.name.equals("game")||(padAck!=null&&keyboardPad&&command.name.equals("press"))){
            if(reply.equals("ok"))padAccepted++;
            if(padAck!=null)padAck.setText(reply.equals("ok")?Lang.t("Ответов OK: ","OK replies ")+padAccepted+"  ·  "+duration+Lang.t(" мс"," ms"):Lang.t("Ошибка платы · ","Board error · ")+reply);
            if(!reply.equals("ok"))notice(Lang.t("Геймпад · ","Gamepad · ")+reply,true);
            return;
        }
        if(command.name.equals("pan")){
            if(!reply.equals("ok")&&!feedback.isShown())notice(Lang.t("Нужна прошивка 3.0 и USB · ","Requires firmware 3.0 and USB · ")+reply,true);
            return;
        }
        if (reply.equals("err: usb host") || reply.equals("err: usb mouse report")) {
            if (holdPending && (command.name.equals("down") || command.name.equals("up"))) clearHold.run();
            if (!command.isMotion() || !feedback.isShown()) {
                notice(reply.equals("err: usb host")
                        ? Lang.t("Плата не видит USB-подключение к ПК.","Board cannot detect USB host.")
                        : Lang.t("ПК не подтвердил USB-отчёт мыши. Проверьте «Плата → Проверить USB-отчёты».","No USB mouse acknowledgement. Check the cable."), true);
            }
            return;
        }
        if (command.isMotion()) {
            if (reply.startsWith("err") || reply.startsWith("usage")) notice(reply, true);
            return;
        }
        if (command.name.equals("ping")) {
            statusDetail.setText(phase + "  ·  " + duration + Lang.t(" мс"," ms"));
            return;
        }
        if (command.name.equals("stats")) {
            try {
                JSONObject values = new JSONObject(reply);
                statsExtra(values,duration);
                long seconds = values.getLong("uptime_ms") / 1000;
                String temperature = values.optString("temp_c", "—");
                setStats(String.format(Locale.getDefault(),
                        Lang.t("Время работы   %d мин %02d с\nПамять   %s байт\nТемпература   %s °C\n","Uptime   %d min %02d s\nHeap   %s bytes\nTemperature   %s °C\n")
                        + Lang.t("Канал Wi-Fi   %s     RSSI   %s\nКлиенты   %s     Станции   %s\nIP платы   %s\nПрошивка   %s     USB   %s","Wi-Fi channel   %s     RSSI   %s\nClients   %s     Stations   %s\nBoard IP   %s\nFirmware   %s     USB   %s"),
                        seconds / 60, seconds % 60, values.optString("free_heap", "—"), temperature,
                        values.optString("channel", "—"), values.optString("rssi", "—"),
                        values.optString("clients", "—"), values.optString("stations", "—"), values.optString("ip", "—"), values.optString("fw", "—"),
                        values.has("usb") ? (values.optBoolean("usb") ? Lang.t("подключён","connected") : Lang.t("отключён","offline")) : "—")
                        +Lang.t("\nПакетов движения ","\nMotion packets ")+values.optString("frames","—")+Lang.t(" · пропуски "," · lost ")+values.optString("gaps","—"));
            } catch (JSONException error) {
                String hint = channel.equals("ble")
                        ? Lang.t("Ответ статистики неполный или не поддерживается. Проверьте через Wi-Fi.","Unsupported or incomplete statistics")
                        : Lang.t("Плата вернула некорректную статистику. См. журнал.","Invalid board statistics");
                setStats(hint);
                errors++;event(Lang.t("Неполная статистика · ","Incomplete statistics · ")+channel);appendJournal("‹ stats: " + reply);
            }
            return;
        }
        boolean ok = reply.equals("ok");
        if ((command.name.equals("down") || command.name.equals("up")) && command.args.length == 1
                && command.args[0].equalsIgnoreCase("l")) {
            holdPending = false;
            if (ok) {
                leftHeld = command.name.equals("down");
                ui.removeCallbacks(clearHold);
                if (leftHeld) ui.postDelayed(clearHold, 12000);
            }
            updateHoldButton();
        }
        if (command.name.equals("panic")) clearHold.run();
        boolean error = reply.isEmpty() || reply.startsWith("unknown") || reply.startsWith("usage") || reply.startsWith("err");
        appendJournal("‹ " + (reply.isEmpty() ? Lang.t("пустой ответ","Empty reply") : reply));
        if (error) notice(reply.isEmpty() ? Lang.t("Плата вернула пустой ответ","Board returned an empty reply") : reply, true);
        else if (!ok) notice(reply, false);
        else if (command.name.equals("type")) notice(Lang.t("Плата приняла текст","Text accepted"), false);
        else if (command.name.equals("panic")) notice(Lang.t("Плата отпустила клавиши и кнопки","Keys and buttons released"), false);
        else if (!command.name.equals("down") && !command.name.equals("up")) {
            notice(Lang.t("Плата подтвердила команду","Command acknowledged"), false);
        }
    }

    private final Runnable clearHold = () -> {
        leftHeld = holdPending = false;
        updateHoldButton();
    };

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
        return journal.isEmpty() ? Lang.t("Ответы платы появятся здесь.","Board replies appear here.") : String.join("\n", journal);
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
        new AlertDialog.Builder(this).setTitle(title).setPositiveButton(Lang.t("Удалить","Delete"), (dialog, which) -> remove.run())
                .setNegativeButton(Lang.t("Отмена","Cancel"), null).show();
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
        result.setBackground(shape(PANEL, 22, OUTLINE));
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
        button.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(5), dp(5), dp(5), dp(5));
        style(button, CONTROL, color);
        button.setOnClickListener(v -> {if(prefs.getBoolean("buzz",true))v.performHapticFeedback(3);action.run();});
        return button;
    }

    private void style(Button button, int background, int color) {
        button.setTextColor(color);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x447AB5B5), shape(background, 15, 0), null));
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
