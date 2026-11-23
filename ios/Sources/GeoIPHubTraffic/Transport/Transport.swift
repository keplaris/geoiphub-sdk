import Foundation

enum TransportKind: String, Sendable {
    case webSocket
    case http
}

enum TransportFailure: Error, Equatable {
    case connect
    case closed
    case timeout
    case badResponse
    case tooLarge
}

protocol TransportListener: AnyObject {
    func transportDidOpen(_ transport: Transport)
    func transport(_ transport: Transport, didReceive messages: [JSON])
    func transport(_ transport: Transport, didFail failure: TransportFailure)
    func transport(_ transport: Transport, didFinishBatch sent: [JSON], received: Int)
}

protocol Transport: AnyObject {
    var kind: TransportKind { get }
    var listener: TransportListener? { get set }
    func open()
    func send(_ messages: [JSON], sid: String?)
    func close()
}

struct Endpoints: Equatable, Sendable {
    var socket: URL
    var batch: URL

    static let defaultBase = URL(string: "wss://s.geoiphub.com")!

    static func make(base: URL?, appKey: String) -> Endpoints {
        let b = base ?? defaultBase
        var wsComp = URLComponents(url: b, resolvingAgainstBaseURL: false) ?? URLComponents()
        var httpComp = wsComp
        switch (b.scheme ?? "wss").lowercased() {
        case "ws", "http":
            wsComp.scheme = "ws"
            httpComp.scheme = "http"
        default:
            wsComp.scheme = "wss"
            httpComp.scheme = "https"
        }
        let basePath = wsComp.path.hasSuffix("/") ? String(wsComp.path.dropLast()) : wsComp.path
        let q = [URLQueryItem(name: "k", value: appKey), URLQueryItem(name: "v", value: "1")]
        wsComp.path = basePath + "/v1/c"
        wsComp.queryItems = q
        httpComp.path = basePath + "/v1/e"
        httpComp.queryItems = q
        return Endpoints(socket: wsComp.url ?? defaultBase, batch: httpComp.url ?? defaultBase)
    }
}

final class SessionDelegate: NSObject, URLSessionDelegate, URLSessionWebSocketDelegate, @unchecked Sendable {
    let pins: PinEvaluator
    var onOpen: (() -> Void)?
    var onClose: (() -> Void)?

    init(pins: PinEvaluator) {
        self.pins = pins
    }

    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        if challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
           let trust = challenge.protectionSpace.serverTrust {
            _ = pins.evaluate(trust: trust, host: challenge.protectionSpace.host)
        }
        completionHandler(.performDefaultHandling, nil)
    }

    func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        onOpen?()
    }

    func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask,
                    didCloseWith closeCode: URLSessionWebSocketTask.CloseCode, reason: Data?) {
        onClose?()
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        onClose?()
    }
}

func makeOperationQueue(_ q: DispatchQueue) -> OperationQueue {
    let op = OperationQueue()
    op.maxConcurrentOperationCount = 1
    op.underlyingQueue = q
    return op
}

final class WebSocketTransport: Transport, @unchecked Sendable {
    let kind = TransportKind.webSocket
    weak var listener: TransportListener?

    private let url: URL
    private let queue: DispatchQueue
    private let delegate: SessionDelegate
    private var session: URLSession?
    private var task: URLSessionWebSocketTask?
    private var closed = false
    private var opened = false
    private var openTimer: DispatchWorkItem?
    private let openTimeout: TimeInterval

    init(url: URL, queue: DispatchQueue, pins: PinEvaluator, openTimeout: TimeInterval = 10) {
        self.url = url
        self.queue = queue
        self.delegate = SessionDelegate(pins: pins)
        self.openTimeout = openTimeout
    }

    func open() {
        guard session == nil, !closed else { return }
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = openTimeout
        cfg.httpShouldSetCookies = false
        cfg.httpCookieAcceptPolicy = .never
        cfg.urlCache = nil
        cfg.waitsForConnectivity = false
        let weakSelf = WeakBox(self)
        let q = queue
        delegate.onOpen = {
            q.async { weakSelf.value?.didOpen() }
        }
        delegate.onClose = {
            q.async { weakSelf.value?.fail(.closed) }
        }
        let s = URLSession(configuration: cfg, delegate: delegate, delegateQueue: makeOperationQueue(queue))
        session = s
        var req = URLRequest(url: url)
        req.timeoutInterval = openTimeout
        let t = s.webSocketTask(with: req)
        t.maximumMessageSize = 256 * 1024
        task = t
        let timer = DispatchWorkItem { [weak self] in
            guard let self, !self.opened else { return }
            self.fail(.timeout)
        }
        openTimer = timer
        queue.asyncAfter(deadline: .now() + openTimeout, execute: timer)
        t.resume()
    }

    private func didOpen() {
        guard !closed, !opened else { return }
        opened = true
        openTimer?.cancel()
        listener?.transportDidOpen(self)
        receive()
    }

    private func receive() {
        guard let task, !closed else { return }
        task.receive { [weak self] result in
            guard let self else { return }
            self.queue.async {
                guard !self.closed else { return }
                switch result {
                case .success(let m):
                    var data: Data?
                    switch m {
                    case .string(let s): data = Data(s.utf8)
                    case .data(let d): data = d
                    @unknown default: data = nil
                    }
                    if let data, data.count <= 64 * 1024, let json = JSON.parse(data), json.object != nil {
                        self.listener?.transport(self, didReceive: [json])
                    }
                    self.receive()
                case .failure:
                    self.fail(.closed)
                }
            }
        }
    }

    func send(_ messages: [JSON], sid: String?) {
        guard let task, opened, !closed else { return }
        for m in messages {
            let text = m.encoded()
            guard text.utf8.count <= 64 * 1024 else {
                Log.shared.error("dropped an outgoing message over 64 KiB")
                continue
            }
            task.send(.string(text)) { [weak self] error in
                guard error != nil, let self else { return }
                self.queue.async { self.fail(.closed) }
            }
        }
    }

    private func fail(_ f: TransportFailure) {
        guard !closed else { return }
        teardown()
        listener?.transport(self, didFail: f)
    }

    func close() {
        guard !closed else { return }
        teardown()
    }

    private func teardown() {
        closed = true
        openTimer?.cancel()
        delegate.onOpen = nil
        delegate.onClose = nil
        task?.cancel(with: .normalClosure, reason: nil)
        session?.invalidateAndCancel()
        task = nil
        session = nil
    }
}

final class HTTPBatchTransport: Transport, @unchecked Sendable {
    let kind = TransportKind.http
    weak var listener: TransportListener?

    private let url: URL
    private let queue: DispatchQueue
    private let delegate: SessionDelegate
    private var session: URLSession?
    private var closed = false
    private var inFlight = 0
    private let timeout: TimeInterval

    init(url: URL, queue: DispatchQueue, pins: PinEvaluator, timeout: TimeInterval = 15) {
        self.url = url
        self.queue = queue
        self.delegate = SessionDelegate(pins: pins)
        self.timeout = timeout
    }

    func open() {
        guard session == nil, !closed else { return }
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = timeout
        cfg.httpShouldSetCookies = false
        cfg.httpCookieAcceptPolicy = .never
        cfg.urlCache = nil
        cfg.requestCachePolicy = .reloadIgnoringLocalCacheData
        session = URLSession(configuration: cfg, delegate: delegate, delegateQueue: makeOperationQueue(queue))
        queue.async { [weak self] in
            guard let self, !self.closed else { return }
            self.listener?.transportDidOpen(self)
        }
    }

    func send(_ messages: [JSON], sid: String?) {
        guard !closed, session != nil, !messages.isEmpty else { return }
        var chunk: [JSON] = []
        var bytes = 0
        for m in messages {
            let n = m.byteCount
            if !chunk.isEmpty && (chunk.count >= 32 || bytes + n > 250 * 1024) {
                post(chunk, sid: sid)
                chunk = []
                bytes = 0
            }
            chunk.append(m)
            bytes += n
        }
        if !chunk.isEmpty { post(chunk, sid: sid) }
    }

    private func post(_ msgs: [JSON], sid: String?) {
        guard let session else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = timeout
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = Wire.batch(sid: sid, msgs: msgs).data
        inFlight += 1
        let t = session.dataTask(with: req) { [weak self] data, response, error in
            guard let self else { return }
            self.queue.async {
                self.inFlight -= 1
                guard !self.closed else { return }
                if error != nil {
                    self.fail(.connect)
                    return
                }
                let status = (response as? HTTPURLResponse)?.statusCode ?? 0
                guard let data, data.count <= 512 * 1024, let json = JSON.parse(data), let arr = json["msgs"]?.array else {
                    self.fail(status == 413 ? .tooLarge : .badResponse)
                    return
                }
                let got = arr.filter { $0.object != nil }
                if !got.isEmpty { self.listener?.transport(self, didReceive: got) }
                guard !self.closed else { return }
                self.listener?.transport(self, didFinishBatch: msgs, received: got.count)
            }
        }
        t.resume()
    }

    private func fail(_ f: TransportFailure) {
        guard !closed else { return }
        close()
        listener?.transport(self, didFail: f)
    }

    func close() {
        guard !closed else { return }
        closed = true
        session?.invalidateAndCancel()
        session = nil
    }
}

struct Backoff {
    static let steps: [TimeInterval] = [1, 2, 4, 8, 16, 30]
    static let maxAttempts = 6

    static func delay(attempt: Int, random: () -> Double = { Double.random(in: -1...1) }) -> TimeInterval {
        let base = steps[max(0, min(steps.count - 1, attempt))]
        return base * (1 + 0.2 * random())
    }
}
