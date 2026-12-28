package com.anrak.tvpointer.phone;

/**
 * 안드로이드는 블루투스 마우스를 빨리 움직이면 최대 3배까지 더 빠르게 만든다.
 * 그러면 손목을 조금만 빨리 돌려도 포인터가 튀므로, 그만큼 미리 줄여서 보낸다.
 * (안드로이드 VelocityControl 기본값: 초당 500칸까지 1배, 3000칸부터 3배)
 */
final class MouseCurve {
    private static final double LOW = 500, HIGH = 3000, MAX = 3;

    /** 안드로이드가 곱하는 배수. */
    static double systemScale(double v) {
        if (v <= LOW) return 1;
        if (v >= HIGH) return MAX;
        return 1 + (v - LOW) / (HIGH - LOW) * (MAX - 1);
    }

    /** 화면에서 초당 want칸 움직이게 하려면 보낼 값에 곱할 비율. */
    static double correction(double want) {
        if (want <= LOW) return 1;
        if (want >= HIGH * MAX) return 1 / MAX;
        double a = (MAX - 1) / (HIGH - LOW), b = 1 - a * LOW;
        return (-b + Math.sqrt(b * b + 4 * a * want)) / (2 * a) / want;
    }
}
