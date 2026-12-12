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
    private int BG = 0xFF0D151D, PANEL = 0xFF15222E, CONTROL = 0xFF243646;
    private int TEXT = 0xFFE9F2FA, MUTED = 0xFFACBFCE, ACCENT = 0xFF83F3CA;
    private static final int ERROR = 0xFFFFB8AB, OUTLINE = 0xFF354D5D;
    private static final String DEFAULT_HOST = "192.168.4.1";
    private static final int DEFAULT_PORT = 8765;
    private static final String[] TABS = {"Пульт", "Ввод", "Макросы", "Плата", "Режимы"};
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
    private Button holdButton;
    private boolean leftHeld;
    private boolean holdPending;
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
        if(prefs.getBoolean("black",false)){BG=0xff000000;PANEL=0xff101010;CONTROL=0xff222222;}
        int theme=prefs.getInt("tone",0);
        if(theme==1)ACCENT=0xffa4caff;
        if(theme==2)ACCENT=0xffffc08e;
        if(theme==3 && Build.VERSION.SDK_INT>=31)ACCENT=getColor(android.R.color.system_accent1_200);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;transfer.removeCallbacks(streamTick);streamTick.run();
        if(busy)return;
        if (desired) connect(mode.equals("ble") ? "ble" : "wifi");
        else updateStatus("Отключено", false);
    }

    @Override protected void onStop() {
        stopModes();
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
        TextView title = label("Пульт  3.4", 23, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("Сброс HID", ERROR, () -> {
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
        if(padState!=null)padState.setText("L  "+axes[0]+" / "+axes[1]+"     R  "+axes[2]+" / "+axes[3]+"    ·    "+Integer.bitCount(buttons)+" кноп.");
        if(!active||!ready){
            if(padAck!=null)padAck.setText("Подключите ESP32 в разделе Плата");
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
            padAck.setText("Команда не отправлена · проверьте соединение");
        if((axes[0]|axes[1]|axes[2]|axes[3]|buttons)!=0)ui.postDelayed(repeatGame,200);
    }
    private void testGame(){
        if(!ready){notice("Подключите плату",true);return;}
        new AlertDialog.Builder(this).setTitle("Проверить геймпад?")
        .setMessage("Откройте свойства контроллера в joy.cpl на ПК. Тест подвигaет обе оси каждого стика, нажмёт A и B и вернёт управление в центр. Закройте игру перед проверкой.")
        .setNegativeButton("Отмена",null).setPositiveButton("Начать",(d,w)->{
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
        if(sensor!=null){stopModes();view.setText(steering?"Включить руль":"Включить аэромышь");return;}
        sensors=getSystemService(android.hardware.SensorManager.class);
        android.hardware.Sensor input=sensors.getDefaultSensor(steering?1:4);
        if(input==null){notice("Датчик недоступен",true);return;}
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
        if(!sensors.registerListener(sensor,input,16000)){sensor=null;notice("Нет данных датчика",true);return;}
        view.setText("Остановить");
    }
    private TextView streamState,storageState;
    private final Runnable streamTick=new Runnable(){
        public void run(){
            if(!active||streamState==null)return;
            ScreenServer srv=ScreenService.server;
            String value=ScreenService.status+(srv==null?"":" · зрителей "+srv.viewers.get()+"\n"+srv.address);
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
            new AlertDialog.Builder(this).setTitle("Нет адреса Wi-Fi")
                .setMessage("Подключитесь к роутеру или включите раздачу интернета на телефоне. Если точка доступа уже включена, подключите к ней зрителя и попробуйте снова.")
                .setPositiveButton("Повторить",(d,w)->requestScreen()).setNegativeButton("Отмена",null).show();
            return;
        }
        String[] ips=channels.keySet().toArray(new String[0]),labels=new String[ips.length];
        for(int i=0;i<ips.length;i++)labels[i]=channels.get(ips[i])+"  ·  "+ips[i];
        new AlertDialog.Builder(this).setTitle("В какой сети показывать экран?")
            .setItems(labels,(d,i)->{castIP=ips[i];startCapture();}).setNegativeButton("Отмена",null).show();
    }
    private void startCapture(){
        startActivityForResult(getSystemService(android.media.projection.MediaProjectionManager.class).createScreenCaptureIntent(),320);
    }
    private int otaLimit=-1;
    private String layoutInfo(){
        if(otaLimit==0)return "STORAGE · 2 МиБ · обновление через USB";
        if(otaLimit==1600)return "FULL · 651,5 КиБ · OTA до 1600 КиБ";
        return "Изменение размера диска — только через USB";
    }
    private String diskStatus="Для сведений о диске нужна прошивка 3.2";
    private void castPanel(){
        LinearLayout c=section("Экран телефона → браузер");
        streamState=label("",14,ACCENT);
        streamState.setTextIsSelectable(true);add(c,streamState,4);
        add(c,label("Для эфира ESP32 не нужна. Выберите Wi-Fi роутера, раздачу телефона или частную VPN. Зритель должен иметь доступ к выбранному адресу. Откройте ссылку в браузере зрителя. Передаётся изображение без звука. Все, у кого есть ссылка в этой сети, смогут смотреть эфир до остановки. HTTP без шифрования.",13,MUTED),6);
        setting(c,"До 1280 пикселей вместо 800 · со следующего запуска","hd",false,b->{});
        LinearLayout actions=row();
        weighted(actions,button("Начать эфир",ACCENT,this::capture));
        weighted(actions,button("Остановить",ERROR,()->stopService(new Intent(this,ScreenService.class))));
        add(c,actions,6);
        add(c,button("Сменить сеть эфира",TEXT,()->{
            if(!ScreenService.running){capture();return;}
            stopService(new Intent(this,ScreenService.class));
            transfer.postDelayed(()->{if(active&&streamState!=null)capture();},650);
        }),4);
        add(c,button("Скопировать ссылку",TEXT,()->{
            ScreenServer server=ScreenService.server;
            if(server==null){notice("Сначала запустите эфир",true);return;}
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Эфир",server.address));
            notice("Ссылка скопирована",false);
        }),4);
        add(c,label("Выберите отдельное окно в системном диалоге, если доступно. При показе всего экрана скрывайте уведомления и не открывайте пароли. Остановка также доступна в уведомлении.",13,MUTED),6);
        LinearLayout drive=section("USB-накопитель");
        storageState=label(diskStatus,14,ACCENT);add(drive,storageState,4);
        add(drive,label("Размер внутреннего PULT зависит от разметки. Для microSD используйте Disk-Mode.bat. Перед обновлением или отключением безопасно извлеките накопитель.",13,MUTED),6);
        add(drive,button("Обновить состояние",TEXT,()->run("stats")),4);
        transfer.removeCallbacks(streamTick);streamTick.run();
    }
    private void modes(){
        LinearLayout chooser=section("Режим управления");
        add(chooser,button("Эфир и USB-накопитель",ACCENT,()->{page=6;render();}),2);
        String[] names={"Геймпад","Руль","Аэромышь","Слайды","Браузер","Панели"};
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
                weighted(modes,button("Клавиши WASD",keyboardPad?ACCENT:TEXT,()->{prefs.edit().putBoolean("keyboardPad",true).apply();render();}));
                add(c,modes,2);
            }
            padState=label("L  0 / 0     R  0 / 0",13,MUTED);add(c,padState,3);
            padAck=label(ready?"Плата на связи · коснитесь стика":"Нет связи с платой",12,ACCENT);add(c,padAck,3);
        }
        if(page==0){
            LinearLayout sticks=row();
            for(int i=0;i<4;i+=2){
                int a=i;
                sticks.addView(new Stick(this,(x,y)->{axes[a]=x;axes[a+1]=y;game();}),new LinearLayout.LayoutParams(0,dp(144),1));
            }
            add(c,sticks,4);
        }
        if(page==1||page==2){
            add(c,label(page==1?"Держите телефон ровно при включении. Наклон задаёт ось X.":"Поворачивайте телефон влево и вправо, наклоняйте для движения по вертикали.",14,MUTED),4);
            Button b=button(page==1?"Включить руль":"Включить аэромышь",ACCENT,()->{});
            b.setOnClickListener(v->sense(page==1,b));add(c,b,6);
            if(page==2)keys(c,new String[]{"Левый","Правый"},new String[]{"click l","click r"});
        }
        if(page<2){
            String[] names2=keyboardPad?PadKeys.keys:new String[]{"A","B","X","Y","L","R","Select","Start","LT","RT","L3","R3"};
            int[] bits=PadKeys.bits;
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
            if(keyboardPad)add(c,label("Левый стик — WASD, правый — стрелки. Клавиши повторяются короткими нажатиями. Используйте в игре с клавиатурным управлением.",13,MUTED),8);
            else{
                add(c,label("Стандартный USB HID. Для проверки в Windows откройте Win + R → joy.cpl → Свойства.",13,MUTED),8);
                if(page==0)add(c,button("Тест стиков и кнопок",ACCENT,this::testGame),6);
            }
            add(c,button("Стоп · вернуть в центр",ERROR,()->{stopModes();send(new Command("panic"),true);render();}),5);
        }
        if(page==3){
            keys(c,new String[]{"← Назад","Далее →"},new String[]{"press PGUP","press PGDN"});
            keys(c,new String[]{"С начала","С текущего","Выход"},new String[]{"press F5","press SHIFT+F5","press ESC"});
            keys(c,new String[]{"Первый","Экран","Последний"},new String[]{"press HOME","press B","press END"});
        }
        if(page==4){
            keys(c,new String[]{"Назад","Вперёд","Обновить"},new String[]{"press ALT+LEFT","press ALT+RIGHT","press CTRL+R"});
            keys(c,new String[]{"Новая","Сменить","Закрыть"},new String[]{"press CTRL+T","press CTRL+TAB","press CTRL+W"});
            keys(c,new String[]{"Адрес","Найти","Вернуть"},new String[]{"press CTRL+L","press CTRL+F","press CTRL+SHIFT+T"});
        }
        if(page==5)deck(c);
    }
    private void deck(LinearLayout c){
        int n=prefs.getInt("deck",0);
        LinearLayout bar=row();
        for(int i=0;i<3;i++){int j=i;weighted(bar,button("Лист "+(i+1),i==n?ACCENT:TEXT,()->{prefs.edit().putInt("deck",j).apply();selected=-1;render();}));}
        add(c,bar,4);
        add(c,label(selected<0?"Удерживайте плитку для настройки.":"Выберите вторую плитку для обмена.",13,MUTED),6);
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
                        if(data.isEmpty())notice("Макрос ещё не записан",true);else play(data);
                    }else run(cmd);
                });
                b.setMinimumHeight(dp(Integer.parseInt(prefs.getString("size"+k,"64"))));
                b.setOnLongClickListener(v->{editTile(k);return true;});
                weighted(row,b);
            }add(c,row,5);
        }
    }
    private void editTile(int k){
        LinearLayout box=column();
        EditText name=input("Название",prefs.getString("tile"+k,""),1);
        EditText cmd=input("press CTRL+C или #1 для макроса",prefs.getString("act"+k,""),1);
        add(box,name,4);add(box,cmd,4);
        Switch large=new Switch(this);large.setText("Крупная кнопка");large.setChecked(prefs.getString("size"+k,"64").equals("100"));add(box,large,4);
        new AlertDialog.Builder(this).setTitle("Плитка").setView(box).setPositiveButton("Сохранить",(d,w)->{
            String a=cmd.getText().toString().trim(),t=name.getText().toString().trim();
            prefs.edit().putString("tile"+k,a.isEmpty()?"+":t.isEmpty()?a:t).putString("act"+k,a).putString("size"+k,large.isChecked()?"100":"64").apply();render();
        }).setNeutralButton("Переместить",(d,w)->{selected=k;render();}).setNegativeButton("Отмена",null).show();
    }

    private void remote() {
        LinearLayout mouse = section("Мышь");
        Trackpad pad = new Trackpad(this, new Trackpad.Gestures() {
            public void extra(String raw){send(Command.parse(raw),false);}
            public void move(int x, int y) { send(new Command("move", "" + x, "" + y), false); }
            public void scroll(int n) { send(new Command("scroll", "" + n), false); }
            public void key(String key) { send(new Command("press", key), true); }
            public void click(String button) { send(new Command("click", button), true); }
        });
        pad.setBackground(shape(0xFF101D27, 16, OUTLINE));
        pad.setStabilization(prefs.getBoolean("stabilize", true));
        pad.setReverseScroll(prefs.getBoolean("reverse_scroll", false));
        pad.setShortcuts(prefs.getBoolean("three_fingers", true));
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        mouse.addView(pad, new LinearLayout.LayoutParams(-1, dp(landscape ? 164 : 230)));
        add(mouse, label("Один палец — курсор и клик · два — прокрутка и правый клик", 13, MUTED), 7);
        keys(mouse, new String[]{"Левый", "Средний", "Правый"}, new String[]{"click l", "click m", "click r"});
        LinearLayout mouseActions = row();
        weighted(mouseActions, button("Двойной клик", TEXT, () -> run("dclick l")));
        holdButton = button("", ACCENT, () -> {
            if (holdPending) return;
            holdPending = send(new Command(leftHeld ? "up" : "down", "l"), true);
            updateHoldButton();
        });
        weighted(mouseActions, holdButton);
        updateHoldButton();
        add(mouse, mouseActions, 6);
        keys(mouse, new String[]{"Назад", "Вперёд"}, new String[]{"click b", "click f"});
        TextView speedLabel = label("", 13, MUTED);
        add(mouse, speedLabel, 7);
        SeekBar speed = new SeekBar(this);
        speed.setMax(30);
        speed.setProgress(prefs.getInt("speed", 9));
        speedLabel.setText(speedText(speed.getProgress()));
        speed.setContentDescription("Чувствительность трекпада");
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
        setting(mouse, "Удерживать направление прямого жеста", "stabilize", true, pad::setStabilization);
        setting(mouse, "Обратная прокрутка", "reverse_scroll", false, pad::setReverseScroll);
        setting(mouse, "Сочетания тремя пальцами", "three_fingers", true, pad::setShortcuts);

        pad.precise=prefs.getBoolean("precise",false);
        pad.acceleration=prefs.getBoolean("accel",false);
        pad.dragEnabled=prefs.getBoolean("tapdrag",false);
        pad.advanced=prefs.getBoolean("advanced",false);
        pad.inertia=prefs.getBoolean("glide",false);
        pad.haptic=prefs.getBoolean("buzz",true);
        pad.interval=prefs.getBoolean("fast",true)?10:20;
        Button expand=button("На весь экран",ACCENT,()->{
            android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
            mouse.removeView(pad);LinearLayout full=column();full.setBackgroundColor(BG);
            full.addView(pad,new LinearLayout.LayoutParams(-1,0,1));
            keys(full,new String[]{"Левый","Средний","Правый"},new String[]{"click l","click m","click r"});
            add(full,button("Свернуть",ACCENT,dialog::dismiss),4);
            dialog.setContentView(full);dialog.setOnDismissListener(d->{full.removeView(pad);if(active)render();});dialog.show();
        });
        mouse.addView(expand,1,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout opts=section("Жесты и скорость");
        setting(opts,"Интервал 10 мс вместо 20","fast",true,v->pad.interval=v?10:20);
        setting(opts,"Точное наведение","precise",false,v->pad.precise=v);
        setting(opts,"Ускорение курсора","accel",false,v->pad.acceleration=v);
        setting(opts,"Двойное касание и перетаскивание","tapdrag",false,v->pad.dragEnabled=v);
        setting(opts,"Инерция прокрутки","glide",false,v->pad.inertia=v);
        setting(opts,"Масштаб и горизонтальная прокрутка · 3.0","advanced",false,v->pad.advanced=v);
        setting(opts,"Отклик при касании","buzz",true,v->pad.haptic=v);
        add(opts,label("Четыре пальца открывают обзор окон, если включены сочетания жестами.",13,MUTED),4);
        LinearLayout media = section("Звук и воспроизведение");
        keys(media, new String[]{"Тише", "Без звука", "Громче"}, new String[]{"voldown", "mute", "volup"});
        keys(media, new String[]{"Назад", "Пуск / пауза", "Вперёд"}, new String[]{"prev", "playpause", "next"});
        keys(media, new String[]{"Стоп", "Яркость −", "Яркость +"},
                new String[]{"stopmedia", "brightness_down", "brightness_up"});

        LinearLayout windows = section("Окна ПК");
        keys(windows, new String[]{"Смена окна", "Рабочий стол", "Блокировка"},
                new String[]{"alt_tab", "desktop", "lock"});
        keys(windows, new String[]{"Диспетчер задач", "Снимок экрана"}, new String[]{"taskmgr", "press PRTSC"});
        add(windows, label("Жесты тремя пальцами: ← смена окна, → рабочий стол, ↑ блокировка, ↓ диспетчер задач.", 13, MUTED), 7);
    }

    private static String speedText(int progress) {
        return String.format(Locale.getDefault(), "Чувствительность ×%.1f", 0.5f + progress / 10f);
    }

    private void updateHoldButton() {
        if (holdButton == null) return;
        holdButton.setText(holdPending ? "Жду плату…" : leftHeld ? "Отпустить левую" : "Зажать левую");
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

    private void typing() {
        LinearLayout num=section("NumPad · USB 3.0");
        for(String line:new String[]{"789","456","123"}){
            String[] digits=line.split("(?<=.)");
            keys(num,digits,new String[]{"press KP"+digits[0],"press KP"+digits[1],"press KP"+digits[2]});
        }
        keys(num,new String[]{"0",".","Enter"},new String[]{"press KP0","press KPDOT","press KPENTER"});
        keys(num,new String[]{"Num Lock","−","+"},new String[]{"press NUMLOCK","press KPMINUS","press KPPLUS"});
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
        keys(keyboard, new String[]{"Home", "End", "PgUp", "PgDn"},
                new String[]{"press HOME", "press END", "press PAGEUP", "press PAGEDOWN"});
        keys(keyboard, new String[]{"Искать", "Выделить всё", "Вырезать"},
                new String[]{"press CTRL+F", "press CTRL+A", "press CTRL+X"});
        add(keyboard, button("Функциональные клавиши F1–F12", TEXT, this::functionKeys), 6);
    }

    private void functionKeys() {
        String[] names = new String[12];
        for (int i = 0; i < names.length; i++) names[i] = "F" + (i + 1);
        new AlertDialog.Builder(this).setTitle("Функциональные клавиши")
                .setItems(names, (dialog, index) -> run("press " + names[index]))
                .setNegativeButton("Закрыть", null).show();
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

    private final Monitor monitor=new Monitor();
    private int panel,interval=2,progress,errors,replies;
    private String board="—",otaStatus="Образ пока не выбран",diag="",exportData,selectedName="";
    private TextView result,info,debug,live;
    private android.widget.ProgressBar bar;
    private Firmware selectedImage;
    private boolean busy,reading;
    private final Handler transfer=new Handler(Looper.getMainLooper());
    private void toolsPanel(){
        LinearLayout menu=row();
        String[] pages={"Связь","Графики","Отладка","Прошивка"};
        for(int i=0;i<4;i++){
            int index=i;
            weighted(menu,button(pages[i],panel==index?ACCENT:TEXT,()->{panel=index;render();if(ready)send(new Command("stats"),false);}));
        }
        add(body,menu,4);
        if(panel==0)return;
        if(panel==1){
            LinearLayout options=section("Мониторинг");
            LinearLayout rate=row();
            for(int seconds:new int[]{1,2,5,10}){
                weighted(rate,button(seconds+" с",interval==seconds?ACCENT:TEXT,()->{interval=seconds;render();}));
            }
            add(options,rate,0);
            LinearLayout actions=row();
            weighted(actions,button(monitor.paused?"Продолжить":"Пауза",ACCENT,()->{monitor.paused=!monitor.paused;render();}));
            weighted(actions,button("Сброс",TEXT,monitor::clear));
            weighted(actions,button("CSV",TEXT,()->export(monitor.csv(),true)));
            add(options,actions,4);
            LinearLayout range=row();
            for(int count:new int[]{30,60,300})weighted(range,button(""+count,count==monitor.window?ACCENT:TEXT,()->{monitor.window=count;render();}));
            add(options,label("Последние измерения · до 300 в памяти",12,MUTED),7);
            add(options,range,2);
            add(options,label("RTT — время ответа на запрос статистики. Сигнал выводится с 3.1 при одном клиенте Wi-Fi. Ошибки и пропуски считаются с запуска платы.",12,MUTED),6);
            for(int i=0;i<Monitor.names.length;i++){
                LinearLayout tile=card();
                tile.addView(monitor.new Plot(this,i),new LinearLayout.LayoutParams(-1,dp(144)));
                add(body,tile,8);
            }
        }else if(panel==2){
            LinearLayout c=section("Состояние и ошибки");
            debug=label(diag,14,TEXT);debug.setTextIsSelectable(true);add(c,debug,2);
            live=label("",13,ACCENT);add(c,live,4);counts();
            keys(c,new String[]{"Связь","USB","Сводка"},new String[]{"ping","mouse_diag","stats"});
            add(c,button("Проверить связь · 10 запросов",ACCENT,()->{
                if(!ready){notice("Нет подключения",true);return;}
                if(pings>0)return;
                pings=10;totalPing=0;worst=0;send(new Command("ping"),false);
            }),4);
            add(c,button("Сохранить отчёт без текста команд",TEXT,()->export("Пульт 3.4 · "+channel+"\n"+diag+"\n"+latestStats+"\n"+live.getText()+"\n"+String.join("\n",events),false)),4);
            LinearLayout logs=section("События сеанса");
            logEvents=label(String.join("\n",events),12,MUTED);
            logEvents.setTextIsSelectable(true);add(logs,logEvents,4);
            add(logs,button("Очистить счётчики и события",TEXT,()->{events.clear();replies=errors=0;render();}),4);
        }else{
            LinearLayout c=section("Обновление по Wi-Fi");
            info=label("Плата "+board+"  ·  "+host+"\n"+layoutInfo(),14,ACCENT);add(c,info,2);
            add(c,label("Подключитесь к Wi-Fi платы. Если PIN ещё не задан, один раз запустите Set-PIN.bat через USB. Введите PIN в разделе «Связь».",13,MUTED),6);
            add(c,button("Встроенная прошивка 3.3",ACCENT,()->loadImage(null)),10);
            add(c,button("Выбрать свой файл .bin",TEXT,()->{
                if(!busy&&!reading)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),310);
            }),5);
            bar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);bar.setProgress(progress);bar.setProgressTintList(ColorStateList.valueOf(ACCENT));add(c,bar,10);
            result=label(otaStatus,14,TEXT);result.setTextIsSelectable(true);add(c,result,8);
            add(c,button("Установить на ESP32-S3",ACCENT,this::confirmImage),8);
            add(c,label("Подходит только образ приложения до 1920 КиБ с SHA-256. Проверка целостности не устанавливает автора файла. Не загружайте чужие сборки, если не доверяете источнику.",13,MUTED),8);
            add(c,label("Во время отправки оставьте приложение открытым и не выключайте питание платы. После перезапуска при необходимости снова выберите сеть ESP32.",13,MUTED),7);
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
        if(live!=null)live.setText("Ответов "+replies+"   ·   Ошибок "+errors+"   ·   "+channel);
    }
    private void statsExtra(JSONObject v,long ms){
        board=v.optString("fw","—");
        otaLimit=v.optInt("ota_kib",-1);
        diskStatus=v.has("disk")?v.optString("disk")+"  ·  "+(v.optInt("ejected")==1?"извлечён":v.optLong("blocks")==0?"носитель недоступен":(v.optLong("blocks")/2)+" КиБ")+"  ·  ошибок "+v.optInt("io_errors"):"Для сведений о диске нужна прошивка 3.2";
        diskStatus+="\n"+layoutInfo();
        if(storageState!=null)storageState.setText(diskStatus);
        monitor.record(v,ms,host+"/"+channel);
        String image=v.optString("image","");
        diag="Прошивка "+board+"   ·   Раздел "+v.optString("slot","—")+"\nUSB "+(v.optBoolean("usb")?"подключён":"отключён")+"   ·   RTT "+ms+" мс\nОтчётов мыши "+v.optString("hid_sent","—")+"   ·   Ошибок "+v.optString("hid_err","—")+"\nМинимум памяти "+v.optString("min_heap","—")+" Б\nКод перезапуска "+v.optString("reset","—")+"   ·   PIN "+(v.has("pin_set")?(v.optInt("pin_set")==1?"включён":"выключен"):"—")+"\nSHA образа "+(image.isEmpty()?"—":image);
        if(debug!=null)debug.setText(diag);
        if(info!=null)info.setText("Плата "+board+"  ·  "+host+"\n"+layoutInfo());
        String pending=prefs.getString("verify:"+host,"");
        if(!busy&&!pending.isEmpty()&&channel.equals("wifi")){
            if(pending.equals(image)){
                ota("Плата загрузила выбранный образ · версия "+board,100);
                prefs.edit().remove("verify:"+host).apply();
            }else if(!image.isEmpty()){
                ota("Запущен другой образ. Версия "+board+". Проверьте раздел в отладке.",0);
                prefs.edit().remove("verify:"+host).apply();
            }else if(selectedImage==null){
                ota("Плата на связи · "+board+". Эта версия не сообщает SHA образа.",100);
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
            }else notice("Эфир отменён",false);
            return;
        }
        if(code!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(request==310)loadImage(uri);
        if(request==311 && exportData!=null){
            String copy=exportData;
            new Thread(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    out.write(copy.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    transfer.post(()->notice("Файл сохранён",false));
                }catch(Exception e){transfer.post(()->notice("Ошибка сохранения",true));}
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
        reading=true;selectedImage=null;ota("Проверяю образ…",0);
        new Thread(()->{
            try{
                String name="Пульт 3.3 · встроенный";
                if(uri!=null){
                    name="Файл с телефона";
                    try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
                        if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
                    }
                }
                Firmware file=new Firmware(uri==null?getAssets().open("esp32_hid.ino.bin"):getContentResolver().openInputStream(uri));
                String title=name;
                transfer.post(()->{
                    reading=false;selectedName=title;selectedImage=file;
                    ota(title+"\n"+file.bytes.length+" Б · ESP32-S3\nSHA-256 файла\n"+file.hash,0);
                });
            }catch(Exception e){transfer.post(()->{reading=false;ota("Файл отклонён · "+e.getMessage(),0);});}
        }).start();
    }
    private void confirmImage(){
        if(busy||reading)return;
        if(otaLimit==0){notice("STORAGE обновляется только по USB",true);return;}
        if(otaLimit>0 && selectedImage!=null && selectedImage.bytes.length>otaLimit*1024){notice("Файл больше раздела OTA",true);return;}
        if(ScreenService.running){notice("Остановите эфир перед обновлением",true);return;}
        if(selectedImage==null){notice("Сначала выберите прошивку",true);return;}
        if(!ready||!(link instanceof WifiLink)||((WifiLink)link).network==null){notice("Нужно подключение к плате по Wi-Fi",true);return;}
        if(!pin.matches("[0-9]{8}")||!((WifiLink)link).authorized){
            notice("Установите PIN через USB и подключитесь с ним в разделе Связь",true);return;
        }
        Firmware file=selectedImage;
        WifiLink connection=(WifiLink)link;
        new AlertDialog.Builder(this).setTitle("Обновить "+host+"?")
            .setMessage(selectedName+"\nТекущая версия "+board+"\n\nСначала безопасно извлеките USB-диск. Зажмите BOOT перед нажатием «Отправить». Отпустите при появлении прогресса. Не нажимайте RESET. Своя прошивка может отключить пульт и OTA.")
            .setNegativeButton("Отмена",null).setPositiveButton("Отправить",(d,w)->{
                if(link==connection && ready&&!busy)flash(file,connection.network);
                else notice("Соединение изменилось",true);
            }).show();
    }
    private void flash(Firmware file,android.net.Network net){
        busy=true;
        String target=host,secret=pin;
        disconnect();updateStatus("Идёт обновление",false);
        ota("Проверяю OTA · держите BOOT",0);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        android.app.ProgressDialog dialog=new android.app.ProgressDialog(this);
        dialog.setTitle("Запись прошивки");dialog.setMessage("Держите BOOT до начала передачи");
        dialog.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        dialog.setCancelable(false);dialog.show();
        new Thread(()->{
            String message;boolean ok=false;
            try{
                java.net.URL endpoint=new java.net.URL("http",target,80,"/ota");
                file.upload(()->(java.net.HttpURLConnection)net.openConnection(endpoint,java.net.Proxy.NO_PROXY),secret,n->transfer.post(()->{
                    String line=n==100?"Ожидаю подтверждения платы":"Передача · "+n+" %";
                    dialog.setMessage(n>0?"Отпустите BOOT. Не отключайте питание.":"Держите BOOT");
                    dialog.setProgress(n);ota(line,n);
                }));
                ok=true;message="Запись подтверждена. Жду перезапуска и проверки образа…";
                prefs.edit().putString("verify:"+target,file.image).commit();
            }catch(Exception e){message="Запись не подтверждена · "+e.getMessage()+". Проверьте версию перед повтором.";}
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

    private void device() {
        toolsPanel();if(panel!=0)return;
        LinearLayout theme=section("Оформление");
        LinearLayout colors=row();
        String[] tones={"Мята","Небо","Персик","Система"};
        for(int i=0;i<(Build.VERSION.SDK_INT>=31?4:3);i++){
            int t=i;weighted(colors,button(tones[i],ACCENT,()->{prefs.edit().putInt("tone",t).apply();recreate();}));
        }add(theme,colors,4);
        setting(theme,"AMOLED","black",false,v->recreate());
        LinearLayout security=section("Доступ по Wi-Fi");
        EditText code=input("PIN из 8 цифр, если задан",pin,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        add(security,code,4);
        add(security,button("Применить PIN и подключиться",ACCENT,()->{
            String entered=code.getText().toString().trim();
            if(!entered.isEmpty()&&!entered.matches("[0-9]{8}")){notice("PIN состоит из восьми цифр",true);return;}
            pin=entered;desired=true;mode="wifi";prefs.edit().putString("mode",mode).apply();connect("wifi");
        }),4);
        add(security,label("PIN задаётся через Set-PIN.bat и хранится в приложении до закрытия приложения или смены темы. Веб-пульт и OTA доступны по адресу http://"+host+"/",13,MUTED),6);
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
        add(connection, button("Подставить адрес по умолчанию", TEXT, () -> {
            address.setText(DEFAULT_HOST);
            portField.setText(String.valueOf(DEFAULT_PORT));
        }), 5);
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

        LinearLayout test = section("Проверка мыши");
        add(test, label("Стрелки по очереди проверяют горизонталь и вертикаль на ПК.", 13, MUTED), 0);
        keys(test, new String[]{"←", "↑", "↓", "→"},
                new String[]{"move -40 0", "move 0 -40", "move 0 40", "move 40 0"});
        keys(test, new String[]{"Левый клик", "Правый клик", "Колесо"},
                new String[]{"click l", "click r", "scroll 3"});
        add(test, button("Проверить USB-отчёты", TEXT, () -> run("mouse_diag")), 6);

        LinearLayout console = section("Команды и журнал");
        EditText line = input("Например: status", "", InputType.TYPE_CLASS_TEXT);
        line.setSingleLine(true);
        console.addView(line);
        add(console, button("Выполнить", ACCENT, () -> run(line.getText().toString())), 5);
        journalView = label(journalText(), 12, MUTED);
        journalView.setTypeface(Typeface.MONOSPACE);
        journalView.setTextIsSelectable(true);
        add(console, journalView, 8);
        LinearLayout logActions = row();
        weighted(logActions, button("Копировать", TEXT, () -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("ESP32", journalText()));
        }));
        weighted(logActions, button("Очистить", TEXT, () -> {
            journal.clear();
            journalView.setText(journalText());
        }));
        add(console, logActions, 5);
    }

    private void choose(String selected, EditText address, EditText portField) {
        String ip = address.getText().toString().trim();
        int number = parsePort(portField.getText().toString());
        if (!selected.equals("ble") && (!validAddress(ip) || number < 1)) {
            notice("Укажите IPv4 или имя платы и порт от 1 до 65535", true);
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
        if(code==93){requestScreen();return;}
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
        if (!active || !desired || busy) return;
        channel = type;
        updateStatus(type.equals("ble") ? "Bluetooth · подключение" : "Wi-Fi · подключение", false);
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
                        if (message.contains("прошивка") || message.contains("PIN")) return;
                        if (mode.equals("auto") && type.equals("wifi") && bleAllowed()) {
                            ui.postDelayed(() -> {
                                if (session == generation) connect("ble");
                            }, 850);
                        } else if (desired) {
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
        if(link instanceof WifiLink)((WifiLink)link).pin=pin;
        link.start();
    }

    private void scheduleStats() {
        ui.removeCallbacks(telemetry);
        if (ready && active && !(tab==3 && panel==1 && monitor.paused))
            ui.postDelayed(telemetry,tab==3 && panel==1 ? interval*1000 : tab==3 && panel==2 ? 3000 : 15000);
    }

    private void disconnect() {
        generation++;
        ready = false;
        ui.removeCallbacksAndMessages(null);
        if (link != null) link.close();
        link = null;
    }

    private void updateStatus(String detail, boolean available) {
        if(!available){
            pings=0;padAccepted=0;ui.removeCallbacksAndMessages(padTest);ui.removeCallbacks(repeatGame);
            axes=new int[4];buttons=0;previousCombo="";
        }
        if(padAck!=null)padAck.setText(available?"Плата подключена":"Нет связи с платой");
        event(available?"Подключено · "+channel:"Нет связи · "+channel);
        if(!available)otaLimit=-1;
        phase = detail;
        ready = available;
        if (!available) {
            leftHeld = holdPending = false;
            updateHoldButton();
        }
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
        if (leftHeld && command.name.equals("move")) {
            ui.removeCallbacks(clearHold);
            ui.postDelayed(clearHold, 12000);
        }
        if (report && !command.isMotion()) {
            appendJournal("› " + command.name + " · " + command.args.length + " арг.");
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
            case "stats": case "status": case "ping": case "help": case "panic": case "mouse_diag":
                return false;
            default: return true;
        }
    }

    private void onReply(Command command, String raw, long duration) {
        String reply = raw.trim();
        replies++;
        if(reply.startsWith("err")||reply.startsWith("usage")||reply.startsWith("unknown")||reply.isEmpty()){
            errors++;event(command.name+" · ошибка ответа · "+duration+" мс");
        }
        if(!command.isMotion()||replies%20==0)counts();
        if(command.name.equals("ping")&&pings>0){
            totalPing+=duration;worst=Math.max(worst,duration);
            if(--pings>0)send(new Command("ping"),false);
            else event("10 запросов · среднее "+totalPing/10.0+" мс · максимум "+worst+" мс");
            return;
        }
        if(command.name.equals("mouse_diag") && reply.startsWith("USB="))event(reply);
        if(SystemClock.uptimeMillis()-lastRtt>500){
            lastRtt=SystemClock.uptimeMillis();statusDetail.setText(phase+"  ·  RTT "+duration+" мс");
        }
        if(command.name.equals("game")||(padAck!=null&&keyboardPad&&command.name.equals("press"))){
            if(reply.equals("ok"))padAccepted++;
            if(padAck!=null)padAck.setText(reply.equals("ok")?"Ответов OK: "+padAccepted+"  ·  "+duration+" мс":"Ошибка платы · "+reply);
            if(!reply.equals("ok"))notice("Геймпад · "+reply,true);
            return;
        }
        if(command.name.equals("pan")){
            if(!reply.equals("ok")&&!feedback.isShown())notice("Нужна прошивка 3.0 и USB · "+reply,true);
            return;
        }
        if (reply.equals("err: usb host") || reply.equals("err: usb mouse report")) {
            if (holdPending && (command.name.equals("down") || command.name.equals("up"))) clearHold.run();
            if (!command.isMotion() || !feedback.isShown()) {
                notice(reply.equals("err: usb host")
                        ? "Плата не видит USB-подключение к ПК."
                        : "ПК не подтвердил USB-отчёт мыши. Проверьте «Плата → Проверить USB-отчёты».", true);
            }
            return;
        }
        if (command.isMotion()) {
            if (reply.startsWith("err") || reply.startsWith("usage")) notice(reply, true);
            return;
        }
        if (command.name.equals("ping")) {
            statusDetail.setText(phase + "  ·  " + duration + " мс");
            return;
        }
        if (command.name.equals("stats")) {
            try {
                JSONObject values = new JSONObject(reply);
                statsExtra(values,duration);
                long seconds = values.getLong("uptime_ms") / 1000;
                String temperature = values.optString("temp_c", "—");
                setStats(String.format(Locale.getDefault(),
                        "Время работы   %d мин %02d с\nПамять   %s байт\nТемпература   %s °C\n"
                        + "Канал Wi-Fi   %s     RSSI   %s\nКлиенты   %s     Станции   %s\nIP платы   %s\nПрошивка   %s     USB   %s",
                        seconds / 60, seconds % 60, values.optString("free_heap", "—"), temperature,
                        values.optString("channel", "—"), values.optString("rssi", "—"),
                        values.optString("clients", "—"), values.optString("stations", "—"), values.optString("ip", "—"), values.optString("fw", "—"),
                        values.has("usb") ? (values.optBoolean("usb") ? "подключён" : "отключён") : "—")
                        +"\nПакетов движения "+values.optString("frames","—")+" · пропуски "+values.optString("gaps","—"));
            } catch (JSONException error) {
                String hint = channel.equals("ble")
                        ? "Ответ статистики неполный или не поддерживается. Проверьте через Wi-Fi."
                        : "Плата вернула некорректную статистику. См. журнал.";
                setStats(hint);
                errors++;event("Неполная статистика · "+channel);appendJournal("‹ stats: " + reply);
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
        appendJournal("‹ " + (reply.isEmpty() ? "пустой ответ" : reply));
        if (error) notice(reply.isEmpty() ? "Плата вернула пустой ответ" : reply, true);
        else if (!ok) notice(reply, false);
        else if (command.name.equals("type")) notice("Плата приняла текст", false);
        else if (command.name.equals("panic")) notice("Плата отпустила клавиши и кнопки", false);
        else if (!command.name.equals("down") && !command.name.equals("up")) {
            notice("Плата подтвердила команду", false);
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
        button.setOnClickListener(v -> {if(prefs.getBoolean("buzz",true))v.performHapticFeedback(3);action.run();});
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
