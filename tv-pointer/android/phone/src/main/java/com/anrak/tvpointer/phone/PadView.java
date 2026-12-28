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
 * 엄지로 쓰는 큰 판. 세 가지 방식이 있다.
 * TOUCH  노트북 터치패드. 밀면 포인터 이동, 톡 치면 누르기, 오른쪽 띠나 두 손가락으로 넘기기,
 *        두 손가락 톡은 뒤로, 톡 친 뒤 바로 다시 대고 잠깐 있으면 끌기.
 * ARROWS 둥근 방향키.
 * MOTION 포인터는 폰을 움직여 옮기고, 판은 누르기와 넘기기만 한다.
 */
@SuppressLint("ViewConstructor")
final class PadView extends View {
    enum Mode { TOUCH, ARROWS, MOTION }

    interface Listener {
        /** 손을 댄 동안 폰 움직임을 무시한다. */
        void hold(boolean down);
        /** 손가락 이동. 단위는 dp와 초. */
        void moveStart();
        void move(float dxDp, float dyDp, float dt);
        void tap();
        void longPress();
        void drag(boolean down);
        void back();
        void scroll(String dir);
        void key(String dir);
    }

    private static final int LONG_MS = 480, TAP_MS = 260, DRAG_AFTER_TAP_MS = 260, DRAG_HOLD_MS = 160;
    private static final int REPEAT_AFTER_MS = 380, REPEAT_MS = 110;
    private static final float CENTER = 0.4f, SLOP = 5, SCROLL_SLOP = 10, STRIP = 56;

    private final Listener listener;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path(), clip = new Path();
    private final int face, pressedFace, ink, dim;

    private Mode mode = Mode.TOUCH;
    private boolean canDrag;
    private float scrollStep;

    /** 지금 손가락이 하는 일 */
    private enum Doing { NOTHING, WAITING, MOVING, SCROLLING, DRAGGING, KEY, DONE }
    private Doing doing = Doing.NOTHING;
    private String held;
    private float startX, startY, lastX, lastY, stepX, stepY;
    private long downAt, lastAt, tapAt;
    private boolean vertical, onStrip, twoFingers;
    private VelocityTracker velocity;

    PadView(Context c, int face, int pressedFace, int ink, int dim, Listener listener) {
        super(c);
        this.face = face; this.pressedFace = pressedFace; this.ink = ink; this.dim = dim;
        this.listener = listener;
        dp = getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        setOptions(20, true);
        setMode(Mode.TOUCH);
    }

    void setMode(Mode m) {
        stopTimers();
        mode = m;
        setContentDescription(m == Mode.ARROWS ? "방향키" : m == Mode.TOUCH ? "터치패드" : "누르기 판");
        invalidate();
    }

    /** 몇 dp 밀 때마다 한 칸 넘길지, 끌기를 쓸 수 있는지. */
    void setOptions(float stepDp, boolean drag) { scrollStep = stepDp * dp; canDrag = drag; }

    private final Runnable longPress = this::longPressed;
    private void longPressed() {
        doing = Doing.DONE;
        listener.longPress();
        invalidate();
    }

    private final Runnable dragStart = this::dragStarted;
    private void dragStarted() {
        doing = Doing.DRAGGING;
        listener.moveStart();
        listener.drag(true);
        invalidate();
    }

    private final Runnable repeat = new Runnable() {
        @Override public void run() { sendKey(); postDelayed(this, REPEAT_MS); }
    };
    private void sendKey() { listener.key(held); }

    private int flingLeft;
    private String flingDir;
    private final Runnable fling = new Runnable() {
        @Override public void run() {
            if (flingLeft-- <= 0) return;
            flung();
            postDelayed(this, 24 + 90 / (flingLeft + 1));
        }
    };
    private void flung() { listener.scroll(flingDir); }

    private void stopTimers() {
        removeCallbacks(longPress);
        removeCallbacks(dragStart);
        removeCallbacks(repeat);
        removeCallbacks(fling);
    }

    @Override protected void onDetachedFromWindow() { stopTimers(); super.onDetachedFromWindow(); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (velocity != null) velocity.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: down(e); break;
            case MotionEvent.ACTION_POINTER_DOWN: secondFinger(e); break;
            case MotionEvent.ACTION_MOVE: moved(e); break;
            case MotionEvent.ACTION_POINTER_UP:
                // 남은 손가락으로 포인터가 튀지 않게 이 동작은 여기서 끝낸다.
                if (doing == Doing.MOVING) doing = Doing.DONE;
                break;
            case MotionEvent.ACTION_UP: up(e, true); break;
            case MotionEvent.ACTION_CANCEL: up(e, false); break;
            default: break;
        }
        return true;
    }

    private void down(MotionEvent e) {
        stopTimers();
        // 화면 갱신을 기다리지 않고 손가락 신호를 바로 받는다.
        requestUnbufferedDispatch(e);
        listener.hold(true);
        startX = lastX = stepX = e.getX();
        startY = lastY = stepY = e.getY();
        downAt = lastAt = e.getEventTime();
        twoFingers = false;
        velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
        onStrip = mode == Mode.TOUCH && startX > getWidth() - STRIP * dp;
        if (mode == Mode.ARROWS) {
            held = zone(startX, startY);
            doing = Doing.KEY;
            if (held.equals("O")) postDelayed(longPress, LONG_MS);
            else { sendKey(); postDelayed(repeat, REPEAT_AFTER_MS); }
        } else {
            doing = Doing.WAITING;
            boolean afterTap = canDrag && mode == Mode.TOUCH && !onStrip && downAt - tapAt < DRAG_AFTER_TAP_MS;
            if (afterTap) postDelayed(dragStart, DRAG_HOLD_MS);
            else if (!onStrip) postDelayed(longPress, LONG_MS);
        }
        invalidate();
    }

    private void secondFinger(MotionEvent e) {
        if (mode == Mode.ARROWS || doing == Doing.DRAGGING || doing == Doing.DONE) return;
        removeCallbacks(longPress);
        removeCallbacks(dragStart);
        twoFingers = true;
        doing = Doing.WAITING;
        startX = stepX = e.getX();
        startY = stepY = e.getY();
    }

    private void moved(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        boolean scrolls = mode == Mode.MOTION || onStrip || twoFingers;
        if (doing == Doing.WAITING) {
            float far = (float) Math.hypot(x - startX, y - startY);
            if (far < (scrolls ? SCROLL_SLOP : SLOP) * dp) return;
            removeCallbacks(longPress);
            removeCallbacks(dragStart);
            if (scrolls) {
                doing = Doing.SCROLLING;
                vertical = onStrip || Math.abs(y - startY) >= Math.abs(x - startX);
                stepX = x;
                stepY = y;
                listener.scroll(direction(vertical ? y - startY : x - startX));
            } else {
                // 여기까지 온 거리는 버려야 톡 칠 때 포인터가 튀지 않는다.
                doing = Doing.MOVING;
                listener.moveStart();
                lastX = x;
                lastY = y;
                lastAt = e.getEventTime();
            }
            return;
        }
        if (doing == Doing.SCROLLING) scrollTo(x, y);
        else if (doing == Doing.MOVING || doing == Doing.DRAGGING) {
            for (int i = 0; i < e.getHistorySize(); i++) moveTo(e.getHistoricalX(i), e.getHistoricalY(i), e.getHistoricalEventTime(i));
            moveTo(x, y, e.getEventTime());
        }
    }

    private void moveTo(float x, float y, long t) {
        if (t <= lastAt) return;
        listener.move((x - lastX) / dp, (y - lastY) / dp, (t - lastAt) / 1000f);
        lastX = x;
        lastY = y;
        lastAt = t;
    }

    private void scrollTo(float x, float y) {
        float d = vertical ? y - stepY : x - stepX;
        float step = vertical ? scrollStep : Math.max(scrollStep, 48 * dp);
        while (Math.abs(d) >= step) {
            listener.scroll(direction(d));
            float s = Math.signum(d) * step;
            d -= s;
            if (vertical) stepY += s; else stepX += s;
        }
    }

    private void up(MotionEvent e, boolean normal) {
        stopTimers();
        boolean quick = e.getEventTime() - downAt < TAP_MS;
        if (doing == Doing.DRAGGING) listener.drag(false);
        else if (normal && doing == Doing.SCROLLING) startFling();
        else if (normal && doing == Doing.WAITING && twoFingers) { if (quick) listener.back(); }
        else if (normal && doing == Doing.WAITING && !onStrip) { listener.tap(); tapAt = e.getEventTime(); }
        else if (normal && doing == Doing.KEY && held.equals("O")) listener.tap();
        if (velocity != null) velocity.recycle();
        velocity = null;
        held = null;
        doing = Doing.NOTHING;
        listener.hold(false);
        invalidate();
    }

    /** 폰 화면을 미는 것처럼, 위로 밀면 아래 내용이 나온다. */
    private String direction(float d) { return vertical ? (d < 0 ? "D" : "U") : (d < 0 ? "R" : "L"); }

    private void startFling() {
        if (!vertical || velocity == null) return;
        velocity.computeCurrentVelocity(1000);
        float v = velocity.getYVelocity();
        flingLeft = Math.min(14, (int) (Math.abs(v) / dp / 220));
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
        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        if (mode == Mode.ARROWS) { drawArrows(c, cx, cy); return; }
        boolean strip = mode == Mode.TOUCH;
        clip.reset();
        clip.addRoundRect(0, 0, w, h, 28 * dp, 28 * dp, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(doing == Doing.DRAGGING || (mode == Mode.MOTION && doing != Doing.NOTHING) ? pressedFace : face);
        if (strip) {
            float sx = w - STRIP * dp;
            paint.setColor(pressedFace);
            c.drawRect(sx, 0, w, h, paint);
            triangle(c, sx + STRIP * dp / 2, 34 * dp, 7 * dp, false, dim);
            triangle(c, sx + STRIP * dp / 2, h - 34 * dp, 7 * dp, true, dim);
            cx = sx / 2;
        }
        c.restore();
        label(c, strip ? "밀어서 이동 · 톡 눌러 선택" : "폰을 움직여 이동 · 톡 눌러 선택", cx, cy + 5 * dp, 14, dim);
    }

    private void drawArrows(Canvas c, float cx, float cy) {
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
            triangle(c, cx, cy - r * 0.72f, 11 * dp, false, ink);
            c.restore();
        }
        paint.setColor("O".equals(held) ? face : pressedFace);
        c.drawCircle(cx, cy, r * CENTER, paint);
        label(c, "확인", cx, cy + 6 * dp, 18, ink);
    }

    private void triangle(Canvas c, float x, float y, float s, boolean down, int color) {
        float f = down ? -1 : 1;
        arrow.reset();
        arrow.moveTo(x, y - f * s * 0.6f);
        arrow.lineTo(x + s, y + f * s * 0.6f);
        arrow.lineTo(x - s, y + f * s * 0.6f);
        arrow.close();
        paint.setColor(color);
        c.drawPath(arrow, paint);
    }

    private void label(Canvas c, String s, float x, float y, int sp, int color) {
        text.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
        text.setColor(color);
        c.drawText(s, x, y, text);
    }
}
