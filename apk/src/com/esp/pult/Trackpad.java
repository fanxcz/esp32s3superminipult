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
        void click();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Gestures gestures;
    private final float density;
    private final int slop;
    private int fingers;
    private float lastX, lastY, startX, startY, restX, restY;
    private boolean moved;
    private boolean finished;
    private long started, lastMove;
    private float sensitivity = 1.4f;

    Trackpad(Context context, Gestures gestures) {
        super(context);
        this.gestures = gestures;
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setContentDescription("Трекпад. Касание — левый клик. Два пальца — прокрутка.");
        setClickable(true);
    }

    void setSensitivity(float value) { sensitivity = value; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float spacing = density * 20;
        paint.setColor(0xFF2C4652);
        for (float x = spacing; x < getWidth(); x += spacing) {
            for (float y = spacing; y < getHeight(); y += spacing) {
                canvas.drawCircle(x, y, density, paint);
            }
        }
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        paint.setColor(0xFFCAE0E8);
        canvas.drawText("Трекпад", getWidth() / 2f, getHeight() / 2f, paint);
    }

    private void resetPoint(MotionEvent event) {
        float x = 0, y = 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            x += event.getX(i);
            y += event.getY(i);
        }
        startX = lastX = x / event.getPointerCount();
        startY = lastY = y / event.getPointerCount();
        restX = restY = 0;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                started = SystemClock.uptimeMillis();
                lastMove = 0;
                fingers = 1;
                moved = finished = false;
                resetPoint(event);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (!finished) {
                    fingers = event.getPointerCount();
                    resetPoint(event);
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                finished = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (finished) return true;
                float x = 0, y = 0;
                for (int i = 0; i < fingers; i++) {
                    x += event.getX(i) / fingers;
                    y += event.getY(i) / fingers;
                }
                float dx = x - startX, dy = y - startY;
                if (Math.hypot(dx, dy) >= slop) moved = true;
                if (!moved) return true;
                if (fingers == 3 && Math.max(Math.abs(dx), Math.abs(dy)) > 52 * density) {
                    String key = Math.abs(dx) >= Math.abs(dy)
                            ? (dx < 0 ? "ALT+TAB" : "WIN+D")
                            : (dy < 0 ? "WIN+L" : "CTRL+SHIFT+ESC");
                    gestures.key(key);
                    finished = true;
                } else if (fingers <= 2) {
                    restX += (x - lastX) / density * sensitivity;
                    restY += (y - lastY) / density * sensitivity;
                    lastX = x;
                    lastY = y;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastMove >= 28) flushMotion(now);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (moved && !finished && fingers <= 2) flushMotion(SystemClock.uptimeMillis());
                if (fingers == 1 && !moved && !finished && SystemClock.uptimeMillis() - started < 350) {
                    performClick();
                }
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return true;
        }
    }

    private void flushMotion(long now) {
        lastMove = now;
        if (fingers == 2) {
            int steps = (int) (restY / 16);
            restY -= steps * 16;
            if (steps != 0) gestures.scroll(-steps);
        } else {
            int x = (int) restX, y = (int) restY;
            restX -= x;
            restY -= y;
            if (x != 0 || y != 0) gestures.move(x, y);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        gestures.click();
        return true;
    }
}
