import Foundation

public protocol GeoIPHubListener: AnyObject, Sendable {
    func sessionStarted(_ sessionId: String)
    func decisionChanged(_ decision: Decision)
    func blocked(_ decision: Decision)
    func checkCompleted(_ result: CheckResult)
    func error(_ error: SdkError)
}

public extension GeoIPHubListener {
    func sessionStarted(_ sessionId: String) {}
    func decisionChanged(_ decision: Decision) {}
    func blocked(_ decision: Decision) {}
    func checkCompleted(_ result: CheckResult) {}
    func error(_ error: SdkError) {}
}

public final class Subscription: Sendable {
    private let onRemove: Locked<(@Sendable () -> Void)?>

    init(onRemove: @escaping @Sendable () -> Void) {
        self.onRemove = Locked(onRemove)
    }

    public func remove() {
        let f = onRemove.update { v -> (@Sendable () -> Void)? in
            let f = v
            v = nil
            return f
        }
        f?()
    }
}

enum SdkEvent: Sendable {
    case sessionStarted(String)
    case decision(Decision)
    case blocked(Decision)
    case checkCompleted(CheckResult)
    case error(SdkError)
}

final class ListenerHub: @unchecked Sendable {
    private struct Entry {
        let id: Int
        let listener: any GeoIPHubListener
    }

    private let entries = Locked<[Entry]>([])
    private let nextId = Locked(0)
    private let lastErrorAt = Locked<[ErrorCode: Date]>([:])
    private let queue = Locked<DispatchQueue>(.main)

    func setQueue(_ q: DispatchQueue) {
        queue.set(q)
    }

    var callbackQueue: DispatchQueue { queue.get() }

    func add(_ listener: any GeoIPHubListener, current: Decision) -> Subscription {
        let id = nextId.update { v -> Int in
            v += 1
            return v
        }
        entries.update { $0.append(Entry(id: id, listener: listener)) }
        let box = UncheckedBox(listener)
        queue.get().async {
            box.value.decisionChanged(current)
        }
        return Subscription { [weak self] in
            self?.entries.update { $0.removeAll { $0.id == id } }
        }
    }

    func removeAll() {
        entries.set([])
    }

    func emit(_ event: SdkEvent, now: Date = Date()) {
        if case .error(let e) = event {
            let allowed = lastErrorAt.update { m -> Bool in
                if let last = m[e.code], now.timeIntervalSince(last) < 60 { return false }
                m[e.code] = now
                return true
            }
            guard allowed else { return }
        }
        let list = entries.get().map { $0.listener }
        guard !list.isEmpty else { return }
        let box = UncheckedBox(list)
        queue.get().async {
            for l in box.value {
                switch event {
                case .sessionStarted(let s): l.sessionStarted(s)
                case .decision(let d): l.decisionChanged(d)
                case .blocked(let d): l.blocked(d)
                case .checkCompleted(let r): l.checkCompleted(r)
                case .error(let e): l.error(e)
                }
            }
        }
    }
}
