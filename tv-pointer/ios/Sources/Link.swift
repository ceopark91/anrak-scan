import Foundation
import Network

/// 티비 포인터 앱과 와이파이(UDP)로 이야기한다. 신호 형식은 티비 앱 Protocol.java 참고.
final class Link: ObservableObject {
    static let port: NWEndpoint.Port = 45671

    struct Found: Identifiable, Hashable {
        let name: String
        let endpoint: NWEndpoint
        var id: String { name }
    }

    @Published private(set) var status = "연결할 티비를 골라 주세요"
    @Published private(set) var connected = false
    @Published private(set) var found: [Found] = []

    private var browser: NWBrowser?
    private var connection: NWConnection?
    private var endpoint: NWEndpoint?
    private var code = ""
    private var session = ""
    private var seq = 0
    private var x = 0.0, y = 0.0
    private var lastOk = Date()
    private var pending: [Int: (data: Data, born: Date)] = [:]
    private var pingTimer: Timer?, retryTimer: Timer?

    // MARK: 찾기

    func browse() {
        browser?.cancel()
        let b = NWBrowser(for: .bonjour(type: "_tvpointer._udp", domain: nil), using: .udp)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            self?.found = results.compactMap {
                guard case let .service(name, _, _, _) = $0.endpoint else { return nil }
                return Found(name: name, endpoint: $0.endpoint)
            }.sorted { $0.name < $1.name }
        }
        b.start(queue: .main)
        browser = b
    }

    func stopBrowsing() { browser?.cancel(); browser = nil }

    // MARK: 연결

    func connect(host: String, code: String) {
        connect(.hostPort(host: NWEndpoint.Host(host), port: Link.port), code: code)
    }

    func connect(service name: String, code: String) {
        connect(.service(name: name, type: "_tvpointer._udp", domain: "local.", interface: nil), code: code)
    }

    private func connect(_ e: NWEndpoint, code: String) {
        disconnect()
        endpoint = e
        self.code = code
        session = String(UUID().uuidString.prefix(8))
        seq = 0; x = 0; y = 0
        status = "연결 중…"
        lastOk = Date()
        open()
        pingTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.ping() }
        retryTimer = Timer.scheduledTimer(withTimeInterval: 0.06, repeats: true) { [weak self] _ in self?.retry() }
    }

    func disconnect() {
        pingTimer?.invalidate(); retryTimer?.invalidate()
        pingTimer = nil; retryTimer = nil
        connection?.cancel(); connection = nil
        pending = [:]
        connected = false
    }

    private func open() {
        guard let endpoint else { return }
        connection?.cancel()
        let c = NWConnection(to: endpoint, using: .udp)
        c.stateUpdateHandler = { [weak self, weak c] s in
            if case .ready = s, let self, self.connection === c { self.write(self.packet("p")) }
        }
        connection = c
        receive(c)
        c.start(queue: .main)
    }

    private func ping() {
        if Date().timeIntervalSince(lastOk) > 3.5 {
            connected = false
            status = "티비가 응답하지 않아요. 같은 와이파이인지, 티비에서 켜져 있는지 확인해 주세요."
            lastOk = Date()
            open() // 와이파이가 바뀌었을 수 있어 새로 연다
        }
        write(packet("p"))
    }

    private func receive(_ c: NWConnection) {
        c.receiveMessage { [weak self] data, _, _, error in
            guard let self, self.connection === c else { return }
            if let data, let s = String(data: data, encoding: .utf8) { self.answered(s) }
            if error == nil { self.receive(c) }
        }
    }

    private func answered(_ s: String) {
        let f = s.split(separator: "|", omittingEmptySubsequences: false).map(String.init)
        guard f.count >= 3, f[0] == "TVP1" else { return }
        if f[1] == "no" {
            disconnect()
            status = "번호가 맞지 않아요. 티비 화면의 여섯 자리 번호를 다시 넣어 주세요."
            return
        }
        lastOk = Date()
        if let n = Int(f[2]) { pending[n] = nil }
        if !connected {
            connected = true
            status = (f.count > 3 ? f[3] + " " : "") + "연결됨"
        }
    }

    // MARK: 보내기

    func move(_ dx: Double, _ dy: Double) {
        x += dx; y += dy
        write(packet("m", String(format: "%.5f|%.5f", locale: Locale(identifier: "en_US_POSIX"), x, y)))
    }

    func send(_ cmd: String, _ arg: String = "") {
        let d = packet(cmd, arg)
        pending[seq] = (d, Date())
        write(d)
    }

    private func retry() {
        guard !pending.isEmpty else { return }
        pending = pending.filter { Date().timeIntervalSince($0.value.born) < 1.2 }
        for n in pending.keys.sorted() { write(pending[n]!.data) }
    }

    private func packet(_ cmd: String, _ args: String = "") -> Data {
        seq += 1
        return Data("TVP1|\(code)|\(session)|\(seq)|\(cmd)|\(args)".utf8)
    }

    private func write(_ d: Data) { connection?.send(content: d, completion: .idempotent) }
}
