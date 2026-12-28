package com.anrak.tvpointer.phone;

/**
 * 손가락 이동을 포인터 이동으로 바꾼다. 노트북 터치패드(libinput)와 같은 세 구간 곡선이다.
 * 아주 천천히 밀면 절반만 움직여 작은 버튼도 맞추기 쉽고, 보통은 일정하고, 빠르게 쓸면 멀리 간다.
 */
final class TouchMath {
    /** 보통 속도에서 손가락 1dp에 화면 가로의 몇 배를 가는지. 1920 화면에서 1.6픽셀. */
    static final float WIDTHS_PER_DP = 1.6f / 1920;

    float dx, dy;
    private float speed;

    void begin() { speed = 0; }

    /** 이동(dp)과 걸린 시간(초). 결과는 화면 가로 폭 단위. */
    void step(float xDp, float yDp, float dt, float sensitivity) {
        dt = Math.max(0.002f, Math.min(0.1f, dt));
        float now = (float) Math.hypot(xDp, yDp) / dt;
        // 손가락 신호는 들쭉날쭉해서 속도만 살짝 고른다. 위치는 늦추지 않는다.
        speed += (1 - (float) Math.exp(-dt / 0.025f)) * (now - speed);
        float k = factor(speed) * WIDTHS_PER_DP * sensitivity;
        dx = xDp * k;
        dy = yDp * k;
    }

    static float factor(float dpPerSec) {
        if (dpPerSec < 120) return 0.5f + 0.5f * Math.max(0, dpPerSec - 30) / 90;
        if (dpPerSec < 300) return 1;
        return 1 + 2.4f * Math.min(1, (dpPerSec - 300) / 1000);
    }
}
