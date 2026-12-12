package com.esp.pult;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

final class Trackpad extends View {
    interface Gestures {
        void move(int x, int y);
        void scroll(int steps);
        void key(String combination);
        void extra(String raw);
        void click(String button);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PointerMotion pointer = new PointerMotion();
    private final Runnable flush = this::sendMotion;
    private final Gestures gestures;
    private final float density;
    private final float slop;
    private int fingers, mostFingers;
    private float lastX, lastY, startX, startY, wheel;
    private float dotX, dotY;
    private boolean moved, segmentMoved, sentShortcut, touching;
    private long started, lastSend;
    private float sensitivity = 1.4f;
    private boolean stabilize = true;
    private boolean reverseScroll;
    boolean precise,acceleration,inertia,haptic,dragEnabled,advanced;
    int interval=10;
    private boolean dragging,zoom;
    private long tap,lastWheel;
    private float tapX,tapY,span,pan,velocity;
    private final Runnable glide=new Runnable(){
        public void run(){
            if(touching||Math.abs(velocity)<0.7f)return;
            gestures.scroll(Math.round(reverseScroll?velocity:-velocity));
            velocity*=.65f;postDelayed(this,45);
        }
    };
    private void buzz(){if(haptic)performHapticFeedback(3);}
    private boolean shortcuts = true;

    Trackpad(Context context, Gestures gestures) {
        super(context);
        this.gestures = gestures;
        density = getResources().getDisplayMetrics().density;
        slop = Math.max(2 * density, ViewConfiguration.get(context).getScaledTouchSlop() * 0.55f);
        setContentDescription(Lang.t("Трекпад. Касание — левый клик. Два пальца — прокрутка или правый клик.","Trackpad. Tap to click. Two fingers to scroll."));
        setClickable(true);
    }

    void setSensitivity(float value) { sensitivity = value; }
    void setStabilization(boolean value) { stabilize = value; pointer.clear(); }
    void setReverseScroll(boolean value) { reverseScroll = value; }
    void setShortcuts(boolean value) { shortcuts = value; }

    @Override protected void onDraw(Canvas canvas) {
        float spacing = density * 20;
        paint.setColor(0xFF2C4652);
        for (float x = spacing; x < getWidth(); x += spacing) {
            for (float y = spacing; y < getHeight(); y += spacing) canvas.drawCircle(x, y, density, paint);
        }
        if (touching) {
            paint.setColor(0x9983F3CA);
            canvas.drawCircle(dotX, dotY, 8 * density, paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        paint.setColor(0xFFCAE0E8);
        canvas.drawText(touching && fingers == 2 ? Lang.t("Прокрутка","Scroll") : Lang.t("Трекпад","Trackpad"), getWidth() / 2f, getHeight() / 2f, paint);
    }

    private void beginSegment(MotionEvent event, int excludedIndex) {
        float x = 0, y = 0;
        fingers = event.getPointerCount() - (excludedIndex >= 0 ? 1 : 0);
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (i == excludedIndex) continue;
            x += event.getX(i);
            y += event.getY(i);
        }
        dotX = startX = lastX = x / fingers;
        dotY = startY = lastY = y / fingers;
        mostFingers = Math.max(fingers, mostFingers);
        segmentMoved = false;
        pointer.clear();
        wheel = pan = 0;
        if(fingers==2 && excludedIndex<0)span=distance(event);
        invalidate();
    }

    private float distance(MotionEvent e){
        return (float)Math.hypot(e.getX(1)-e.getX(0),e.getY(1)-e.getY(0));
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                started = SystemClock.uptimeMillis();
                removeCallbacks(glide);
                velocity=0;zoom=false;
                dragging=dragEnabled && tap>0 && started-tap<270 && Math.hypot(event.getX()-tapX,event.getY()-tapY)<32*density;
                tap=0;
                if(dragging){gestures.extra("down l");buzz();}
                lastSend = 0;
                mostFingers = 0;
                moved = sentShortcut = false;
                touching = true;
                beginSegment(event, -1);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                sendMotion();
                beginSegment(event, -1);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                sendMotion();
                beginSegment(event, event.getActionIndex());
                return true;
            case MotionEvent.ACTION_MOVE:
                int history = event.getHistorySize();
                for (int i = 0; i <= history; i++) sample(event, i == history ? -1 : i);
                queueMotion();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (fingers == 1) sample(event, -1);
                sendMotion();
                if (!dragging && !moved && SystemClock.uptimeMillis() - started < 350) {
                    if (mostFingers == 1){tap=SystemClock.uptimeMillis();tapX=dotX;tapY=dotY;performClick();}
                    else if (mostFingers == 2){buzz();gestures.click("r");}
                    else if(mostFingers==4 && shortcuts)gestures.key("WIN+TAB");
                }
                if(inertia && mostFingers==2 && !zoom && SystemClock.uptimeMillis()-lastWheel<90)postDelayed(glide,45);
                finish();
                return true;
            case MotionEvent.ACTION_CANCEL:
                finish();
                return true;
            default:
                return true;
        }
    }

    private void sample(MotionEvent event, int history) {
        if (event.getPointerCount() != fingers || fingers > 3) return;
        float x = 0, y = 0;
        for (int i = 0; i < fingers; i++) {
            x += history < 0 ? event.getX(i) : event.getHistoricalX(i, history);
            y += history < 0 ? event.getY(i) : event.getHistoricalY(i, history);
        }
        dotX = x /= fingers;
        dotY = y /= fingers;
        float dx = x - startX, dy = y - startY;
        if (Math.max(Math.abs(dx), Math.abs(dy)) >= slop) moved = segmentMoved = true;
        if(fingers==2 && advanced && history<0 && event.getPointerCount()==2){
            float d=distance(event);
            if(Math.abs(d-span)>25*density){
                gestures.key(d>span?"CTRL+=":"CTRL+-");
                span=d;zoom=moved=true;wheel=pan=0;
            }
        }
        if (!segmentMoved || zoom) return;
        if (fingers == 3 && shortcuts && !sentShortcut && Math.max(Math.abs(dx), Math.abs(dy)) > 52 * density) {
            String key = Math.abs(dx) >= Math.abs(dy)
                    ? (dx < 0 ? "ALT+TAB" : "WIN+D")
                    : (dy < 0 ? "WIN+L" : "CTRL+SHIFT+ESC");
            gestures.key(key);
            sentShortcut = true;
        } else if (fingers == 1) {
            float gain=precise?.35f:acceleration?1+Math.min(1.3f,(float)Math.hypot(x-lastX,y-lastY)/(18*density)):1;
            pointer.add((x-lastX)/density,(y-lastY)/density,sensitivity*gain,stabilize);
        } else if (fingers == 2) {
            if(advanced && Math.abs(dx)>Math.abs(dy)*1.5f)pan+=(x-lastX)/(density*13);
            else {
                float delta=(y-lastY)/(density*13);
                wheel+=delta;
                velocity=Math.max(-4,Math.min(4,velocity*.45f+delta*1.6f));
                lastWheel=SystemClock.uptimeMillis();
            }
        }
        lastX = x;
        lastY = y;
    }

    private void queueMotion() {
        removeCallbacks(flush);
        long wait = interval - (SystemClock.uptimeMillis() - lastSend);
        if (wait <= 0) sendMotion();
        else postDelayed(flush, wait);
    }

    private void sendMotion() {
        removeCallbacks(flush);
        int x = pointer.takeX(), y = pointer.takeY(), steps = (int) wheel;
        wheel -= steps;
        int h=(int)pan;pan-=h;
        if(h!=0)gestures.extra("pan "+h);
        if (x != 0 || y != 0) gestures.move(x, y);
        if (steps != 0) gestures.scroll(reverseScroll ? steps : -steps);
        if (x != 0 || y != 0 || steps != 0) lastSend = SystemClock.uptimeMillis();
    }

    private void finish() {
        if(dragging){gestures.extra("up l");dragging=false;}
        touching = false;
        removeCallbacks(flush);
        pointer.clear();
        wheel = 0;
        getParent().requestDisallowInterceptTouchEvent(false);
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(flush);
        removeCallbacks(glide);
        if(dragging){gestures.extra("up l");dragging=false;}
        super.onDetachedFromWindow();
    }

    @Override public boolean performClick() {
        buzz();super.performClick();
        gestures.click("l");
        return true;
    }
}
