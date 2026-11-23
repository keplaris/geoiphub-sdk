import Foundation

extension Engine {
    static let pollGap: TimeInterval = 0.25
    static let pollMaxIds = 8
    static let pollMaxWait: TimeInterval = 2.0

    func transport(_ transport: Transport, didFinishBatch sent: [JSON], received: Int) {
        guard transport === link else { return }
        if sent.contains(where: { $0["t"]?.string == "poll" }) {
            pollInFlight = false
            if received == 0 {
                schedulePoll(after: Engine.pollGap)
                return
            }
        }
        maybePoll()
    }

    func resetPoll() {
        pollInFlight = false
        pollTimer?.cancel()
        pollTimer = nil
    }

    func schedulePoll(after delay: TimeInterval) {
        guard pollTimer == nil else { return }
        let t = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.pollTimer = nil
            self.maybePoll()
        }
        pollTimer = t
        q.asyncAfter(deadline: .now() + delay, execute: t)
    }

    func pollTargets() -> (ids: [String], waitMs: Int)? {
        guard let s = session else { return nil }
        let t = now
        var ids: [String] = []
        var left: TimeInterval = 0
        for id in pending.keys.sorted() where ids.count < Engine.pollMaxIds {
            guard let p = pending[id], p.state == .sent, p.preparedSid == s.sid, p.sentGeneration == linkGeneration else { continue }
            let l = p.deadline.timeIntervalSince(t)
            guard l > 0 else { continue }
            ids.append(id)
            left = max(left, l)
        }
        if !s.decided, let d = decisionDeadline { left = max(left, d.timeIntervalSince(t)) } else if ids.isEmpty { return nil }
        let ms = Int(min(Engine.pollMaxWait, left) * 1000)
        guard ms > 0 else { return nil }
        return (ids, ms)
    }

    func maybePoll() {
        guard let l = link, l.kind == .http, welcomed, !pollInFlight, pollTimer == nil, let target = pollTargets() else { return }
        pollInFlight = true
        l.send([Wire.poll(ids: target.ids, waitMs: target.waitMs, clientTimeMs: nowMs)], sid: session?.sid)
    }
}
