package com.esp.pult;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;
import org.json.JSONObject;

final class Monitor {
    static final String[] names={Lang.t("Отклик платы","Response time"),Lang.t("Температура чипа","Chip temperature"),Lang.t("Свободная память","Free heap"),Lang.t("Движение по Wi-Fi","Wi-Fi movement"),Lang.t("Сигнал клиента","Client signal"),Lang.t("Отчёты мыши USB","USB mouse reports"),Lang.t("Ошибки USB","USB errors"),Lang.t("Пропуски пакетов","Dropped packets")};
    static final String[] unit={Lang.t("мс","ms"),"°C",Lang.t("КиБ","KiB"),Lang.t("пак/с","pkt/s"),Lang.t("дБм","dBm"),Lang.t("отч/с","reports/s"),Lang.t("шт","count"),Lang.t("шт","count")};
    static final int[] colors={0xff72e6c6,0xffffad83,0xff86c6ff,0xffc7a2ff,0xff96df8a,0xfff6d575,0xffff8888,0xffee9acd};
    final ArrayList<double[]> rows=new ArrayList<>();
    final List<Plot> views=new ArrayList<>();
    int window=60;
    boolean paused;
    long time,frames,hid;
    String fw="",id="";
    void clear(){rows.clear();time=0;refresh();}
    void refresh(){for(Plot v:views)v.invalidate();}
    void record(JSONObject j,long ms,String host){
        if(paused)return;
        long now=j.optLong("uptime_ms"),f=j.optLong("frames",-1),h=j.optLong("hid_sent",-1);
        String version=j.optString("fw");
        if(!host.equals(id)||!version.equals(fw)||now<time)clear();
        id=host;fw=version;
        double dt=time>0 && now>time?(now-time)/1000d:Double.NaN;
        rows.add(new double[]{ms,j.optDouble("temp_c"),j.optDouble("free_heap")/1024,
            frames>=0&&f>=frames?(f-frames)/dt:Double.NaN,version.equals("3.0")?Double.NaN:j.optDouble("rssi"),
            hid>=0&&h>=hid?(h-hid)/dt:Double.NaN,j.optDouble("hid_err"),j.optDouble("gaps"),now,System.currentTimeMillis()});
        time=now;frames=f;hid=h;
        if(rows.size()>300)rows.remove(0);
        refresh();
    }
    String csv(){
        StringBuilder s=new StringBuilder("rtt_ms,temp_c,heap_kib,motion_per_s,rssi_dbm,hid_per_s,hid_errors,seq_gaps,uptime_ms,unix_ms\n");
        for(double[] row:rows){
            for(int i=0;i<row.length;i++){
                if(i!=0)s.append(',');
                if(Double.isFinite(row[i]))s.append(i>=8?Long.toString((long)row[i]):String.format(Locale.ROOT,"%.2f",row[i]));
            }s.append('\n');
        }return s.toString();
    }
    final class Plot extends View {
        final int index;
        final Paint p=new Paint(1);
        final float d;
        Plot(Context c,int i){super(c);index=i;d=getResources().getDisplayMetrics().density;views.add(this);setContentDescription(names[i]);}
        String val(double n){return Double.isFinite(n)?String.format(Locale.getDefault(),"%.1f",n):"—";}
        void text(Canvas c,String s,float x,float y,float size,int color){
            p.setStyle(Paint.Style.FILL);p.setTextSize(size*d);p.setColor(color);c.drawText(s,x,y*d,p);
        }
        protected void onDraw(Canvas c){
            int i=index,n=rows.size(),a=Math.max(0,n-window),cnt=0;
            float w=getWidth(),base=110*d;
            double lo=Double.POSITIVE_INFINITY,hi=-lo,total=0;
            for(int j=a;j<n;j++){
                double v=rows.get(j)[i];if(!Double.isFinite(v))continue;
                lo=Math.min(lo,v);hi=Math.max(hi,v);total+=v;cnt++;
            }
            text(c,names[i],0,18,14,0xffecf4ff);
            String current=(n>0?val(rows.get(n-1)[i]):"—")+" "+unit[i];
            p.setTextSize(15*d);text(c,current,w-p.measureText(current),39,15,colors[i]);
            if(cnt==0){text(c,Lang.t("Нет измерений","No data"),0,86,13,0xffaac2d4);return;}
            double span=Math.max(1,hi-lo),start=rows.get(a)[8],duration=Math.max(1,rows.get(n-1)[8]-start);
            for(int k=0;k<=3;k++){p.setStrokeWidth(d);p.setColor(0x263e8099);c.drawLine(0,base-k*20*d,w,base-k*20*d,p);}
            float px=0,py=0;boolean link=false;
            for(int j=a;j<n;j++){
                double[] row=rows.get(j);double v=row[i];
                if(!Double.isFinite(v)){link=false;continue;}
                float x=(float)((row[8]-start)/duration)*(w-8*d)+4*d,y=base-(float)((v-(lo+hi)/2)/span+.5)*60*d;
                p.setColor(colors[i]);p.setStrokeWidth(2*d);
                if(link)c.drawLine(px,py,x,y,p);
                if(!link||j==n-1)c.drawCircle(x,y,3*d,p);
                link=true;px=x;py=y;
            }
            text(c,"−"+(int)(duration/1000)+Lang.t(" с"," s"),0,39,12,0xff9eb4c6);
            text(c,Lang.t("мин ","min ")+val(lo)+Lang.t("   ·   сред ","   · mean ")+val(total/cnt)+Lang.t("   ·   макс ","   · max ")+val(hi),0,133,11,0xffbad0df);
        }
    }
}
