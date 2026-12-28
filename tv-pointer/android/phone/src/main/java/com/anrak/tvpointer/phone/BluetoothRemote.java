package com.anrak.tvpointer.phone;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** 폰을 블루투스 마우스·키보드로 보이게 한다. 티비에 앱이 없어도 된다. */
@SuppressLint("MissingPermission") // 화면(MainActivity)에서 권한을 받은 뒤에만 만든다.
final class BluetoothRemote implements Remote {
    private static final byte MOUSE = 1, KEYS = 2, MEDIA = 3;
    /** 가로 폭 1을 마우스 몇 칸으로 볼지. */
    private static final float COUNTS = 1920;

    private static final byte[] DESCRIPTOR = bytes(
            // 마우스: 버튼 3개, x·y 16비트, 휠
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE, 0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x03,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06,
            0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
            0xC0, 0xC0,
            // 키보드
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYS,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x03,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            // 음량·재생·홈·뒤로
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, MEDIA,
            0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
            0xC0);

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final BluetoothDevice target;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private BluetoothHidDevice hid;
    private BluetoothDevice connected;
    /** 끌기 중이면 1(왼쪽 버튼), 아니면 0 */
    private int buttons;
    private float restX, restY;
    private long lastMove;
    private boolean closed;

    /** target이 null이면 티비가 먼저 연결해 오기를 기다린다. */
    BluetoothRemote(Context c, BluetoothAdapter adapter, BluetoothDevice target, Listener listener) {
        context = c.getApplicationContext();
        this.adapter = adapter;
        this.target = target;
        this.listener = listener;
        listener.status("블루투스 준비 중…", false);
        if (!adapter.getProfileProxy(context, service, BluetoothProfile.HID_DEVICE))
            listener.status("이 폰은 블루투스 리모컨 기능을 지원하지 않아요. 와이파이로 연결해 주세요.", false);
    }

    private final BluetoothProfile.ServiceListener service = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (closed) { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy); return; }
            hid = (BluetoothHidDevice) proxy;
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                    "TV Remote", "Motion remote", "ANRAK", BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR);
            if (!hid.registerApp(sdp, null, null, ui::post, callback))
                listener.status("블루투스 리모컨으로 등록하지 못했어요. 와이파이로 연결해 주세요.", false);
        }
        @Override public void onServiceDisconnected(int profile) {
            hid = null;
            connected = null;
            if (!closed) listener.status("블루투스가 꺼졌어요.", false);
        }
    };

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice device, boolean registered) {
            if (closed || hid == null || !registered) return;
            if (target == null) {
                listener.status("티비의 블루투스 추가 화면에서 이 폰을 골라 주세요.", false);
            } else {
                listener.status(name(target) + " 연결 중…", false);
                hid.connect(target);
            }
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (closed) return;
            if (state == BluetoothProfile.STATE_CONNECTED) {
                connected = device;
                listener.status(name(device) + " 연결됨", true);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                connected = null;
                listener.status("연결이 안 돼요. 티비에서 이 폰을 지우고 다시 짝을 맺어 보세요.", false);
            }
        }
    };

    /** 지금 연결된 티비 주소. 없으면 null. */
    String connectedAddress() { return connected == null ? null : connected.getAddress(); }

    static String name(BluetoothDevice d) { return d.getName() == null ? d.getAddress() : d.getName(); }

    @Override public void move(float dx, float dy) {
        long now = SystemClock.uptimeMillis();
        float dt = Math.max(5, Math.min(50, now - lastMove)) / 1000f;
        lastMove = now;
        float k = (float) MouseCurve.correction(Math.hypot(dx, dy) * COUNTS / dt);
        dx *= k;
        dy *= k;
        // 정수로 잘린 나머지를 모아 두어 느린 움직임도 놓치지 않는다.
        restX += dx * COUNTS;
        restY += dy * COUNTS;
        int ix = clamp((int) restX), iy = clamp((int) restY);
        if (ix == 0 && iy == 0) return;
        restX -= ix;
        restY -= iy;
        mouse(buttons, ix, iy, 0);
    }

    private static int clamp(int v) { return Math.max(-2000, Math.min(2000, v)); }

    @Override public void send(String cmd, String arg) {
        switch (cmd) {
            case "c": mouse(1, 0, 0, 0); ui.postDelayed(() -> mouse(buttons, 0, 0, 0), 30); break;
            case "l": mouse(1, 0, 0, 0); ui.postDelayed(() -> mouse(0, 0, 0, 0), 800); break;
            case "s": scroll(arg); break;
            case "z": break; // 마우스는 절대 위치를 몰라 가운데로 보낼 수 없다.
            case "b": media(0x224); break;
            case "h": media(0x223); break;
            case "u": media(0xE9); break;
            case "d": media(0xEA); break;
            case "q": media(0xE2); break;
            case "y": media(0xCD); break;
            case "U": key(0x52); break;
            case "D": key(0x51); break;
            case "L": key(0x50); break;
            case "R": key(0x4F); break;
            case "O": key(0x28); break;
            case "m1": buttons = 1; mouse(1, 0, 0, 0); break;
            case "m0": buttons = 0; mouse(0, 0, 0, 0); break;
            case "t": type(arg); break;
            case "bs": stroke(KeyText.BACKSPACE); break;
            case "en": stroke(KeyText.ENTER); break;
            case "ko": stroke(KeyText.RIGHT_ALT << 8); break;
            case "P": key(0x28, 800); break;
            default: break;
        }
    }

    private void scroll(String dir) {
        if (dir.equals("U")) mouse(0, 0, 0, 1);
        else if (dir.equals("D")) mouse(0, 0, 0, -1);
        else key(dir.equals("L") ? 0x50 : 0x4F);
    }

    private void mouse(int buttons, int x, int y, int wheel) {
        report(MOUSE, bytes(buttons, x, x >> 8, y, y >> 8, wheel));
    }

    private void key(int usage) { key(usage, 30); }

    private void key(int usage, long holdMs) {
        report(KEYS, bytes(0, 0, usage, 0, 0, 0, 0, 0));
        ui.postDelayed(() -> report(KEYS, new byte[8]), holdMs);
    }

    // 글자는 순서대로 하나씩 눌렀다 뗀다. 한꺼번에 보내면 티비가 빠뜨린다.
    private static final int STROKE_MS = 14;
    private final java.util.ArrayDeque<Integer> strokes = new java.util.ArrayDeque<>();

    private void type(String text) {
        for (char c : KeyText.qwerty(text).toCharArray()) {
            int k = KeyText.key(c);
            if (k >= 0) stroke(k);
        }
    }

    private void stroke(int k) {
        strokes.add(k);
        if (strokes.size() == 1) nextStroke();
    }

    private void nextStroke() {
        Integer k = strokes.peek();
        if (k == null) return;
        report(KEYS, bytes(k >> 8, 0, k & 0xFF, 0, 0, 0, 0, 0));
        ui.postDelayed(() -> {
            report(KEYS, new byte[8]);
            ui.postDelayed(() -> { strokes.poll(); nextStroke(); }, STROKE_MS);
        }, STROKE_MS);
    }

    private void media(int usage) {
        report(MEDIA, bytes(usage, usage >> 8));
        ui.postDelayed(() -> report(MEDIA, new byte[2]), 40);
    }

    private void report(byte id, byte[] data) {
        if (hid != null && connected != null) hid.sendReport(connected, id, data);
    }

    @Override public void close() {
        closed = true;
        if (hid == null) return;
        if (connected != null) hid.disconnect(connected);
        hid.unregisterApp();
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        hid = null;
    }
}
