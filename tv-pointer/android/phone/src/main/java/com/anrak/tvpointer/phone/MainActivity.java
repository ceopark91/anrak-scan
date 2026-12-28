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
import android.provider.Settings;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 리모컨 화면. */
@SuppressLint({"MissingPermission", "ClickableViewAccessibility"})
public final class MainActivity extends Activity implements SensorEventListener {
    private static final int BG = 0xFF16181C, KEY = 0xFF272A31, DIM = 0xFFB8BEC8, ACCENT = 0xFFE0245E;
    private static final int LONG_MS = 550, SETTLE_MS = 130, SCROLL_DP = 34;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final PointerMath math = new PointerMath();
    private final float[] up = {0, 0, 1};
    private SharedPreferences prefs;
    private SensorManager sensors;
    private Remote remote;
    private boolean linked, pointerOn = true, frozen;
    private long lastGyro;
    private float sensitivity;
    private TextView status, pointerKey;
    private LinearLayout arrows;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("remote", MODE_PRIVATE);
        sensitivity = prefs.getFloat("sensitivity", 1);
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
        lastGyro = 0;
        sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE), 10_000);
        sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GRAVITY), 20_000);
    }

    @Override protected void onPause() {
        sensors.unregisterListener(this);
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
        if (!linked || !pointerOn || frozen) return;
        if (math.step(e.values[0], e.values[1], e.values[2], up[0], up[1], up[2], dt, sensitivity))
            remote.move(math.dx, math.dy);
    }

    private final Runnable unfreeze = () -> frozen = false;

    // ---- 화면 ----

    private View build() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        int m = dp(16);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(m, in.getSystemWindowInsetTop() + dp(8), m, in.getSystemWindowInsetBottom() + dp(12));
            return in;
        });

        LinearLayout top = row();
        status = label("연결할 티비를 골라 주세요", 15, DIM);
        status.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(status, new LinearLayout.LayoutParams(0, dp(52), 1));
        top.addView(key("연결", v -> chooseConnection()), new LinearLayout.LayoutParams(dp(76), dp(48)));
        root.addView(top);

        LinearLayout mid = row();
        TextView ok = key("누르기", null);
        ok.setTextSize(22);
        ok.setOnTouchListener(this::onPress);
        mid.addView(ok, weight(3));
        TextView strip = key("▲\n\n밀어서\n넘기기\n\n▼", null);
        strip.setTextColor(DIM);
        strip.setOnTouchListener(new ScrollTouch());
        mid.addView(strip, weight(1));
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));

        arrows = row();
        for (String[] k : new String[][]{{"◀", "L"}, {"▲", "U"}, {"확인", "O"}, {"▼", "D"}, {"▶", "R"}}) arrows.addView(cmd(k[0], k[1]), weight(1));
        arrows.setVisibility(View.GONE);
        root.addView(arrows, new LinearLayout.LayoutParams(-1, dp(60)));

        root.addView(keys(cmd("뒤로", "b"), cmd("홈", "h"), cmd("재생·멈춤", "y")), new LinearLayout.LayoutParams(-1, dp(72)));
        root.addView(keys(cmd("음량 −", "d"), cmd("음소거", "q"), cmd("음량 +", "u")), new LinearLayout.LayoutParams(-1, dp(72)));
        pointerKey = key("", v -> { pointerOn = !pointerOn; showPointerKey(); });
        showPointerKey();
        root.addView(keys(pointerKey, key("글자 입력", v -> askText()), key("감도", v -> askSensitivity())), new LinearLayout.LayoutParams(-1, dp(64)));
        return root;
    }

    private void showPointerKey() {
        pointerKey.setText(pointerOn ? "포인터 켜짐" : "포인터 꺼짐");
        pointerKey.setTextColor(pointerOn ? Color.WHITE : DIM);
    }

    private boolean longSent;
    private final Runnable longPress = () -> { longSent = true; send("l", ""); };

    /** 누르는 순간 폰이 흔들려 포인터가 밀리지 않게, 손을 댄 동안 움직임을 멈춘다. */
    private boolean onPress(View v, MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            v.setPressed(true);
            main.removeCallbacks(unfreeze);
            frozen = true;
            longSent = false;
            main.postDelayed(longPress, LONG_MS);
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            v.setPressed(false);
            main.removeCallbacks(longPress);
            if (a == MotionEvent.ACTION_UP && !longSent) send("c", "");
            main.postDelayed(unfreeze, SETTLE_MS);
        }
        return true;
    }

    private final class ScrollTouch implements View.OnTouchListener {
        private float x, y;
        @Override public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                x = e.getX();
                y = e.getY();
                main.removeCallbacks(unfreeze);
                frozen = true;
            } else if (a == MotionEvent.ACTION_MOVE) {
                float dx = e.getX() - x, dy = e.getY() - y;
                if (Math.max(Math.abs(dx), Math.abs(dy)) < dp(SCROLL_DP)) return true;
                // 폰 화면을 미는 것처럼, 위로 밀면 아래 내용이 나온다.
                if (Math.abs(dy) >= Math.abs(dx)) send("s", dy < 0 ? "D" : "U"); else send("s", dx < 0 ? "R" : "L");
                x = e.getX();
                y = e.getY();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                main.postDelayed(unfreeze, SETTLE_MS);
            }
            return true;
        }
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
        getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        remote.send(cmd, arg);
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
        arrows.setVisibility(View.GONE);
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
        arrows.setVisibility(View.VISIBLE);
        remote = new BluetoothRemote(this, adapter(), device == null ? null : adapter().getRemoteDevice(device), this::onStatus);
    }

    // ---- 그 밖의 창 ----

    private void askText() {
        if (!(remote instanceof WifiRemote)) { onStatus("글자 입력은 와이파이 연결에서만 돼요.", linked); return; }
        EditText t = new EditText(this);
        t.setHint("티비 입력칸을 먼저 선택해 주세요");
        new AlertDialog.Builder(this).setTitle("글자 입력").setView(t)
                .setPositiveButton("보내기", (d, w) -> send("t", Base64.encodeToString(t.getText().toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP)))
                .setNegativeButton("취소", null).show();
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
                .setOnDismissListener(d -> prefs.edit().putFloat("sensitivity", sensitivity).apply()).show();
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

    private TextView cmd(String s, String c) { return key(s, v -> send(c, "")); }

    private TextView key(String s, View.OnClickListener click) {
        TextView t = label(s, 16, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(KEY);
        bg.setCornerRadius(dp(12));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), bg, null));
        t.setClickable(true);
        if (click != null) t.setOnClickListener(click);
        return t;
    }
}
