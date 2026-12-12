package com.esp.pult;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.net.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import java.net.*;
import java.io.*;

public final class ScreenService extends Service {
    static volatile String status=Lang.t("Эфир выключен","Sharing off");
    static volatile ScreenServer server;
    static volatile boolean running;
    private HandlerThread thread;
    private Handler worker;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Bitmap pixels;
    private long last;
    private int limit;
    private String chosen;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable check=new Runnable(){
        public void run(){
            if(!Channels.list(ScreenService.this).containsKey(chosen)||getSystemService(KeyguardManager.class).isKeyguardLocked()){
                status=Lang.t("Эфир остановлен · блокировка или смена адреса","Sharing stopped · locked or network changed");stopSelf();
            }else main.postDelayed(this,1500);
        }
    };
    public IBinder onBind(Intent intent){return null;}
    public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||"stop".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        running=true;status=Lang.t("Запускаю эфир…","Starting…");
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("screen",Lang.t("Трансляция экрана","Screen sharing"),NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,12,new Intent(this,ScreenService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
            PendingIntent open=PendingIntent.getActivity(this,13,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new Notification.Builder(this,"screen").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(Lang.t("Пульт · идёт трансляция экрана","Pult · sharing screen")).setContentText(Lang.t("Просмотр по ссылке в локальной сети","View via local network link"))
                .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_delete,Lang.t("Остановить","Stop"),stop).build()).build();
            if(Build.VERSION.SDK_INT>=29)startForeground(32,notification,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(32,notification);
            chosen=intent.getStringExtra("ip");
            if(chosen==null||!Channels.list(this).containsKey(chosen))throw new IOException(Lang.t("Сеть изменилась. Выберите адрес заново","Network changed. Select address again."));
            Inet4Address ip=(Inet4Address)InetAddress.getByName(chosen);
            Intent data=intent.getParcelableExtra("grant");
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,data);
            if(projection==null)throw new IOException(Lang.t("Нет разрешения на показ экрана","Screen sharing permission denied"));
            thread=new HandlerThread("Pult-encoder");thread.start();worker=new Handler(thread.getLooper());
            projection.registerCallback(new MediaProjection.Callback(){
                public void onStop(){stopSelf();}
                public void onCapturedContentResize(int w,int h){
                    if(display!=null && w>0 && h>0)try{resize(w,h);}catch(Exception e){stopSelf();}
                }
            },worker);
            server=new ScreenServer(ip,8787);server.start();
            limit=intent.getBooleanExtra("hd",false)?1280:800;
            DisplayMetrics m=new DisplayMetrics();
            getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(m);
            resize(m.widthPixels,m.heightPixels);
            status=Lang.t("Эфир включён","Sharing active");main.post(check);
        }catch(Exception e){status=Lang.t("Ошибка эфира · ","Sharing failed · ")+e.getMessage();stopSelf();}
        return START_NOT_STICKY;
    }
    private synchronized void resize(int width,int height){
        if(projection==null)return;
        float scale=Math.min(1f,(float)limit/Math.max(width,height));
        int w=Math.max(2,Math.round(width*scale)&~1),h=Math.max(2,Math.round(height*scale)&~1);
        if(reader!=null&&reader.getWidth()==w&&reader.getHeight()==h)return;
        int dpi=getResources().getDisplayMetrics().densityDpi;
        ImageReader old=reader;
        reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,3);
        reader.setOnImageAvailableListener(this::frame,worker);
        if(display==null)display=projection.createVirtualDisplay(Lang.t("Пульт","Remote"),w,h,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,worker);
        else{display.resize(w,h,dpi);display.setSurface(reader.getSurface());}
        if(old!=null)old.close();
        if(display==null)throw new IllegalStateException(Lang.t("Нет виртуального экрана","Virtual display unavailable"));
    }
    private synchronized void frame(ImageReader source){
        if(source!=reader)return;
        long now=SystemClock.elapsedRealtime();
        worker.removeCallbacks(resample);
        if(now-last<100){worker.postDelayed(resample,100-(now-last));return;}
        try(Image im=source.acquireLatestImage()){
            ScreenServer dest=server;
            if(im==null||dest==null)return;
            last=now;
            Image.Plane plane=im.getPlanes()[0];
            int w=im.getWidth(),h=im.getHeight(),stride=plane.getRowStride();
            if(pixels==null||pixels.getWidth()!=w||pixels.getHeight()!=h)pixels=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            java.nio.ByteBuffer buf=plane.getBuffer();
            if(stride==w*4)pixels.copyPixelsFromBuffer(buf);
            else{
                if(packed==null||packed.capacity()!=w*h*4)packed=java.nio.ByteBuffer.allocateDirect(w*h*4);
                packed.clear();
                for(int y=0;y<h;y++){buf.limit(y*stride+w*4);buf.position(y*stride);packed.put(buf);}
                packed.flip();pixels.copyPixelsFromBuffer(packed);
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            pixels.compress(Bitmap.CompressFormat.JPEG,68,out);dest.publish(out.toByteArray());
        }catch(RuntimeException e){status=Lang.t("Ошибка обработки кадра","Frame error");stopSelf();}
    }
    private java.nio.ByteBuffer packed;
    private final Runnable resample=()->{synchronized(this){if(reader!=null)frame(reader);}};
    public synchronized void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(server!=null)server.close();server=null;
        if(display!=null)display.release();display=null;
        if(reader!=null)reader.close();reader=null;
        if(projection!=null)projection.stop();projection=null;
        if(thread!=null)thread.quitSafely();
        running=false;if(!status.startsWith(Lang.t("Ошибка","Error"))&&!status.startsWith(Lang.t("Эфир остановлен","Sharing stopped")))status=Lang.t("Эфир выключен","Sharing off");
        stopForeground(true);super.onDestroy();
    }
}
