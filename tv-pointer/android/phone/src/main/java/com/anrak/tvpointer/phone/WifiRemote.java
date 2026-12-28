package com.anrak.tvpointer.phone;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** 티비 포인터 앱과 와이파이(UDP)로 이야기한다. */
final class WifiRemote implements Remote {
    static final int PORT = 45671;
    private static final long RETRY_MS = 60, GIVE_UP_MS = 1200, PING_MS = 1000, LOST_MS = 3500;

    private static final class Pending {
        final byte[] data;
        final long born = SystemClock.elapsedRealtime();
        Pending(byte[] d) { data = d; }
    }

    private final String host, code, session = UUID.randomUUID().toString().substring(0, 8);
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("remote-send");
    private final Handler io;
    // 아래 값은 io 스레드에서만 만진다.
    private final Map<Long, Pending> pending = new LinkedHashMap<>();
    private DatagramSocket socket;
    private InetAddress address;
    private long seq;
    private float x, y;
    private long lastOk;
    private volatile boolean closed;

    WifiRemote(String host, String code, Listener listener) {
        this.host = host;
        this.code = code;
        this.listener = listener;
        thread.start();
        io = new Handler(thread.getLooper());
        report("연결 중…", false);
        io.post(this::open);
    }

    private void open() {
        try {
            address = InetAddress.getByName(host);
            socket = new DatagramSocket();
        } catch (IOException e) {
            report("주소를 확인해 주세요: " + host, false);
            return;
        }
        DatagramSocket s = socket;
        new Thread(() -> listen(s), "remote-listen").start();
        lastOk = SystemClock.elapsedRealtime();
        ping();
    }

    private void ping() {
        if (SystemClock.elapsedRealtime() - lastOk > LOST_MS)
            report("티비가 응답하지 않아요. 같은 와이파이인지, 티비에서 켜져 있는지 확인해 주세요.", false);
        write(packet(++seq, "p", ""));
        io.postDelayed(this::ping, PING_MS);
    }

    private void listen(DatagramSocket s) {
        byte[] buf = new byte[1024];
        while (!closed) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                String[] f = new String(buf, 0, p.getLength(), StandardCharsets.UTF_8).split("\\|", -1);
                if (f.length < 3 || !f[0].equals("TVP1")) continue;
                io.post(() -> answered(f));
            } catch (IOException e) {
                if (closed) return;
                SystemClock.sleep(200);
            }
        }
    }

    private void answered(String[] f) {
        if (f[1].equals("no")) {
            report("번호가 맞지 않아요. 티비 화면의 여섯 자리 번호를 다시 넣어 주세요.", false);
            io.removeCallbacksAndMessages(null);
            pending.clear();
            return;
        }
        lastOk = SystemClock.elapsedRealtime();
        try { pending.remove(Long.parseLong(f[2])); } catch (NumberFormatException ignored) { }
        report(f.length > 3 ? f[3] + " 연결됨" : "연결됨", true);
    }

    @Override public void move(float dx, float dy) {
        io.post(() -> {
            x += dx;
            y += dy;
            write(packet(++seq, "m", String.format(Locale.ROOT, "%.5f|%.5f", x, y)));
        });
    }

    @Override public void send(String cmd, String text) {
        // 글자에는 구분 기호 '|'가 들어갈 수 있어 감싸서 보낸다.
        String arg = cmd.equals("t") ? Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP) : text;
        io.post(() -> {
            byte[] d = packet(++seq, cmd, arg);
            if (pending.isEmpty()) io.postDelayed(this::retry, RETRY_MS);
            pending.put(seq, new Pending(d));
            write(d);
        });
    }

    private void retry() {
        long now = SystemClock.elapsedRealtime();
        for (Iterator<Pending> it = pending.values().iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (now - p.born > GIVE_UP_MS) it.remove(); else write(p.data);
        }
        if (!pending.isEmpty()) io.postDelayed(this::retry, RETRY_MS);
    }

    private byte[] packet(long n, String cmd, String args) {
        return ("TVP1|" + code + "|" + session + "|" + n + "|" + cmd + "|" + args).getBytes(StandardCharsets.UTF_8);
    }

    private void write(byte[] d) {
        if (socket == null || closed) return;
        try { socket.send(new DatagramPacket(d, d.length, address, PORT)); }
        catch (IOException ignored) { /* 와이파이가 끊긴 동안은 ping이 상태를 알려 준다 */ }
    }

    private void report(String s, boolean ok) { ui.post(() -> { if (!closed) listener.status(s, ok); }); }

    @Override public void close() {
        closed = true;
        io.removeCallbacksAndMessages(null);
        io.post(() -> { if (socket != null) socket.close(); thread.quitSafely(); });
    }
}
