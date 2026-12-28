package com.anrak.tvpointer.phone;

public class TouchMathCheck {
    /** 같은 거리(60dp)를 주어진 시간에 밀었을 때 1920 화면에서 가는 픽셀 */
    static float push(float sec) {
        TouchMath m = new TouchMath();
        int n = Math.max(1, Math.round(sec / 0.008f));
        float x = 0;
        for (int i = 0; i < n; i++) { m.step(60f / n, 0, sec / n, 1); x += m.dx * 1920; }
        return x;
    }

    public static void main(String[] a) {
        float slow = push(3), normal = push(0.3f), fast = push(0.04f);
        System.out.printf("60dp: 천천히 %.0f, 보통 %.0f, 빠르게 %.0f%n", slow, normal, fast);
        if (!(slow < 60 && normal > 85 && normal < 105 && fast > 130)) throw new AssertionError("속도 곡선");
        for (float v = 0; v < 3000; v += 5)
            if (TouchMath.factor(v + 5) < TouchMath.factor(v) || TouchMath.factor(v + 5) - TouchMath.factor(v) > 0.05f) throw new AssertionError("곡선이 끊김 " + v);
        System.out.println("TouchMath OK");
    }
}
