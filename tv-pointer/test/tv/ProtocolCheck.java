package com.anrak.tvpointer.tv;

import java.util.ArrayList;
import java.util.List;

public class ProtocolCheck {
    static void eq(Object want, Object got) { if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("기대 " + want + " / 실제 " + got); }

    public static void main(String[] a) {
        List<String> log = new ArrayList<>();
        Protocol p = new Protocol("123456", "MIBOX3", new Protocol.Handler() {
            public void move(float x, float y) { log.add(Math.round(x * 100) + "," + Math.round(y * 100)); }
            public void command(String c, String x, String y) { log.add(c + x); }
        });
        String k = "TVP1|123456|s1|";
        eq("TVP1|ok|1|MIBOX3", p.receive("ip", k + "1|p|", 0));
        p.receive("ip", k + "2|m|0.10|0.00", 0);          // 첫 이동은 기준만 잡는다
        p.receive("ip", k + "4|m|0.30|0.10", 0);          // 3번이 빠져도 누적값이라 맞는다
        p.receive("ip", k + "3|m|0.20|0.05", 0);          // 늦게 온 것은 버린다
        eq("[20,10]", log);
        p.receive("ip", k + "5|c|", 0);
        eq("TVP1|ok|5|MIBOX3", p.receive("ip", k + "5|c|", 0)); // 재전송: 답은 하되 한 번만 실행
        p.receive("ip", k + "6|s|D", 0);
        eq("[20,10, c, sD]", log);
        p.receive("ip", k + "7|m|NaN|1", 0);
        for (String junk : new String[]{"", "x", "TVP1|", "TVP1|123456|s|abc|c|", "TVP1|123456|s1|9|m|a|b"}) eq(null, p.receive("ip", junk, 0));
        eq("[20,10, c, sD]", log);
        eq("TVP1|no|1", p.receive("bad", "TVP1|000000|z|1|c|", 0));
        for (int i = 0; i < 30; i++) p.receive("bad", "TVP1|000000|z|1|c|", 0);
        eq(null, p.receive("bad", "TVP1|123456|z|1|c|", 1));        // 번호를 마구 넣으면 잠시 막는다
        eq("TVP1|ok|1|MIBOX3", p.receive("bad", "TVP1|123456|z|1|p|", 61_000));
        eq("[20,10, c, sD]", log);
        System.out.println("Protocol OK");
    }
}
