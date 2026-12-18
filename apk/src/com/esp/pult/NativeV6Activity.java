package com.esp.pult;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Bundle;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Separate native-v6 screen. Legacy 5.x transports are left intact. */
public final class NativeV6Activity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayDeque<byte[]> queue=new ArrayDeque<>();
    private final int[] axes=new int[4];
    private int buttons,dx,dy,wheel,generation;
    private long lastGame,lastHealth;
    private boolean active,ready,busy,gameDirty;
    private String pin;
    private TextView status;
    private EditText secret;
    private Trackpad pad;
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!active)return;
            pump();
            ui.postDelayed(this,8);
        }
    };
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private String tr(String ru,String en){return Lang.t(ru,en);}
    private void label(LinearLayout root,String value){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(15);t.setTextColor(0xffc1d4e5);t.setPadding(0,dp(14),0,dp(7));root.addView(t);
    }
    private void heading(LinearLayout root,String value,int icon){
        label(root,value);
        TextView t=(TextView)root.getChildAt(root.getChildCount()-1);
        android.graphics.drawable.Drawable d=getDrawable(icon);
        d.setBounds(0,0,dp(36),dp(36));
        t.setCompoundDrawables(d,null,null,null);t.setCompoundDrawablePadding(dp(9));
        t.setTextSize(20);t.setTextColor(0xffecf7ff);t.setTypeface(null,1);
    }
    private android.graphics.drawable.GradientDrawable tile(int color){
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(dp(15));shape.setStroke(dp(1),0xff304862);return shape;
    }
    private void field(EditText t){
        t.setTextColor(0xffecf7ff);t.setHintTextColor(0xff9aafc7);t.setBackground(tile(0xff101c2c));
        t.setPadding(dp(14),dp(10),dp(14),dp(10));
    }
    private Button button(LinearLayout row,String text,Runnable action){
        Button b=new Button(this);b.setText(text);b.setOnClickListener(v->action.run());
        b.setAllCaps(false);b.setTextColor(0xffebf6ff);b.setTextSize(14);b.setPadding(dp(3),0,dp(3),0);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x6677ecd2),tile(0xff203149),null));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(50),1);
        lp.setMargins(dp(2),dp(3),dp(2),dp(3));row.addView(b,lp);return b;
    }
    private LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(this);parent.addView(r);return r;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(14),dp(10),dp(14),dp(16));
        scroll.addView(root);setContentView(scroll);
        scroll.setBackgroundColor(0xff0b1220);
        getWindow().setStatusBarColor(0xff0b1220);getWindow().setNavigationBarColor(0xff0b1220);
        LinearLayout hero=row(root);hero.setBackground(tile(0xff15263a));hero.setGravity(16);hero.setPadding(dp(10),dp(12),dp(10),dp(12));
        LinearLayout title=new LinearLayout(this);title.setOrientation(LinearLayout.VERTICAL);
        hero.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        heading(title,"Pult 6",R.drawable.pult_pult);label(title,"ESP32-S3  /  Native");
        label(root,tr("Подключитесь к Wi-Fi Pult6. Если вход только по Wi-Fi, оставьте PIN пустым.","Join Pult6 Wi-Fi. Leave PIN empty for Wi-Fi-only builds."));
        secret=new EditText(this);secret.setSingleLine(true);secret.setHint("PIN");secret.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setSaveEnabled(false);root.addView(secret);
        field(secret);
        Button connectButton=button(row(root),tr("Подключить","Connect"),this::connect);
        connectButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff76e5cb));connectButton.setTextColor(0xff102134);
        button(row(root),tr("Виртуальная плата · ПК","Virtual board · PC"),this::virtualConnect);
        status=new TextView(this);status.setText(tr("Не подключено","Disconnected"));root.addView(status);
        button(row(root),tr("Файлы и OTA (Web)","Files and OTA (Web)"),()->{
            if(pin!=null&&pin.startsWith("sim/")){status.setText("Virtual S3 · HID only");return;}
            release();
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("http://192.168.4.1/")));
        });
        status.setTextColor(0xff80ebd1);status.setPadding(dp(5),dp(8),dp(5),dp(8));
        heading(root,tr("Трекпад","Trackpad"),R.drawable.pult_mouse);
        pad=new Trackpad(this,new Trackpad.Gestures(){
            public void move(int x,int y){if(ready){dx=bounded(dx+x);dy=bounded(dy+y);}}
            public void scroll(int steps){if(ready)wheel=bounded(wheel+steps);}
            public void key(String combination){
                switch(combination){
                    case "CTRL+=":offer(NativeV6Packet.key(1,46));break;
                    case "CTRL+-":offer(NativeV6Packet.key(1,45));break;
                    case "ALT+TAB":offer(NativeV6Packet.key(4,43));break;
                    case "WIN+D":offer(NativeV6Packet.key(8,7));break;
                    case "WIN+L":offer(NativeV6Packet.key(8,15));break;
                    case "CTRL+SHIFT+ESC":offer(NativeV6Packet.key(3,41));break;
                    case "WIN+TAB":offer(NativeV6Packet.key(8,43));break;
                }
            }
            public void extra(String raw){
                if(raw.startsWith("pan "))offer(NativeV6Packet.mouse(0,0,0,0,axis(Integer.parseInt(raw.substring(4)))));
            }
            public void click(String which){offer(NativeV6Packet.click("r".equalsIgnoreCase(which)?2:1));}
        });
        pad.setShortcuts(false);root.addView(pad,new LinearLayout.LayoutParams(-1,dp(200)));
        LinearLayout modes=row(root);
        android.widget.CheckBox precision=new android.widget.CheckBox(this);
        precision.setText(tr("Точность","Precision"));precision.setTextColor(0xff80ebd1);
        precision.setOnCheckedChangeListener((v,on)->pad.precise=on);
        modes.addView(precision);
        android.widget.CheckBox accel=new android.widget.CheckBox(this);
        accel.setText(tr("Ускорение","Acceleration"));accel.setTextColor(0xff80ebd1);
        accel.setOnCheckedChangeListener((v,on)->pad.acceleration=on);
        modes.addView(accel);
        android.widget.CheckBox gestures=new android.widget.CheckBox(this);
        gestures.setText(tr("Жесты · масштаб, окна, блокировка","Gestures · zoom, windows, lock"));
        gestures.setTextColor(0xff80ebd1);
        gestures.setOnCheckedChangeListener((v,on)->{pad.advanced=on;pad.setShortcuts(on);});
        root.addView(gestures);
        label(root,tr("Чувствительность","Sensitivity"));
        SeekBar speed=new SeekBar(this);speed.setMax(25);speed.setProgress(9);root.addView(speed);
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int progress,boolean user){pad.setSensitivity(.5f+progress*.1f);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
        setupAirMouse(root,speed);
        panelSlot=new LinearLayout(this);
        panelSlot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout panelTools=row(root);
        button(panelTools,"Studio + Media",this::demoPanel);
        button(panelTools,tr("Открыть JSON","Open JSON"),this::openPanel);
        root.addView(panelSlot);
        String saved=getPreferences(MODE_PRIVATE).getString("panel",null);
        if(saved!=null){
            try{showPanel(NativePanel.parse(saved));}
            catch(IOException|RuntimeException invalid){forgetPanel();}
        }
        LinearLayout mouse=row(root);button(mouse,tr("Левая","Left"),()->offer(NativeV6Packet.click(1)));
        button(mouse,tr("Правая","Right"),()->offer(NativeV6Packet.click(2)));
        button(mouse,tr("Средняя","Middle"),()->offer(NativeV6Packet.click(4)));
        label(root,tr("Медиа · требуется прошивка с Consumer Control","Media · requires Consumer Control firmware"));
        LinearLayout sound=row(root),transport=row(root),display=row(root);
        button(sound,"−",()->offer(NativeV6Packet.media(234)));
        button(sound,tr("Без звука","Mute"),()->offer(NativeV6Packet.media(226)));
        button(sound,"+",()->offer(NativeV6Packet.media(233)));
        button(transport,"⏮",()->offer(NativeV6Packet.media(182)));
        button(transport,"▶ / Ⅱ",()->offer(NativeV6Packet.media(205)));
        button(transport,"⏭",()->offer(NativeV6Packet.media(181)));
        button(transport,"■",()->offer(NativeV6Packet.media(183)));
        button(display,tr("Яркость −","Dim"),()->offer(NativeV6Packet.media(112)));
        button(display,tr("Яркость +","Brighten"),()->offer(NativeV6Packet.media(111)));
        label(root,tr("Презентация / клавиатура","Presentation / keyboard"));
        LinearLayout windows=row(root),edit=row(root);
        button(windows,"Alt+Tab",()->offer(NativeV6Packet.key(4,43)));
        button(windows,"Win+D",()->offer(NativeV6Packet.key(8,7)));
        button(windows,"PrtSc",()->offer(NativeV6Packet.key(0,70)));
        for(int code:new int[]{6,25,29,22})
            button(edit,"Ctrl+"+(char)('A'+code-4),()->offer(NativeV6Packet.key(1,code)));
        LinearLayout keys=row(root);
        button(keys,"←",()->offer(NativeV6Packet.key(0,80)));
        button(keys,"→",()->offer(NativeV6Packet.key(0,79)));
        button(keys,"F5",()->offer(NativeV6Packet.key(0,62)));
        button(keys,"Esc",()->offer(NativeV6Packet.key(0,41)));
        label(root,tr("Макросы · HID-коды","Macros · HID codes"));
        EditText macro=new EditText(this);macro.setSingleLine(true);macro.setHint("62,79,41");macro.setText("62,79,41");root.addView(macro);
        button(row(root),tr("Выполнить макрос","Run macro"),()->runMacro(macro.getText().toString()));
        field(macro);
        heading(root,tr("Геймпад · два стика","Gamepad · two sticks"),R.drawable.pult_game);
        LinearLayout sticks=row(root);
        sticks.addView(new Stick(this,(x,y)->{axes[0]=x;axes[1]=y;gameDirty=true;}),new LinearLayout.LayoutParams(0,dp(142),1));
        sticks.addView(new Stick(this,(x,y)->{axes[2]=x;axes[3]=y;gameDirty=true;}),new LinearLayout.LayoutParams(0,dp(142),1));
        for(int i=0;i<4;i++){
            LinearLayout r=row(root);
            for(int j=0;j<4;j++){
                final int bit=1<<(i*4+j);
                Button b=button(r,"B"+(i*4+j+1),()->{});
                b.setOnTouchListener((v,e)->{
                    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){buttons|=bit;gameDirty=true;v.setPressed(true);return true;}
                    if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){buttons&=~bit;gameDirty=true;v.setPressed(false);v.performClick();return true;}
                    return true;
                });
            }
        }
        button(row(root),tr("Отпустить всё","Release all"),this::release);
        button(row(root),tr("Режим 5.x / восстановление","Legacy 5.x / recovery"),()->startActivity(new android.content.Intent(this,MainActivity.class)));
        label(root,tr("Данные передаются только по локальному Wi-Fi, без TLS. При потере соединения плата сбрасывает удерживаемые отчёты.","Local Wi-Fi only, no TLS. The board releases held reports when the connection is lost."));
    }
    private final NativeV6Motion motion=new NativeV6Motion();
    private SensorManager sensors;
    private SensorEventListener airListener;
    private Button airButton;

    private void stopAirMouse(){
        if(airListener==null)return;
        sensors.unregisterListener(airListener);
        airListener=null;
        motion.reset();
        dx=dy=0;
        airButton.setPressed(false);
    }
    private void setupAirMouse(LinearLayout root,SeekBar speed){
        sensors=(SensorManager)getSystemService(SENSOR_SERVICE);
        Sensor gyro=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if(gyro==null)return;
        airButton=button(row(root),tr("Удерживать · Air Mouse","Hold · Air Mouse"),()->{});
        airButton.setOnTouchListener((v,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                if(!ready || !active)return false;
                v.getParent().requestDisallowInterceptTouchEvent(true);
                stopAirMouse();
                airListener=new SensorEventListener(){
                    public void onAccuracyChanged(Sensor sensor,int accuracy){}
                    public void onSensorChanged(SensorEvent event){
                        if(airListener!=this || !active || !ready)return;
                        // Express device angular velocity in screen coordinates.
                        double x=-event.values[1],y=-event.values[0];
                        switch(getWindowManager().getDefaultDisplay().getRotation()){
                            case android.view.Surface.ROTATION_90: {double old=x;x=-y;y=old;break;}
                            case android.view.Surface.ROTATION_180: x=-x;y=-y;break;
                            case android.view.Surface.ROTATION_270: {double old=x;x=y;y=-old;break;}
                        }
                        motion.sample(event.timestamp,x,y,.5+speed.getProgress()*.1);
                        dx=axis(dx+motion.dx);dy=axis(dy+motion.dy);
                    }
                };
                if(sensors.registerListener(airListener,gyro,SensorManager.SENSOR_DELAY_GAME,ui)){
                    v.setPressed(true);
                }else{stopAirMouse();status.setText(tr("Гироскоп недоступен","Gyroscope unavailable"));}
                return true;
            }
            if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP ||
               action==MotionEvent.ACTION_POINTER_UP){
                stopAirMouse();
                if(action==MotionEvent.ACTION_UP)v.performClick();
            }
            return true;
        });
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus)stopAirMouse();
    }
    private static final int OPEN_PANEL=612;
    private LinearLayout panelSlot;
    private int panelRequest;

    private void openPanel(){
        android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try{startActivityForResult(intent,OPEN_PANEL);}
        catch(android.content.ActivityNotFoundException e){status.setText(tr("Нет файлового менеджера","No file picker"));}
    }
    private void forgetPanel(){
        panelRequest++;
        panelSlot.removeAllViews();
        getPreferences(MODE_PRIVATE).edit().remove("panel").apply();
    }
    private void demoPanel(){
        try(InputStream in=getAssets().open("studio.json")){
            String raw=readPanel(in);
            NativePanel panel=NativePanel.parse(raw);
            panelRequest++;
            showPanel(panel);
            getPreferences(MODE_PRIVATE).edit().putString("panel",raw).apply();
        }catch(IOException|RuntimeException error){
            status.setText(tr("Ошибка встроенной панели","Built-in panel unavailable"));
        }
    }
    private static String readPanel(InputStream in) throws IOException {
        byte[] bytes=new byte[NativePanel.LIMIT+1];
        int size=0,count;
        while(size<bytes.length && (count=in.read(bytes,size,bytes.length-size))>0)size+=count;
        if(size>NativePanel.LIMIT)throw new IOException();
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes,0,size)).toString();
    }
    private void showPanel(NativePanel panel){
        panelSlot.removeAllViews();
        label(panelSlot,panel.name);
        android.widget.CheckBox preview=new android.widget.CheckBox(this);
        preview.setText(tr("Только просмотр кнопок панели","Preview panel buttons only"));
        preview.setTextColor(0xff80ebd1);
        preview.setChecked(true);
        panelSlot.addView(preview);
        TextView packet=new TextView(this);
        packet.setTypeface(android.graphics.Typeface.MONOSPACE);
        packet.setTextColor(0xffc1d4e5);
        packet.setText(tr("Нажмите кнопку панели","Tap a panel button"));
        panelSlot.addView(packet);
        LinearLayout current=null;
        for(NativePanel.Key key:panel.keys){
            boolean wide=Boolean.TRUE.equals(key.wide);
            if(wide || current==null)current=row(panelSlot);
            button(current,key.label,()->{
                if(preview.isChecked()){
                    StringBuilder frame=new StringBuilder("V6");
                    for(byte b:key.report)frame.append(String.format(java.util.Locale.ROOT," %02x",b&255));
                    packet.setText(frame.toString());
                }else if(!active || !ready){
                    packet.setText(tr("Сначала подключите устройство","Connect the device first"));
                }else if(queue.size()>=8){
                    packet.setText(tr("Очередь заполнена","Queue full"));
                }else{
                    packet.setText(key.label);
                    offer(key.report);
                }
            });
            if(wide || current.getChildCount()==2)current=null;
        }
        button(row(panelSlot),tr("Убрать панель","Remove panel"),this::forgetPanel);
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request!=OPEN_PANEL || result!=RESULT_OK || data==null || data.getData()==null)return;
        final android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme()))return;
        final int ticket=++panelRequest;
        new Thread(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                String raw=readPanel(in);
                NativePanel panel=NativePanel.parse(raw);
                ui.post(()->{
                    if(isDestroyed() || ticket!=panelRequest)return;
                    showPanel(panel);
                    getPreferences(MODE_PRIVATE).edit().putString("panel",raw).apply();
                });
            }catch(IOException|RuntimeException error){
                ui.post(()->{if(!isDestroyed() && ticket==panelRequest)
                    android.widget.Toast.makeText(this,tr("Проверьте JSON панели (до 4 КБ)","Invalid panel (max 4 KiB)"),android.widget.Toast.LENGTH_LONG).show();});
            }
        },"Pult-panel").start();
    }
    private static int bounded(int v){return Math.max(-4096,Math.min(4096,v));}
    private static int axis(int v){return Math.max(-127,Math.min(127,v));}
    private void offer(byte[] packet){if(ready&&active&&queue.size()<8)queue.addLast(packet);}
    private void clear(){stopAirMouse();queue.clear();dx=dy=wheel=buttons=0;java.util.Arrays.fill(axes,0);gameDirty=false;}
    private void release(){clear();if(ready)queue.addFirst(NativeV6Packet.neutral());}
    private void runMacro(String text){
        if(!active||!ready||busy||!queue.isEmpty())return;
        String[] parts=text.split(",",-1);
        if(parts.length<1||parts.length>8){status.setText("Invalid macro");return;}
        ArrayDeque<byte[]> packets=new ArrayDeque<>();
        try{for(String part:parts){String code=part.trim();if(!code.matches("[0-9]{1,3}"))throw new IllegalArgumentException();packets.add(NativeV6Packet.key(0,Integer.parseInt(code)));}}
        catch(IllegalArgumentException error){status.setText("Invalid HID macro (4–115)");return;}
        queue.addAll(packets);
    }
    private void virtualConnect(){
        if(busy)return;
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18),dp(10),dp(18),0);
        ImageView model=new ImageView(this);
        model.setImageResource(R.drawable.virtual_s3);
        model.setContentDescription("ESP32-S3 SuperMini");
        form.addView(model,new LinearLayout.LayoutParams(-1,dp(144)));
        EditText host=new EditText(this);
        host.setHint("192.168.1.20");
        host.setSingleLine(true);
        host.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        form.addView(host);
        EditText code=new EditText(this);
        code.setSingleLine(true);
        code.setSaveEnabled(false);
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setHint(tr("Код симулятора · 16 символов","Simulator code · 16 characters"));
        form.addView(code);
        new android.app.AlertDialog.Builder(this)
            .setTitle("Virtual S3 / 8765")
            .setMessage(tr("Только доверенная Wi-Fi сеть. Запустите virtual_board.py на ПК. Ввод записывается в журнал.",
                "Trusted Wi-Fi only. Run virtual_board.py on PC. Input is recorded."))
            .setView(form).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(dialog,which)->{
                String address=host.getText().toString().trim();
                String token=code.getText().toString().trim();
                if(!privateHost(address)||!token.matches("[0-9a-f]{16}")){
                    status.setText(tr("Проверьте адрес ПК и код","Check PC address and code"));return;
                }
                clear();generation++;busy=false;ready=false;
                secret.setText("");
                pin="sim/"+address+"/"+token;
                request(null);
            }).show();
    }
    private static boolean privateHost(String address){
        String[] parts=address.split("[.]",-1);
        if(parts.length!=4)return false;
        for(String part:parts){
            if(!part.matches("0|[1-9][0-9]{0,2}")||Integer.parseInt(part)>255)return false;
        }
        int a=Integer.parseInt(parts[0]),b=Integer.parseInt(parts[1]);
        return a==10||(a==192&&b==168)||(a==172&&b>=16&&b<=31);
    }
    private void connect(){
        if(busy)return;
        String value=secret.getText().toString().trim();
        if(!value.isEmpty()&&!value.matches("[0-9a-f]{32}")){status.setText(tr("Нужен 32-символьный PIN","Enter the 32-character PIN"));return;}
        clear();pin=value;secret.setText("");ready=false;generation++;request(null);
    }
    private void pump(){
        if(busy||pin==null)return;
        long now=SystemClock.uptimeMillis();
        if(!ready){if(now-lastHealth>=2500)request(null);return;}
        if(!queue.isEmpty()){request(queue.removeFirst());return;}
        boolean held=(axes[0]|axes[1]|axes[2]|axes[3]|buttons)!=0;
        if(gameDirty||(held&&now-lastGame>=120)){
            gameDirty=false;lastGame=now;request(NativeV6Packet.game(axes[0],axes[1],axes[2],axes[3],buttons));return;
        }
        if(dx!=0||dy!=0||wheel!=0){
            int x=axis(dx),y=axis(dy),w=axis(wheel);dx-=x;dy-=y;wheel-=w;request(NativeV6Packet.mouse(0,x,y,w,0));return;
        }
        if(now-lastHealth>=2500)request(null);
    }
    private Network wifi(boolean virtual)throws IOException{
        ConnectivityManager manager=(ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
        for(Network n:manager.getAllNetworks()){
            NetworkCapabilities caps=manager.getNetworkCapabilities(n);
            LinkProperties props=manager.getLinkProperties(n);
            if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||props==null)continue;
            if(virtual)return n;
            for(LinkAddress a:props.getLinkAddresses())
                if(a.getAddress().getHostAddress().startsWith("192.168.4."))return n;
        }
        throw new IOException("Join Pult6 Wi-Fi");
    }
    private static final class HidBusy extends IOException { HidBusy(){super("HID busy");} }
    private String exchange(String key,byte[] packet)throws Exception{
        for(int attempt=0;;attempt++){
            try{return exchangeOnce(key,packet);}
            catch(HidBusy busy){if(packet==null||attempt>=7)throw busy;Thread.sleep(5);}
        }
    }
    private String exchangeOnce(String key,byte[] packet)throws Exception{
        boolean virtual=key.startsWith("sim/");
        String[] session=virtual?key.split("/"):null;
        String host=virtual?session[1]+":8765":"192.168.4.1";
        Network n=wifi(virtual);
        HttpURLConnection conn=(HttpURLConnection)n.openConnection(new URL("http://"+host+"/"+(packet==null?"status":"input")));
        try{
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(700);conn.setReadTimeout(1000);
            if(virtual)conn.setRequestProperty("X-Pult-Simulation",session[2]);
            else if(!key.isEmpty())conn.setRequestProperty("Authorization","Basic "+android.util.Base64.encodeToString(("pult:"+key).getBytes(StandardCharsets.US_ASCII),android.util.Base64.NO_WRAP));
            conn.setRequestProperty("X-Pult-Client","native-v6");
            if(packet!=null){
                conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(packet.length);
                conn.setRequestProperty("Content-Type","application/octet-stream");
                try(java.io.OutputStream out=conn.getOutputStream()){out.write(packet);}
            }
            int code=conn.getResponseCode();
            if(code==503&&packet!=null)throw new HidBusy();
            if(code!=200)throw new IOException("HTTP "+code);
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[256];int length;
                while((length=in.read(buffer))!=-1){if(out.size()+length>1024)throw new IOException("oversize response");out.write(buffer,0,length);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{conn.disconnect();}
    }
    private void request(byte[] packet){
        busy=true;if(packet==null)lastHealth=SystemClock.uptimeMillis();
        final int epoch=generation;final String key=pin;
        worker.execute(()->{
            String message;boolean ok=false;
            try{
                String reply=exchange(key,packet);
                if(packet==null){
                    JSONObject json=new JSONObject(reply);
                    if(json.getInt("protocol")!=6)throw new IOException("Wrong protocol");
                    if(key.startsWith("sim/")&&!json.optBoolean("simulated"))throw new IOException("Wrong simulator");
                    ok=json.optBoolean("usb");
                    message="Pult "+json.getString("version")+" · USB "+(ok?"OK":"not ready")+" · RAM "+json.optLong("free_heap")/1024+" KiB · PSRAM "+json.optLong("psram_total")/1024+" KiB"+(json.isNull("temperature_milli_c")?"":" · "+json.optInt("temperature_milli_c")/1000.0+" °C");
                    if(key.startsWith("sim/"))message="Virtual S3 · RX "+json.optLong("accepted")+" · X "+json.optLong("x")+" Y "+json.optLong("y");
                }else{ok=true;message=key.startsWith("sim/")?"Virtual S3 · OK":"USB HID · OK";}
            }catch(Exception e){message=e.getMessage()==null?"Disconnected":e.getMessage();}
            final String result=message;final boolean connected=ok;
            ui.post(()->{if(epoch!=generation)return;busy=false;if(!active)return;ready=connected;if(!ready){clear();lastHealth=SystemClock.uptimeMillis();}status.setText(result);});
        });
    }
    @Override protected void onResume(){super.onResume();active=true;ui.post(tick);}
    @Override protected void onPause(){
        active=false;ui.removeCallbacks(tick);clear();ready=false;generation++;busy=false;
        String key=pin;
        if(key!=null)worker.execute(()->{try{exchange(key,NativeV6Packet.neutral());}catch(Exception ignored){}});
        super.onPause();
    }
    @Override protected void onDestroy(){pin="";worker.shutdown();super.onDestroy();}
}
