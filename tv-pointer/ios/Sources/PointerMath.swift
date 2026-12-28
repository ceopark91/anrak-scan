import Foundation

/// 폰의 회전을 화면 이동으로 바꾼다. 갤럭시 앱의 PointerMath.java와 같은 규칙이다.
enum PointerMath {
    /// 감도 1일 때 약 35도 돌리면 화면 가로를 다 지나간다.
    static let widthsPerRad = 1.6

    struct V { var x, y, z: Double }

    /// w: 회전 속도(rad/s), up: 위쪽을 가리키는 벡터. 결과는 화면 가로 폭 단위.
    static func step(_ w: V, up: V, dt: Double, sensitivity: Double) -> (dx: Double, dy: Double) {
        let n = (up.x * up.x + up.y * up.y + up.z * up.z).squareRoot()
        guard n > 1e-3, dt > 0, dt <= 0.2 else { return (0, 0) }
        let u = V(x: up.x / n, y: up.y / n, z: up.z / n)
        // 폰 위쪽(y축)과 수직 방향에 모두 직각인 오른쪽 방향 = y × up
        var rx = u.z, rz = -u.x
        let rn = (rx * rx + rz * rz).squareRoot()
        if rn < 0.2 { rx = 1; rz = 0 } else { rx /= rn; rz /= rn }
        let yaw = w.x * u.x + w.y * u.y + w.z * u.z
        let pitch = w.x * rx + w.z * rz
        let k = steady((yaw * yaw + pitch * pitch).squareRoot()) * widthsPerRad * sensitivity * dt
        return (-yaw * k, -pitch * k)
    }

    /// 손떨림은 줄이고, 분명한 움직임은 그대로 둔다.
    static func steady(_ speed: Double) -> Double {
        let t = max(0, min(1, (speed - 0.015) / 0.15))
        return t * (2 - t)
    }
}
