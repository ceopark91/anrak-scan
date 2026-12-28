package com.anrak.tvpointer.tv;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * 폰에서 오는 신호 해석. 형식: TVP1|번호|세션|순번|명령|값1|값2
 * 이동(m)은 누적 위치로 받아서 중간에 신호가 빠져도 어긋나지 않고,
 * 버튼은 폰이 답을 받을 때까지 다시 보내므로 같은 순번은 한 번만 실행한다.
 */
final class Protocol {
    static final int PORT = 45671;

    interface Handler {
        void move(float dx, float dy);
        void command(String cmd, String arg1, String arg2);
    }

    private static final int MAX_BAD = 20;
    private static final long BLOCK_MS = 60_000;

    private static final class Session {
        float x, y;
        long lastMove = -1;
        final LinkedHashSet<Long> done = new LinkedHashSet<>();
    }

    private static final class Bad { int count; long since; }

    private static <K, V> Map<K, V> lru(final int max) {
        return new LinkedHashMap<K, V>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> e) { return size() > max; }
        };
    }

    private final Map<String, Session> sessions = lru(8);
    private final Map<String, Bad> bad = lru(64);
    private final String code;
    private final String name;
    private final Handler handler;

    Protocol(String code, String name, Handler handler) {
        this.code = code;
        this.name = name.replace('|', ' ');
        this.handler = handler;
    }

    /** 폰에 돌려보낼 답. 답이 필요 없으면 null. */
    String receive(String from, String text, long now) {
        String[] p = text.split("\\|", -1);
        if (p.length < 5 || !p[0].equals("TVP1")) return null;
        long seq;
        try { seq = Long.parseLong(p[3]); } catch (NumberFormatException e) { return null; }

        Bad b = bad.get(from);
        if (b != null && now - b.since > BLOCK_MS) { bad.remove(from); b = null; }
        if (b != null && b.count >= MAX_BAD) return null;
        if (!p[1].equals(code)) {
            if (b == null) { b = new Bad(); b.since = now; bad.put(from, b); }
            b.count++;
            return "TVP1|no|" + seq;
        }

        Session s = sessions.get(p[2]);
        if (s == null) { s = new Session(); sessions.put(p[2], s); }
        String a1 = p.length > 5 ? p[5] : "", a2 = p.length > 6 ? p[6] : "";

        if (p[4].equals("m")) {
            float x, y;
            try { x = Float.parseFloat(a1); y = Float.parseFloat(a2); } catch (NumberFormatException e) { return null; }
            if (Float.isNaN(x + y) || Float.isInfinite(x + y) || seq <= s.lastMove) return null;
            if (s.lastMove >= 0) handler.move(x - s.x, y - s.y);
            s.x = x; s.y = y; s.lastMove = seq;
            return null;
        }
        if (!p[4].equals("p") && s.done.add(seq)) {
            if (s.done.size() > 64) { Iterator<Long> it = s.done.iterator(); it.next(); it.remove(); }
            handler.command(p[4], a1, a2);
        }
        return "TVP1|ok|" + seq + "|" + name;
    }
}
