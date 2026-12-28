package com.anrak.tvpointer.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.AudioManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;

/** 폰 신호를 받아 포인터를 그리고 그 자리를 눌러 주는 서비스. */
public final class PointerService extends AccessibilityService implements Protocol.Handler {
    private static final String TAG = "TvPointer";
    private static final long HIDE_AFTER_MS = 5000;
    private static final int MAX_NODES = 4000;

    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object moveLock = new Object();
    private float pendingX, pendingY;
    private boolean framePosted;

    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private PointerView pointer;
    private int width, height;
    private float x, y;
    private int visited;

    private volatile DatagramSocket socket;
    private NsdManager nsd;
    private NsdManager.RegistrationListener nsdListener;

    @Override protected void onServiceConnected() {
        stop();
        wm = getSystemService(WindowManager.class);
        readScreenSize();
        x = width / 2f;
        y = height / 2f;
        int size = Math.max(32, Math.round(height * 0.05f));
        lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.windowAnimations = 0;
        pointer = new PointerView(this);
        pointer.setVisibility(View.GONE);
        place();
        wm.addView(pointer, lp);
        startServer();
        advertise();
        running = true;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        stop();
        super.onDestroy();
    }

    private void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        DatagramSocket s = socket;
        socket = null;
        if (s != null) s.close();
        if (nsdListener != null) {
            try { nsd.unregisterService(nsdListener); } catch (IllegalArgumentException ignored) { }
            nsdListener = null;
        }
        if (pointer != null) {
            wm.removeView(pointer);
            pointer = null;
        }
    }

    // ---- 통신 ----

    private void startServer() {
        final DatagramSocket s;
        try {
            s = new DatagramSocket(Protocol.PORT);
        } catch (IOException e) {
            Log.e(TAG, "포트를 열지 못함, 5초 뒤 다시 시도", e);
            main.postDelayed(this::startServer, 5000);
            return;
        }
        socket = s;
        final Protocol protocol = new Protocol(Pairing.code(this), Build.MODEL, this);
        Thread t = new Thread(() -> {
            byte[] buf = new byte[4096];
            while (socket == s) {
                try {
                    DatagramPacket in = new DatagramPacket(buf, buf.length);
                    s.receive(in);
                    String text = new String(buf, 0, in.getLength(), StandardCharsets.UTF_8);
                    String reply = protocol.receive(in.getAddress().getHostAddress(), text, SystemClock.elapsedRealtime());
                    if (reply != null) {
                        byte[] out = reply.getBytes(StandardCharsets.UTF_8);
                        s.send(new DatagramPacket(out, out.length, in.getSocketAddress()));
                    }
                } catch (IOException e) {
                    if (socket != s) return;
                    Log.w(TAG, "수신 오류", e);
                    SystemClock.sleep(200);
                }
            }
        }, "tv-pointer-udp");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private void advertise() {
        nsd = getSystemService(NsdManager.class);
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(Build.MODEL);
        info.setServiceType("_tvpointer._udp.");
        info.setPort(Protocol.PORT);
        nsdListener = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo i, int code) { Log.w(TAG, "자동 찾기 등록 실패 " + code); }
            @Override public void onUnregistrationFailed(NsdServiceInfo i, int code) { }
            @Override public void onServiceRegistered(NsdServiceInfo i) { }
            @Override public void onServiceUnregistered(NsdServiceInfo i) { }
        };
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, nsdListener);
    }

    // ---- 포인터 ----

    @Override public void move(float dx, float dy) {
        synchronized (moveLock) {
            pendingX += dx;
            pendingY += dy;
            if (framePosted) return;
            framePosted = true;
        }
        main.post(() -> Choreographer.getInstance().postFrameCallback(t -> applyMove()));
    }

    private void applyMove() {
        float dx, dy;
        synchronized (moveLock) {
            dx = pendingX;
            dy = pendingY;
            pendingX = pendingY = 0;
            framePosted = false;
        }
        if (pointer == null) return;
        // 폰은 화면 가로 폭을 1로 보고 보낸다.
        x = Math.max(0, Math.min(width - 1, x + dx * width));
        y = Math.max(0, Math.min(height - 1, y + dy * width));
        show();
    }

    private void readScreenSize() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        width = m.widthPixels;
        height = m.heightPixels;
    }

    private void place() {
        lp.x = Math.round(x - lp.width * PointerView.HOT);
        lp.y = Math.round(y - lp.height * PointerView.HOT);
    }

    private final Runnable hide = () -> { if (pointer != null) pointer.setVisibility(View.GONE); };

    private void show() {
        if (pointer.getVisibility() != View.VISIBLE) readScreenSize();
        place();
        pointer.setVisibility(View.VISIBLE);
        wm.updateViewLayout(pointer, lp);
        main.removeCallbacks(hide);
        main.postDelayed(hide, HIDE_AFTER_MS);
    }

    // ---- 버튼 ----

    @Override public void command(String cmd, String a1, String a2) {
        main.post(() -> { if (pointer != null) run(cmd, a1); });
    }

    private void run(String cmd, String arg) {
        switch (cmd) {
            case "c": show(); pointer.press(); click(false); break;
            case "l": show(); pointer.press(); click(true); break;
            case "z": x = width / 2f; y = height / 2f; show(); break;
            case "s": show(); scroll(arg); break;
            case "b": performGlobalAction(GLOBAL_ACTION_BACK); break;
            case "h": home(); break;
            case "r": performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case "u": volume(AudioManager.ADJUST_RAISE); break;
            case "d": volume(AudioManager.ADJUST_LOWER); break;
            case "q": volume(AudioManager.ADJUST_TOGGLE_MUTE); break;
            case "y": media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); break;
            case "t": type(arg); break;
            default: Log.w(TAG, "모르는 명령 " + cmd);
        }
    }

    /** 안드로이드 8 티비에서는 접근성의 홈 동작이 먹지 않아 홈 화면을 직접 연다. */
    private void home() {
        if (Build.VERSION.SDK_INT >= 29) { performGlobalAction(GLOBAL_ACTION_HOME); return; }
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void volume(int direction) {
        getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
    }

    private void media(int key) {
        AudioManager am = getSystemService(AudioManager.class);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    private void click(boolean isLong) {
        // 티비 앱은 터치를 모르는 경우가 많아 버튼에 직접 '눌림'을 전하고, 안 되면 터치로 누른다.
        AccessibilityNodeInfo n = nodeUnderPointer(isLong ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK);
        if (n != null && !n.isEditable()
                && n.performAction(isLong ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK)) return;
        Path p = new Path();
        p.moveTo(x, y);
        gesture(p, isLong ? 800 : 60);
    }

    /** 방향은 내용을 넘기는 쪽: U 위, D 아래, L 왼쪽, R 오른쪽. */
    private void scroll(String dir) {
        boolean forward = dir.equals("D") || dir.equals("R");
        boolean horizontal = dir.equals("L") || dir.equals("R");
        float len = (horizontal ? width : height) * 0.3f * (forward ? -1 : 1);
        float sx = x, sy = y;
        if (horizontal) sx = clampStart(x, len, width); else sy = clampStart(y, len, height);
        Path p = new Path();
        p.moveTo(sx, sy);
        p.lineTo(horizontal ? sx + len : sx, horizontal ? sy : sy + len);
        gesture(p, 160);
    }

    /** 밀기 동작의 시작과 끝이 화면 안에 들어오게 시작점을 옮긴다. */
    private static float clampStart(float at, float len, int size) {
        float lo = 2 + Math.max(0, -len), hi = size - 2 - Math.max(0, len);
        return Math.max(lo, Math.min(hi, at));
    }

    private void gesture(Path p, long ms) {
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null);
    }

    private void type(String base64) {
        String text;
        try { text = new String(Base64.decode(base64, Base64.DEFAULT), StandardCharsets.UTF_8); }
        catch (IllegalArgumentException e) { return; }
        AccessibilityNodeInfo n = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (n == null || !n.isEditable()) return;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    private AccessibilityNodeInfo nodeUnderPointer(int action) {
        Rect r = new Rect();
        int px = Math.round(x), py = Math.round(y);
        for (AccessibilityWindowInfo w : getWindows()) { // 위에 있는 창부터
            if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            w.getBoundsInScreen(r);
            if (!r.contains(px, py)) continue;
            visited = 0;
            return find(w.getRoot(), px, py, action, r);
        }
        return null;
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo n, int px, int py, int action, Rect r) {
        if (n == null || ++visited > MAX_NODES || !n.isVisibleToUser()) return null;
        n.getBoundsInScreen(r);
        if (!r.contains(px, py)) return null;
        for (int i = n.getChildCount() - 1; i >= 0; i--) {
            AccessibilityNodeInfo hit = find(n.getChild(i), px, py, action, r);
            if (hit != null) return hit;
        }
        boolean can = action == AccessibilityNodeInfo.ACTION_CLICK ? n.isClickable() : n.isLongClickable();
        return can && n.isEnabled() ? n : null;
    }
}
