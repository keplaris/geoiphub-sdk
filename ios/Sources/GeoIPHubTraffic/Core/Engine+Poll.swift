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
        let open = pending.values
            .filter { $0.state == .sent && $0.preparedSid == s.sid && $0.sentGeneration == linkGeneration && $0.deadline > t }
            .sorted { ($0.deadline, $0.id) < ($1.deadline, $1.id) }
            .prefix(Engine.pollMaxIds)
        var left = open.map { $0.deadline.timeIntervalSince(t) }.max() ?? 0
        let wantDecision = !s.decided && decisionDeadline != nil
        if wantDecision, let d = decisionDeadline { left = max(left, d.timeIntervalSince(t)) }
        guard !open.isEmpty || wantDecision else { return nil }
        let ms = Int((min(Engine.pollMaxWait, left) * 1000).rounded(.down))
        guard ms > 0 else { return nil }
        return (open.map { $0.id }, ms)
    }

    func maybePoll() {
        guard let l = link, l.kind == .http, welcomed, !pollInFlight, pollTimer == nil, let target = pollTargets() else { return }
        pollInFlight = true
        l.send([Wire.poll(ids: target.ids, waitMs: target.waitMs, clientTimeMs: nowMs)], sid: session?.sid)
    }
}
