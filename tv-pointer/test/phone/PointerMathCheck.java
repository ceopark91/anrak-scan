package com.anrak.tvpointer.phone;

public class PointerMathCheck {
    static void near(float want, float got) { if (Math.abs(want - got) > 1e-3) throw new AssertionError("기대 " + want + " / 실제 " + got); }

    public static void main(String[] a) {
        PointerMath m = new PointerMath();
        float w = PointerMath.WIDTHS_PER_RAD * 0.01f;
        m.step(0, 0, -1, 0, 0, 9.8f, 0.01f, 1); near(w, m.dx); near(0, m.dy);   // 눕혀 쥐고 오른쪽으로 돌림
        m.step(1, 0, 0, 0, 0, 9.8f, 0.01f, 1); near(0, m.dx); near(-w, m.dy);   // 앞을 들면 위로
        float s = (float) Math.sqrt(0.5);
        m.step(0, -s, -s, 0, s, s, 0.01f, 1); near(w, m.dx); near(0, m.dy);     // 45도 세워 쥐어도 같다
        m.step(-s, 0, -s, s, 0, s, 0.01f, 1); near(w, m.dx); near(0, m.dy);     // 옆으로 기울여 쥐어도 같다
        m.step(0, 0, -1, 0, 9.8f, 0, 0.01f, 1); near(0, m.dx);                  // 똑바로 세워 비틀면 안 움직인다
        if (m.step(0.005f, 0, 0.005f, 0, 0, 9.8f, 0.01f, 1)) throw new AssertionError("떨림에 움직임");
        if (m.step(1, 0, 0, 0, 0, 9.8f, 5f, 1)) throw new AssertionError("오래 쉰 뒤 튐");
        System.out.println("PointerMath OK");
    }
}
