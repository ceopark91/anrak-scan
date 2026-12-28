package com.anrak.tvpointer.phone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;

/**
 * 엄지로 쓰는 큰 판. 포인터 모드에서는 톡 누르기·길게 누르기·밀어서 넘기기,
 * 방향키 모드에서는 둥근 방향키가 된다.
 */
@SuppressLint("ViewConstructor")
final class PadView extends View {
    interface Listener {
        /** 손을 댄 동안 포인터를 멈춘다. */
        void hold(boolean down);
        void tap();
        void longPress();
        void scroll(String dir);
        void key(String dir);
    }

    private static final int LONG_MS = 450, REPEAT_AFTER_MS = 380, REPEAT_MS = 110;
    private static final float CENTER = 0.4f;

    private final Listener listener;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final int face, pressedFace, ink, dim;

    private boolean arrows;
    private float scrollStep;
    private float startX, startY, stepX, stepY;
    private boolean scrolling, vertical, longSent;
    /** 지금 누르고 있는 곳: U D L R O(가운데) P(포인터 판), 없으면 null */
    private String held;
    private VelocityTracker velocity;

    PadView(Context c, int face, int pressedFace, int ink, int dim, Listener listener) {
        super(c);
        this.face = face; this.pressedFace = pressedFace; this.ink = ink; this.dim = dim;
        this.listener = listener;
        dp = getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        setScrollStep(24);
        setArrows(false);
    }

    void setArrows(boolean on) {
        arrows = on;
        setContentDescription(on ? "방향키" : "포인터 판. 톡 누르기, 길게 누르기, 밀어서 넘기기");
        invalidate();
    }

    /** 몇 dp 밀 때마다 한 칸 넘길지. */
    void setScrollStep(float stepDp) { scrollStep = stepDp * dp; }

    private final Runnable longPress = this::longPressed;
    private void longPressed() { longSent = true; listener.longPress(); }
    private final Runnable repeat = new Runnable() {
        @Override public void run() { listener.key(held); postDelayed(this, REPEAT_MS); }
    };
    private int flingLeft;
    private String flingDir;
    private final Runnable fling = new Runnable() {
        @Override public void run() {
            if (flingLeft-- <= 0) return;
            listener.scroll(flingDir);
            postDelayed(this, 30 + 90 / (flingLeft + 1));
        }
    };

    private void stopTimers() {
        removeCallbacks(longPress);
        removeCallbacks(repeat);
        removeCallbacks(fling);
    }

    @Override protected void onDetachedFromWindow() { stopTimers(); super.onDetachedFromWindow(); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                stopTimers();
                listener.hold(true);
                startX = stepX = e.getX();
                startY = stepY = e.getY();
                scrolling = longSent = false;
                velocity = VelocityTracker.obtain();
                velocity.addMovement(e);
                held = arrows ? zone(startX, startY) : "P";
                if (held.equals("O") || held.equals("P")) postDelayed(longPress, LONG_MS);
                else { listener.key(held); postDelayed(repeat, REPEAT_AFTER_MS); }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (velocity != null) velocity.addMovement(e);
                if (!arrows && !longSent) drag(e.getX(), e.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                stopTimers();
                if (up && scrolling) startFling();
                else if (up && !longSent && held != null && (held.equals("O") || held.equals("P"))) listener.tap();
                if (velocity != null) velocity.recycle();
                velocity = null;
                held = null;
                listener.hold(false);
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void drag(float x, float y) {
        if (!scrolling) {
            float dx = Math.abs(x - startX), dy = Math.abs(y - startY);
            if (Math.max(dx, dy) < 12 * dp) return;
            removeCallbacks(longPress);
            scrolling = true;
            vertical = dy >= dx;
            stepX = x;
            stepY = y;
            listener.scroll(direction(vertical ? y - startY : x - startX));
        }
        float d = vertical ? y - stepY : x - stepX;
        float step = vertical ? scrollStep : Math.max(scrollStep, 48 * dp);
        while (Math.abs(d) >= step) {
            listener.scroll(direction(d));
            float s = Math.signum(d) * step;
            d -= s;
            if (vertical) stepY += s; else stepX += s;
        }
    }

    /** 폰 화면을 미는 것처럼, 위로 밀면 아래 내용이 나온다. */
    private String direction(float d) { return vertical ? (d < 0 ? "D" : "U") : (d < 0 ? "R" : "L"); }

    private void startFling() {
        if (!vertical || velocity == null) return;
        velocity.computeCurrentVelocity(1000);
        float v = velocity.getYVelocity();
        flingLeft = Math.min(12, (int) (Math.abs(v) / dp / 250));
        flingDir = v < 0 ? "D" : "U";
        if (flingLeft > 1) post(fling);
    }

    private float radius() { return Math.min(getWidth(), getHeight()) / 2f - 2 * dp; }

    private String zone(float x, float y) {
        float dx = x - getWidth() / 2f, dy = y - getHeight() / 2f;
        if (Math.hypot(dx, dy) < radius() * CENTER) return "O";
        return Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? "L" : "R") : (dy < 0 ? "U" : "D");
    }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        if (!arrows) {
            paint.setColor(held != null ? pressedFace : face);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), 28 * dp, 28 * dp, paint);
            label(c, "톡 누르기 · 밀어서 넘기기", cx, cy + 5 * dp, 14, dim);
            return;
        }
        float r = radius();
        paint.setColor(face);
        c.drawCircle(cx, cy, r, paint);
        String[] dirs = {"U", "R", "D", "L"};
        for (int i = 0; i < 4; i++) {
            c.save();
            c.rotate(90 * i, cx, cy);
            if (dirs[i].equals(held)) {
                paint.setColor(pressedFace);
                c.drawArc(cx - r, cy - r, cx + r, cy + r, -135, 90, true, paint);
            }
            float ay = cy - r * 0.72f, s = 11 * dp;
            arrow.reset();
            arrow.moveTo(cx, ay - s * 0.6f);
            arrow.lineTo(cx + s, ay + s * 0.6f);
            arrow.lineTo(cx - s, ay + s * 0.6f);
            arrow.close();
            paint.setColor(ink);
            c.drawPath(arrow, paint);
            c.restore();
        }
        paint.setColor("O".equals(held) ? face : pressedFace);
        c.drawCircle(cx, cy, r * CENTER, paint);
        label(c, "확인", cx, cy + 6 * dp, 18, ink);
    }

    private void label(Canvas c, String s, float x, float y, int sp, int color) {
        text.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
        text.setColor(color);
        c.drawText(s, x, y, text);
    }
}
