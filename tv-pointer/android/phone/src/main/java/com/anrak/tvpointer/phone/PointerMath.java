package com.anrak.tvpointer.phone;

/** 폰의 회전을 화면 이동으로 바꾼다. 폰을 어느 각도로 쥐어도 좌우·상하가 맞게 중력 기준으로 계산한다. */
final class PointerMath {
    /** 감도 1일 때 약 35도 돌리면 화면 가로를 다 지나간다. */
    static final float WIDTHS_PER_RAD = 1.6f;

    float dx, dy;

    /** g: 자이로(rad/s), u: 위쪽을 가리키는 중력 벡터, dt: 초. 결과는 화면 가로 폭 단위. */
    boolean step(float gx, float gy, float gz, float ux, float uy, float uz, float dt, float sensitivity) {
        dx = dy = 0;
        float n = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (n < 1e-3f || dt <= 0 || dt > 0.2f) return false;
        ux /= n; uy /= n; uz /= n;
        // 폰 위쪽(y축)과 수직 방향에 모두 직각인 오른쪽 방향 = y × up
        float rx = uz, rz = -ux, rn = (float) Math.sqrt(rx * rx + rz * rz);
        if (rn < 0.2f) { rx = 1; rz = 0; } else { rx /= rn; rz /= rn; }
        float yaw = gx * ux + gy * uy + gz * uz;
        float pitch = gx * rx + gz * rz;
        float k = steady((float) Math.hypot(yaw, pitch)) * WIDTHS_PER_RAD * sensitivity * dt;
        dx = -yaw * k;
        dy = -pitch * k;
        return dx != 0 || dy != 0;
    }

    /** 손떨림은 줄이고, 분명한 움직임은 그대로 둔다. */
    static float steady(float speed) {
        float t = Math.max(0, Math.min(1, (speed - 0.015f) / 0.15f));
        return t * (2 - t);
    }
}
