package com.anrak.tvpointer.phone;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** 리모컨 화면. */
@SuppressLint({"MissingPermission", "ClickableViewAccessibility"})
public final class MainActivity extends Activity implements SensorEventListener {
    private static final int BG = 0xFF16181C, KEY = 0xFF272A31, DIM = 0xFFB8BEC8, ACCENT = 0xFFE0245E;
    private static final int KEY_DOWN = 0xFF3A3F4A;
    private static final int SETTLE_MS = 100, REPEAT_AFTER_MS = 400, REPEAT_MS = 130;
    /** 이동을 모아 보내는 간격. 너무 자주 보내면 블루투스가 밀려 늦게 따라온다. */
    private static final int SEND_MS = 11;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final PointerMath math = new PointerMath();
    private final TouchMath touch = new TouchMath();
    private final float[] up = {0, 0, 1};
    private SharedPreferences prefs;
    private SensorManager sensors;
    private Remote remote;
    private boolean linked, frozen, sensing;
    private PadView.Mode mode = PadView.Mode.TOUCH;
    private float moveX, moveY;
    private long movedAt;
    private long lastGyro;
    private float sensitivity;
    private TextView status;
    private final java.util.EnumMap<PadView.Mode, TextView> tabs = new java.util.EnumMap<>(PadView.Mode.class);
    private PadView pad;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("remote", MODE_PRIVATE);
        sensors = getSystemService(SensorManager.class);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(build());
    }

    @Override protected void onStart() {
        super.onStart();
        connectSaved();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        sense();
    }

    private boolean resumed;

    /** 자이로는 모션 방식일 때만 켠다. */
    private void sense() {
        boolean want = resumed && mode == PadView.Mode.MOTION;
        if (want == sensing) return;
        sensing = want;
        if (!want) { sensors.unregisterListener(this); return; }
        lastGyro = 0;
        math.reset();
        sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE), 5_000);
        sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GRAVITY), 20_000);
    }

    @Override protected void onPause() {
        resumed = false;
        sense();
        super.onPause();
    }

    @Override protected void onStop() {
        disconnect();
        super.onStop();
    }

    // ---- 움직임 ----

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_GRAVITY) {
            System.arraycopy(e.values, 0, up, 0, 3);
            return;
        }
        float dt = lastGyro == 0 ? 0 : (e.timestamp - lastGyro) * 1e-9f;
        lastGyro = e.timestamp;
        boolean moved = math.step(e.values[0], e.values[1], e.values[2], up[0], up[1], up[2], dt, sensitivity);
        if (!moved || !linked || frozen) return;
        math.sent(math.dx, math.dy);
        nudge(math.dx, math.dy);
    }

    /** 이동을 모아서 일정한 간격으로 보낸다. 남은 이동도 빠뜨리지 않는다. */
    private void nudge(float dx, float dy) {
        moveX += dx;
        moveY += dy;
        long wait = movedAt + SEND_MS - SystemClock.uptimeMillis();
        main.removeCallbacks(flush);
        if (wait <= 0) flushMoves(); else main.postDelayed(flush, wait);
    }

    private final Runnable flush = this::flushMoves;

    private void flushMoves() {
        main.removeCallbacks(flush);
        if (remote != null && linked && (moveX != 0 || moveY != 0)) {
            remote.move(moveX, moveY);
            movedAt = SystemClock.uptimeMillis();
        }
        moveX = moveY = 0;
    }

    private final Runnable unfreeze = () -> frozen = false;

    /** 버튼을 만지는 동안 포인터를 세우고, 손을 대면서 밀린 만큼 되돌린다. */
    private void hold(boolean down) {
        main.removeCallbacks(unfreeze);
        if (!down) { main.postDelayed(unfreeze, SETTLE_MS); return; }
        if (!frozen && sensing) {
            flushMoves();
            if (math.rewind()) nudge(math.dx, math.dy);
        }
        frozen = true;
    }

    // ---- 화면 ----

    /**
     * 한 손으로 쥐고 엄지로 쓰는 배치. 자주 쓰는 판과 뒤로·홈을 아래에, 가끔 쓰는 것을 위에 둔다.
     */
    private View build() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(8), dp(16), dp(16));

        LinearLayout top = row();
        status = label("연결할 티비를 골라 주세요", 14, DIM);
        status.setMaxLines(2);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        View settings = icon(R.drawable.ic_settings, "설정", null);
        settings.setOnClickListener(v -> showSettings());
        top.addView(settings, new LinearLayout.LayoutParams(dp(52), dp(48)));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        root.addView(keys(icon(R.drawable.ic_mute, "음소거", "q"), icon(R.drawable.ic_vol_down, "음량 작게", "d"),
                icon(R.drawable.ic_vol_up, "음량 크게", "u"), icon(R.drawable.ic_play, "재생·멈춤", "y"), keyboard()), size(64, 8));

        LinearLayout modes = row();
        modes.addView(tab("터치패드", PadView.Mode.TOUCH), weight(1));
        modes.addView(tab("방향키", PadView.Mode.ARROWS), weight(1));
        modes.addView(tab("모션", PadView.Mode.MOTION), weight(1));
        root.addView(modes, size(52, 12));

        pad = new PadView(this, KEY, KEY_DOWN, Color.WHITE, DIM, new PadView.Listener() {
            @Override public void hold(boolean down) { MainActivity.this.hold(down); }
            @Override public void moveStart() { touch.begin(); }
            @Override public void move(float x, float y, float dt) {
                touch.step(x, y, dt, sensitivity);
                nudge(touch.dx, touch.dy);
            }
            @Override public void tap() { flushMoves(); send(mode == PadView.Mode.ARROWS ? "O" : "c", ""); }
            @Override public void longPress() { flushMoves(); send(mode == PadView.Mode.ARROWS ? "P" : "l", ""); }
            @Override public void drag(boolean down) { flushMoves(); send(down ? "m1" : "m0", ""); }
            @Override public void back() { send("b", ""); }
            @Override public void scroll(String dir) { send("s", dir); }
            @Override public void key(String dir) { send(dir, ""); }
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, 0, 1);
        pp.setMargins(dp(4), dp(12), dp(4), 0);
        root.addView(pad, pp);

        root.addView(keys(wide(R.drawable.ic_back, "뒤로", "b"), wide(R.drawable.ic_home, "홈", "h")), size(80, 12));
        setMode(PadView.Mode.valueOf(prefs.getString("pad", "TOUCH")));
        return root;
    }

    private void setMode(PadView.Mode m) {
        mode = m;
        prefs.edit().putString("pad", m.name()).apply();
        sensitivity = prefs.getFloat(speedKey(), 1);
        pad.setMode(m);
        sense();
        tabs.forEach((k, t) -> {
            boolean picked = k == m;
            t.setTextColor(picked ? BG : DIM);
            ((GradientDrawable) ((RippleDrawable) t.getBackground()).getDrawable(0)).setColor(picked ? Color.WHITE : KEY);
            t.setSelected(picked);
        });
    }

    /** 빠르기는 터치패드와 모션을 따로 기억한다. */
    private String speedKey() { return mode == PadView.Mode.MOTION ? "speed" : "speed_touch"; }

    private void showSettings() {
        new AlertDialog.Builder(this).setTitle("설정")
                .setItems(new String[]{"연결 바꾸기", "포인터 빠르기"}, (d, i) -> {
                    if (i == 0) chooseConnection(); else askSensitivity();
                }).show();
    }

    /** 폰 옆면 음량 버튼도 티비 음량으로 쓴다. */
    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (linked && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            send(code == KeyEvent.KEYCODE_VOLUME_UP ? "u" : "d", "");
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private void send(String cmd, String arg) {
        if (remote == null || !linked) { toastStatus(); return; }
        buzz(cmd.equals("s") ? 6 : cmd.equals("l") || cmd.equals("m1") ? 28 : 14);
        remote.send(cmd, arg);
    }

    private void buzz(int ms) {
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private void toastStatus() {
        status.setTextColor(ACCENT);
        main.postDelayed(() -> status.setTextColor(linked ? Color.WHITE : DIM), 500);
    }

    // ---- 연결 ----

    private void onStatus(String text, boolean ok) {
        if (ok && !linked) lastGyro = 0;
        linked = ok;
        // 티비가 먼저 연결해 온 경우에도 다음부터 바로 연결되게 기억한다.
        if (ok && remote instanceof BluetoothRemote)
            prefs.edit().putString("mode", "bt").putString("device", ((BluetoothRemote) remote).connectedAddress()).apply();
        status.setText(text);
        status.setTextColor(ok ? Color.WHITE : DIM);
    }

    private void disconnect() {
        if (remote != null) remote.close();
        remote = null;
        linked = false;
    }

    private void connectSaved() {
        String mode = prefs.getString("mode", "");
        if (mode.equals("wifi")) connectWifi(prefs.getString("host", ""), prefs.getString("code", ""));
        else if (mode.equals("bt") && bluetoothReady(false)) connectBluetooth(prefs.getString("device", null));
        else chooseConnection();
    }

    private void chooseConnection() {
        new AlertDialog.Builder(this)
                .setTitle("연결 방법")
                .setItems(new String[]{"와이파이 (티비에 '티비 포인터' 앱 설치)", "블루투스 (티비에 설치 없이)"},
                        (d, i) -> { if (i == 0) findTv(); else if (bluetoothReady(true)) chooseBluetooth(); })
                .show();
    }

    private void connectWifi(String host, String code) {
        disconnect();
        // 방향키와 끌기는 티비 앱이 아직 받지 못한다.
        tabs.get(PadView.Mode.ARROWS).setVisibility(View.GONE);
        if (mode == PadView.Mode.ARROWS) setMode(PadView.Mode.TOUCH);
        pad.setOptions(44, false);
        prefs.edit().putString("mode", "wifi").putString("host", host).putString("code", code).apply();
        remote = new WifiRemote(host, code, this::onStatus);
    }

    /** 같은 와이파이의 티비를 찾아 주소를 채워 준다. 못 찾으면 직접 넣는다. */
    private void findTv() {
        LinearLayout v = column();
        v.setPadding(dp(24), dp(8), dp(24), 0);
        TextView hint = label("티비를 찾는 중…", 14, DIM);
        EditText host = new EditText(this);
        host.setHint("티비 주소 (예: 192.168.0.10)");
        host.setInputType(InputType.TYPE_CLASS_PHONE);
        host.setText(prefs.getString("host", ""));
        EditText code = new EditText(this);
        code.setHint("티비에 보이는 번호 6자리");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        v.addView(hint);
        v.addView(host);
        v.addView(code);

        NsdManager nsd = getSystemService(NsdManager.class);
        NsdManager.DiscoveryListener found = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) {
                nsd.resolveService(s, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo i, int c) { }
                    @Override public void onServiceResolved(NsdServiceInfo i) {
                        main.post(() -> {
                            hint.setText(i.getServiceName() + " 찾음");
                            host.setText(i.getHost().getHostAddress());
                        });
                    }
                });
            }
            @Override public void onStartDiscoveryFailed(String t, int c) { main.post(() -> hint.setText("자동으로 못 찾았어요. 티비 화면의 주소를 넣어 주세요.")); }
            @Override public void onStopDiscoveryFailed(String t, int c) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onServiceLost(NsdServiceInfo s) { }
        };
        nsd.discoverServices("_tvpointer._udp.", NsdManager.PROTOCOL_DNS_SD, found);
        new AlertDialog.Builder(this).setTitle("와이파이로 연결").setView(v)
                .setPositiveButton("연결", (d, w) -> connectWifi(host.getText().toString().trim(), code.getText().toString().trim()))
                .setNegativeButton("취소", null)
                .setOnDismissListener(d -> { try { nsd.stopServiceDiscovery(found); } catch (IllegalArgumentException ignored) { } })
                .show();
    }

    private BluetoothAdapter adapter() { return getSystemService(BluetoothManager.class).getAdapter(); }

    private boolean bluetoothReady(boolean ask) {
        if (Build.VERSION.SDK_INT >= 31) {
            String[] need = {Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE};
            for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                if (ask) requestPermissions(need, 1);
                return false;
            }
        }
        BluetoothAdapter a = adapter();
        if (a != null && a.isEnabled()) return true;
        onStatus(a == null ? "이 폰에는 블루투스가 없어요." : "블루투스를 켜고 다시 눌러 주세요.", false);
        return false;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (bluetoothReady(false)) chooseBluetooth();
    }

    private void chooseBluetooth() {
        List<BluetoothDevice> devices = new ArrayList<>(adapter().getBondedDevices());
        List<String> names = new ArrayList<>();
        for (BluetoothDevice d : devices) names.add(BluetoothRemote.name(d));
        names.add("＋ 처음 연결 (티비에서 이 폰 찾기)");
        names.add("＋ 폰 블루투스 설정에서 티비 추가");
        new AlertDialog.Builder(this).setTitle("짝을 맺은 기기").setItems(names.toArray(new String[0]), (d, i) -> {
            if (i < devices.size()) connectBluetooth(devices.get(i).getAddress());
            else if (i == devices.size()) {
                connectBluetooth(null);
                open(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180));
            } else open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        }).show();
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { onStatus("이 폰에서는 열 수 없는 화면이에요.", false); }
    }

    private void connectBluetooth(String device) {
        disconnect();
        tabs.get(PadView.Mode.ARROWS).setVisibility(View.VISIBLE);
        pad.setOptions(20, true);
        remote = new BluetoothRemote(this, adapter(), device == null ? null : adapter().getRemoteDevice(device), this::onStatus);
    }

    // ---- 그 밖의 창 ----

    private View keyboard() {
        View v = icon(R.drawable.ic_keyboard, "글자 입력", null);
        v.setOnClickListener(x -> askText());
        return v;
    }

    /** 폰 키보드로 치고 티비로 보낸다. 창은 열어 둔 채 이어서 쓸 수 있다. */
    private void askText() {
        if (!linked) { toastStatus(); return; }
        boolean bluetooth = remote instanceof BluetoothRemote;
        LinearLayout v = column();
        v.setPadding(dp(20), dp(12), dp(20), dp(4));
        EditText t = new EditText(this);
        t.setHint("티비에서 입력칸을 먼저 고르세요");
        t.setSingleLine();
        t.setImeOptions(EditorInfo.IME_ACTION_SEND);
        Runnable submit = () -> {
            if (t.length() == 0) return;
            send("t", t.getText().toString());
            t.setText("");
        };
        t.setOnEditorActionListener((x, action, e) -> { submit.run(); return true; });
        v.addView(t);
        if (bluetooth) {
            LinearLayout keys = keys(textKey("한/영", "ko"), textKey("지우기", "bs"), textKey("엔터", "en"));
            v.addView(keys, size(56, 8));
            TextView note = label("한글이 영문으로 나오면 '한/영'을 누르고 다시 보내세요.", 13, DIM);
            note.setPadding(dp(4), dp(8), dp(4), 0);
            v.addView(note);
        }
        AlertDialog d = new AlertDialog.Builder(this).setView(v)
                .setPositiveButton("보내기", null).setNegativeButton("닫기", null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        // 글자를 치는 동안 포인터가 돌아다니지 않게 한다.
        hold(true);
        d.setOnDismissListener(x -> hold(false));
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> submit.run());
        t.requestFocus();
    }

    private TextView textKey(String name, String c) {
        TextView t = label(name, 15, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(face());
        t.setOnClickListener(v -> send(c, ""));
        return t;
    }

    private void askSensitivity() {
        SeekBar bar = new SeekBar(this);
        bar.setMax(25);
        bar.setProgress(Math.round(sensitivity * 10) - 5);
        bar.setPadding(dp(32), dp(24), dp(32), dp(24));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { sensitivity = (p + 5) / 10f; }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        new AlertDialog.Builder(this).setTitle("포인터 빠르기").setView(bar)
                .setPositiveButton("확인", null)
                .setOnDismissListener(d -> prefs.edit().putFloat(speedKey(), sensitivity).apply()).show();
    }

    // ---- 그리기 도우미 ----

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private LinearLayout.LayoutParams weight(float w) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, w);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        return p;
    }

    private LinearLayout.LayoutParams size(int height, int above) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(height));
        p.topMargin = dp(above);
        return p;
    }

    private LinearLayout keys(View... v) {
        LinearLayout r = row();
        for (View k : v) r.addView(k, weight(1));
        return r;
    }

    private TextView label(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private RippleDrawable face() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(KEY);
        bg.setCornerRadius(dp(18));
        return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), bg, null);
    }

    private TextView tab(String s, PadView.Mode m) {
        TextView t = label(s, 15, DIM);
        t.setGravity(Gravity.CENTER);
        t.setBackground(face());
        t.setOnClickListener(v -> setMode(m));
        tabs.put(m, t);
        return t;
    }

    private View icon(int drawable, String name, String c) {
        ImageView v = new ImageView(this);
        v.setImageResource(drawable);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(name);
        v.setBackground(face());
        if (c != null) press(v, c);
        return v;
    }

    /** 그림과 글자가 나란한 넓은 버튼. */
    private View wide(int drawable, String name, String c) {
        LinearLayout v = row();
        v.setGravity(Gravity.CENTER);
        ImageView i = new ImageView(this);
        i.setImageResource(drawable);
        v.addView(i);
        TextView t = label(name, 17, Color.WHITE);
        t.setPadding(dp(10), 0, 0, 0);
        v.addView(t);
        v.setContentDescription(name);
        v.setBackground(face());
        press(v, c);
        return v;
    }

    /** 대는 순간 보내서 반응이 빠르다. 음량은 누르고 있으면 계속 바뀐다. */
    private void press(View v, String c) {
        boolean repeats = c.equals("u") || c.equals("d");
        Runnable again = new Runnable() {
            @Override public void run() { send(c, ""); main.postDelayed(this, REPEAT_MS); }
        };
        v.setClickable(true);
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                x.setPressed(true);
                hold(true);
                send(c, "");
                if (repeats) main.postDelayed(again, REPEAT_AFTER_MS);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                x.setPressed(false);
                main.removeCallbacks(again);
                hold(false);
            }
            return true;
        });
    }
}
