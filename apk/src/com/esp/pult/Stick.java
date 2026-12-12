package com.esp.pult;
import android.view.*;
import android.graphics.*;
import android.content.Context;
final class Stick extends View {
    interface Change {void set(int x,int y);}
    private final Change change;
    private final Paint p=new Paint(1);
    float x,y;
    Stick(Context c,Change listener){super(c);change=listener;}
    protected void onDraw(Canvas c){
        float w=getWidth()/2f,h=getHeight()/2f,r=Math.min(w,h)*.94f;
        p.setColor(0xff243848);c.drawCircle(w,h,r,p);
        p.setColor(0xff112132);c.drawCircle(w,h,r*.95f,p);
        p.setColor(0xff527083);c.drawLine(w-r,h,w+r,h,p);c.drawLine(w,h-r,w,h+r,p);
        p.setColor(0xff83f3ca);c.drawCircle(w+x*r*.7f,h+y*r*.7f,r*.25f,p);
    }
    public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==0)getParent().requestDisallowInterceptTouchEvent(true);
        if(action==1||action==3){x=y=0;getParent().requestDisallowInterceptTouchEvent(false);}
        else{
            float k=Math.max(1,Math.min(getWidth(),getHeight())*.35f);
            x=(e.getX()-getWidth()/2f)/k;y=(e.getY()-getHeight()/2f)/k;
            float m=(float)Math.hypot(x,y);
            if(m>1){x/=m;y/=m;}else if(m<.08f)x=y=0;
        }
        change.set(Math.round(x*127),Math.round(y*127));invalidate();return true;
    }
}
