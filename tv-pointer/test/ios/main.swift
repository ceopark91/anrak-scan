import Foundation

func near(_ a: Double, _ b: Double) { precondition(abs(a - b) < 1e-6, "기대 \(a) / 실제 \(b)") }
let w = PointerMath.widthsPerRad * 0.01, s = 0.5.squareRoot()
var r = PointerMath.step(.init(x: 0, y: 0, z: -1), up: .init(x: 0, y: 0, z: 1), dt: 0.01, sensitivity: 1); near(w, r.dx); near(0, r.dy)
r = PointerMath.step(.init(x: 1, y: 0, z: 0), up: .init(x: 0, y: 0, z: 1), dt: 0.01, sensitivity: 1); near(0, r.dx); near(-w, r.dy)
r = PointerMath.step(.init(x: 0, y: -s, z: -s), up: .init(x: 0, y: s, z: s), dt: 0.01, sensitivity: 1); near(w, r.dx); near(0, r.dy)
print("PointerMath(iOS) OK")
