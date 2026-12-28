package com.anrak.tvpointer.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/** 연결 번호와 켜짐 여부를 보여 주는 화면. */
public final class MainActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView state, address;
    private Button settings;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(0xFF16181C);
        text(v, "티비 포인터", 22, 0xFFB8BEC8);
        state = text(v, "", 24, Color.WHITE);
        text(v, "폰에 입력할 번호", 18, 0xFFB8BEC8);
        TextView code = text(v, Pairing.code(this), 56, Color.WHITE);
        code.setLetterSpacing(0.15f);
        address = text(v, "", 18, 0xFFB8BEC8);
        settings = new Button(this);
        settings.setText("접근성 설정 열기");
        settings.setOnClickListener(x -> openSettings());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = 40;
        v.addView(settings, p);
        setContentView(v);
    }

    private TextView text(LinearLayout parent, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 10, 0, 10);
        parent.addView(t);
        return t;
    }

    private void openSettings() {
        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            boolean on = PointerService.running;
            state.setText(on ? "켜져 있어요. 폰에서 연결하세요." : "접근성 설정에서 '티비 포인터'를 켜 주세요.");
            address.setText("주소 " + ip());
            main.postDelayed(this, 1000);
        }
    };

    @Override protected void onResume() { super.onResume(); refresh.run(); settings.requestFocus(); }
    @Override protected void onPause() { main.removeCallbacks(refresh); super.onPause(); }

    private static String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
        } catch (SocketException ignored) { }
        return "(와이파이 연결 안 됨)";
    }
}
