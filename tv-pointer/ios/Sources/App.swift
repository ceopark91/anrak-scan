import CoreMotion
import SwiftUI

@main
struct TvPointerApp: App {
    var body: some Scene { WindowGroup { RemoteView().preferredColorScheme(.dark) } }
}

/// 자이로를 읽어 포인터 이동으로 보낸다.
final class Mover: ObservableObject {
    @Published var on = true
    var sensitivity = 1.0
    private var frozen = false
    private var last: TimeInterval = 0
    private var release: DispatchWorkItem?
    private let motion = CMMotionManager()

    func start(_ link: Link) {
        guard motion.isDeviceMotionAvailable, !motion.isDeviceMotionActive else { return }
        last = 0
        motion.deviceMotionUpdateInterval = 1.0 / 100
        motion.startDeviceMotionUpdates(to: .main) { [weak self, weak link] m, _ in
            guard let self, let link, let m else { return }
            let dt = self.last == 0 ? 0 : m.timestamp - self.last
            self.last = m.timestamp
            guard link.connected, self.on, !self.frozen else { return }
            let r = m.rotationRate, g = m.gravity
            let d = PointerMath.step(.init(x: r.x, y: r.y, z: r.z), up: .init(x: -g.x, y: -g.y, z: -g.z),
                                     dt: dt, sensitivity: self.sensitivity)
            if d.dx != 0 || d.dy != 0 { link.move(d.dx, d.dy) }
        }
    }

    func stop() { motion.stopDeviceMotionUpdates() }

    /// 누르는 순간 폰이 흔들려 포인터가 밀리지 않게, 손을 댄 동안 움직임을 멈춘다.
    func freeze() { release?.cancel(); frozen = true }
    func unfreeze() {
        release?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.frozen = false }
        release = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.13, execute: w)
    }
}

private let screenColor = Color(red: 0.086, green: 0.094, blue: 0.11)
private let keyColor = Color(red: 0.153, green: 0.165, blue: 0.192)
private let dim = Color(red: 0.72, green: 0.745, blue: 0.784)

struct RemoteView: View {
    @StateObject private var link = Link()
    @StateObject private var mover = Mover()
    @Environment(\.scenePhase) private var phase
    @AppStorage("service") private var service = ""
    @AppStorage("host") private var host = ""
    @AppStorage("code") private var code = ""
    @AppStorage("sensitivity") private var sensitivity = 1.0
    @State private var showConnect = false
    @State private var showText = false
    @State private var showSpeed = false
    @State private var text = ""

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text(link.status).font(.subheadline).foregroundColor(link.connected ? .white : dim)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button("연결") { showConnect = true }.buttonStyle(KeyStyle()).frame(width: 76, height: 48)
            }
            HStack(spacing: 8) {
                PressPad(mover: mover, click: { send("c") }, long: { send("l") })
                ScrollStrip(mover: mover) { send("s", $0) }.frame(width: 88)
            }
            row(("뒤로", "b"), ("홈", "h"), ("재생·멈춤", "y"))
            row(("음량 −", "d"), ("음소거", "q"), ("음량 +", "u"))
            HStack(spacing: 8) {
                Button(mover.on ? "포인터 켜짐" : "포인터 꺼짐") { mover.on.toggle() }
                    .buttonStyle(KeyStyle(color: mover.on ? .white : dim))
                Button("글자 입력") { text = ""; showText = true }.buttonStyle(KeyStyle())
                Button("감도") { showSpeed = true }.buttonStyle(KeyStyle())
            }.frame(height: 56)
        }
        .padding(.horizontal, 16).padding(.vertical, 8)
        .background(screenColor.ignoresSafeArea())
        .onChange(of: phase) { $0 == .active ? resume() : pause() }
        .onAppear {
            mover.sensitivity = sensitivity
            resume()
            if service.isEmpty && host.isEmpty { showConnect = true }
        }
        .sheet(isPresented: $showConnect) {
            ConnectView(link: link, host: host) { s, h, c in
                service = s; host = h; code = c
                showConnect = false
                connect()
            }
        }
        .sheet(isPresented: $showSpeed) {
            VStack(spacing: 20) {
                Text("포인터 빠르기").font(.headline)
                Slider(value: $sensitivity, in: 0.5...3).onChange(of: sensitivity) { mover.sensitivity = $0 }
            }.padding(32).presentationDetents([.height(180)])
        }
        .alert("글자 입력", isPresented: $showText) {
            TextField("티비 입력칸을 먼저 선택해 주세요", text: $text)
            Button("보내기") { send("t", Data(text.utf8).base64EncodedString()) }
            Button("취소", role: .cancel) {}
        }
    }

    private func row(_ keys: (String, String)...) -> some View {
        HStack(spacing: 8) {
            ForEach(keys, id: \.1) { k in Button(k.0) { send(k.1) }.buttonStyle(KeyStyle()) }
        }.frame(height: 64)
    }

    private func connect() {
        if !service.isEmpty { link.connect(service: service, code: code) }
        else if !host.isEmpty { link.connect(host: host, code: code) }
    }

    private func resume() {
        UIApplication.shared.isIdleTimerDisabled = true
        if !link.connected { connect() }
        mover.start(link)
    }

    private func pause() {
        UIApplication.shared.isIdleTimerDisabled = false
        mover.stop()
        link.disconnect()
    }

    private func send(_ cmd: String, _ arg: String = "") {
        guard link.connected else { return }
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        link.send(cmd, arg)
    }
}

struct KeyStyle: ButtonStyle {
    var color = Color.white
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.body).foregroundColor(color)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(keyColor.opacity(configuration.isPressed ? 0.5 : 1))
            .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

/// 가운데 큰 누르기 버튼. 길게 누르면 길게 누르기로 보낸다.
private struct PressPad: View {
    let mover: Mover
    let click: () -> Void
    let long: () -> Void
    @State private var down = false
    @State private var longWork: DispatchWorkItem?
    @State private var longSent = false

    var body: some View {
        RoundedRectangle(cornerRadius: 12).fill(keyColor.opacity(down ? 0.5 : 1))
            .overlay(Text("누르기").font(.title2).foregroundColor(.white))
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard !down else { return }
                    down = true; longSent = false
                    mover.freeze()
                    let w = DispatchWorkItem { longSent = true; long() }
                    longWork = w
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.55, execute: w)
                }
                .onEnded { _ in
                    down = false
                    longWork?.cancel()
                    if !longSent { click() }
                    mover.unfreeze()
                })
            .accessibilityLabel("누르기").accessibilityAddTraits(.isButton)
    }
}

/// 밀어서 넘기는 띠. 폰 화면을 미는 것처럼 위로 밀면 아래 내용이 나온다.
private struct ScrollStrip: View {
    let mover: Mover
    let scroll: (String) -> Void
    @State private var base: CGSize?

    var body: some View {
        RoundedRectangle(cornerRadius: 12).fill(keyColor)
            .overlay(Text("▲\n\n밀어서\n넘기기\n\n▼").multilineTextAlignment(.center).foregroundColor(dim))
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { g in
                    guard let b = base else { base = .zero; mover.freeze(); return }
                    let dx = g.translation.width - b.width, dy = g.translation.height - b.height
                    guard max(abs(dx), abs(dy)) >= 34 else { return }
                    scroll(abs(dy) >= abs(dx) ? (dy < 0 ? "D" : "U") : (dx < 0 ? "R" : "L"))
                    base = g.translation
                }
                .onEnded { _ in base = nil; mover.unfreeze() })
    }
}

private struct ConnectView: View {
    @ObservedObject var link: Link
    @State var host: String
    let done: (_ service: String, _ host: String, _ code: String) -> Void
    @State private var picked = ""
    @State private var code = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("같은 와이파이에서 찾은 티비") {
                    if link.found.isEmpty { Text("찾는 중…").foregroundColor(.secondary) }
                    ForEach(link.found) { f in
                        Button { picked = f.name } label: {
                            HStack { Text(f.name); Spacer(); if picked == f.name { Image(systemName: "checkmark") } }
                        }
                    }
                }
                Section("안 보이면 티비 화면의 주소 넣기") {
                    TextField("예: 192.168.0.10", text: $host).keyboardType(.decimalPad)
                        .onChange(of: host) { _ in picked = "" }
                }
                Section("티비에 보이는 번호 6자리") {
                    TextField("번호", text: $code).keyboardType(.numberPad)
                }
                Button("연결") { done(picked, picked.isEmpty ? host.trimmingCharacters(in: .whitespaces) : "", code) }
                    .disabled(code.count != 6 || (picked.isEmpty && host.isEmpty))
            }
            .navigationTitle("티비 연결").navigationBarTitleDisplayMode(.inline)
        }
        .onAppear { link.browse() }
        .onDisappear { link.stopBrowsing() }
        .onChange(of: link.found) { f in if picked.isEmpty, host.isEmpty, let one = f.first { picked = one.name } }
    }
}
