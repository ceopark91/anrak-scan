package com.anrak.tvpointer.phone;

public class PointerMathCheck {
    static void ok(boolean v, String why) { if (!v) throw new AssertionError(why); }

    /** 0.4초 동안 같은 속도로 돌렸을 때 움직인 거리 */
    static float[] turn(float gx, float gy, float gz, float ux, float uy, float uz) {
        PointerMath m = new PointerMath();
        float x = 0, y = 0;
        for (int i = 0; i < 80; i++) { m.step(gx, gy, gz, ux, uy, uz, 0.005f, 1); x += m.dx; y += m.dy; }
        return new float[]{x, y};
    }

    static void right(float[] d) { ok(d[0] > 0.3f && Math.abs(d[1]) < 1e-3, "오른쪽이 아님 " + d[0] + "," + d[1]); }

    public static void main(String[] a) {
        float s = (float) Math.sqrt(0.5);
        right(turn(0, 0, -1, 0, 0, 9.8f));         // 눕혀 쥐고
        right(turn(0, -s, -s, 0, s, s));           // 45도 세워 쥐고
        right(turn(-s, 0, -s, s, 0, s));           // 옆으로 기울여 쥐고
        float[] u = turn(1, 0, 0, 0, 0, 9.8f);
        ok(u[1] < -0.3f && Math.abs(u[0]) < 1e-3, "앞을 들면 위로 가야 함");
        ok(turn(0.004f, 0, 0.004f, 0, 0, 9.8f)[0] == 0, "떨림에 움직임");
        PointerMath m = new PointerMath();
        ok(!m.step(1, 0, 0, 0, 0, 9.8f, 5f, 1), "오래 쉰 뒤 튐");

        // 누르기 직전의 작은 흔들림은 되돌리고, 크게 움직이던 중이면 그대로 둔다.
        m.step(0, 0, -0.2f, 0, 0, 9.8f, 0.01f, 1);
        m.sent(0.004f, 0.002f); m.sent(0.001f, 0);
        ok(m.rewind() && Math.abs(m.dx + 0.005f) < 1e-6 && Math.abs(m.dy + 0.002f) < 1e-6, "되돌리기");
        ok(!m.rewind(), "두 번 되돌리면 안 됨");
        m.sent(0.1f, 0);
        ok(!m.rewind(), "큰 움직임은 되돌리지 않음");
        m.sent(0.004f, 0);
        for (int i = 0; i < 20; i++) m.step(0, 0, 0, 0, 0, 9.8f, 0.01f, 1);
        ok(!m.rewind(), "오래된 움직임은 되돌리지 않음");

        // 보정해서 보낸 값에 안드로이드 가속이 곱해지면 원하는 속도가 나와야 한다.
        for (double want : new double[]{100, 500, 900, 2500, 6000, 9000, 15000}) {
            double v = want * MouseCurve.correction(want), got = v * MouseCurve.systemScale(v);
            ok(Math.abs(got - want) < want * 1e-6, "속도 보정 " + want + " -> " + got);
        }
        System.out.println("PointerMath OK");
    }
}
