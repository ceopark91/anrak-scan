package com.anrak.tvpointer.phone;

/** 폰의 회전을 화면 이동으로 바꾼다. 폰을 어느 각도로 쥐어도 좌우·상하가 맞게 중력 기준으로 계산한다. */
final class PointerMath {
    /** 감도 1, 보통 속도에서 1라디안(약 57도)에 화면 가로의 몇 배를 지나가는지. */
    static final float WIDTHS_PER_RAD = 1.9f;
    private static final float REWIND_SEC = 0.09f, REWIND_MAX = 0.03f;
    private static final int KEEP = 64;

    float dx, dy;

    private float yaw, pitch;
    private double clock;
    private final double[] at = new double[KEEP];
    private final float[] hx = new float[KEEP], hy = new float[KEEP];
    private int next;

    void reset() {
        yaw = pitch = 0;
        java.util.Arrays.fill(at, -1e9);
    }

    PointerMath() { reset(); }

    /** g: 자이로(rad/s), u: 위쪽을 가리키는 중력 벡터, dt: 초. 결과는 화면 가로 폭 단위. */
    boolean step(float gx, float gy, float gz, float ux, float uy, float uz, float dt, float sensitivity) {
        dx = dy = 0;
        float n = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (n < 1e-3f || dt <= 0 || dt > 0.2f) return false;
        ux /= n; uy /= n; uz /= n;
        // 폰 위쪽(y축)과 수직 방향에 모두 직각인 오른쪽 방향 = y × up
        float rx = uz, rz = -ux, rn = (float) Math.sqrt(rx * rx + rz * rz);
        if (rn < 0.2f) { rx = 1; rz = 0; } else { rx /= rn; rz /= rn; }
        float rawYaw = gx * ux + gy * uy + gz * uz, rawPitch = gx * rx + gz * rz;

        // 천천히 움직일 때는 떨림을 많이 걸러 내고, 빨리 움직일 때는 바로 따라간다.
        float cutoff = 4 + 14 * (float) Math.hypot(rawYaw, rawPitch);
        float a = 1 - (float) Math.exp(-2 * Math.PI * cutoff * dt);
        yaw += a * (rawYaw - yaw);
        pitch += a * (rawPitch - pitch);

        float k = gain((float) Math.hypot(yaw, pitch)) * WIDTHS_PER_RAD * sensitivity * dt;
        dx = -yaw * k;
        dy = -pitch * k;
        clock += dt;
        return dx != 0 || dy != 0;
    }

    /** 실제로 보낸 이동을 적어 둔다. 누를 때 되돌리는 데 쓴다. */
    void sent(float x, float y) {
        at[next] = clock; hx[next] = x; hy[next] = y;
        next = (next + 1) % KEEP;
    }

    /**
     * 손가락을 대기 직전의 흔들림을 되돌리는 이동을 dx, dy에 넣는다.
     * 일부러 크게 움직이던 중이면 되돌리지 않는다.
     */
    boolean rewind() {
        float x = 0, y = 0;
        for (int i = 0; i < KEEP; i++) if (clock - at[i] < REWIND_SEC) { x += hx[i]; y += hy[i]; }
        java.util.Arrays.fill(at, -1e9);
        if ((x == 0 && y == 0) || Math.hypot(x, y) > REWIND_MAX) return false;
        dx = -x;
        dy = -y;
        return true;
    }

    /** 느리면 정밀하게(0.6배), 빠르면 멀리(1.5배) 간다. 가만히 있을 때의 미세한 떨림은 0. */
    static float gain(float speed) {
        float still = clamp01((speed - 0.008f) / 0.04f);
        float t = clamp01((speed - 0.25f) / 2.25f);
        return still * (0.6f + 0.9f * t * t * (3 - 2 * t));
    }

    private static float clamp01(float v) { return Math.max(0, Math.min(1, v)); }
}
