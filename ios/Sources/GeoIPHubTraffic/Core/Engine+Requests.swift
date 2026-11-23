import Foundation
import UIKit

extension Engine {
    func nextId(_ prefix: String) -> String {
        nextReq += 1
        return prefix + String(nextReq)
    }

    func gateError() -> SdkError? {
        if !started { return SdkError(code: .notStarted, message: "Call start() first.") }
        if let d = dormantError { return d }
        if !consentOK { return SdkError(code: .consentRequired, message: "Consent is required and not given.") }
        if killed || disabledUntilRestart { return SdkError(code: .disabled, message: "The SDK is switched off for this app key.") }
        if badKey { return SdkError(code: .badKey, message: "The server refused the app key.") }
        return nil
    }

    func check(action: String, nonce: String?, timeout: TimeInterval?, completion: @escaping @Sendable (CheckResult) -> Void) {
        let mode = effectiveMode
        let sid = sidSnap.get()
        func fail(_ e: SdkError) {
            let r = CheckResult.failedOpen(e, mode: mode, sessionId: sid)
            deliver(r, completion)
        }
        if let e = gateError() { return fail(e) }
        guard Patterns.action.matches(action) else {
            return fail(SdkError(code: .invalidArgument, message: "Action names are 1 to 32 characters of a-z, 0-9 and _, not starting with _."))
        }
        if let n = nonce, !Patterns.nonce.matches(n) {
            return fail(SdkError(code: .invalidArgument, message: "The nonce must be 1 to 64 URL-safe characters."))
        }
        if netKnown && !net.satisfied { return fail(SdkError(code: .offline, message: "No network.")) }
        let used = (session?.checks ?? 0) + pending.values.filter { $0.isCheck && $0.preparedSid == nil }.count
        if used >= maxChecks { return fail(SdkError(code: .checkLimit, message: "Too many checks in this session.")) }
        let t = GeoIPHubOptions.clampTimeout(timeout ?? options.checkTimeout)
        let p = PendingRequest(id: nextId("c"), kind: .check(action: action, nonce: nonce), deadline: now.addingTimeInterval(t), timeout: t)
        p.onCheck = { r in completion(r) }
        addPending(p) { [weak self] in
            self?.finishCheck(p, .failedOpen(SdkError(code: .timeout, message: "No verdict within \(Int(t * 1000)) ms."), mode: self?.effectiveMode ?? mode, sessionId: self?.sidSnap.get()))
        }
        if options.collection == .strict && !strictCollectors {
            strictCollectors = true
            if platformRunning { deps.platform.update(collectors: collectorsWanted()) }
        }
        if attempts >= Backoff.maxAttempts { resetRetries() }
        idleClosed = false
        if welcomed && session != nil { prepare(p) } else { evaluate() }
    }

    func deliver(_ r: CheckResult, _ completion: @escaping @Sendable (CheckResult) -> Void) {
        hub.callbackQueue.async { completion(r) }
        hub.emit(.checkCompleted(r), now: now)
    }

    func addPending(_ p: PendingRequest, onTimeout: @escaping () -> Void) {
        pending[p.id] = p
        let timer = DispatchWorkItem { [weak self, weak p] in
            guard let self, let p, self.pending[p.id] === p else { return }
            onTimeout()
        }
        p.timer = timer
        q.asyncAfter(deadline: .now() + p.timeout, execute: timer)
    }

    func finishCheck(_ p: PendingRequest, _ r: CheckResult) {
        guard pending[p.id] === p else { return }
        pending[p.id] = nil
        p.timer?.cancel()
        if let c = p.onCheck { deliver(r, c) }
        p.onCheck = nil
        afterRequestFinished()
    }

    func finishToken(_ p: PendingRequest, _ t: ServerToken?) {
        guard pending[p.id] === p else { return }
        pending[p.id] = nil
        p.timer?.cancel()
        let f = p.onToken
        p.onToken = nil
        f?(t)
        afterRequestFinished()
    }

    func failPending(_ e: SdkError) {
        let list = Array(pending.values)
        for p in list {
            switch p.kind {
            case .check:
                finishCheck(p, .failedOpen(e, mode: effectiveMode, sessionId: sidSnap.get()))
            case .link, .inline:
                finishToken(p, nil)
            }
        }
    }

    func prepare(_ p: PendingRequest) {
        guard let s = session, welcomed, pending[p.id] === p else { return }
        switch p.kind {
        case .link:
            p.message = Wire.link(id: p.id)
            p.preparedSid = s.sid
            sendRequest(p)
        case .inline:
            guard let key = inlineSnap.get().key else {
                finishToken(p, nil)
                return
            }
            p.message = Wire.inline(id: p.id, jkt: key.thumbprint)
            p.preparedSid = s.sid
            sendRequest(p)
        case .check(let action, let nonce):
            guard p.state == .waiting else { return }
            p.state = .preparing
            p.preparedSid = s.sid
            session?.checks += 1
            let binding = Crypto.checkBinding(sid: s.sid, id: p.id, action: action, nonce: nonce, serverNonce: s.nonce)
            let remaining = max(0, p.deadline.timeIntervalSince(now))
            let budget = max(0.15, min(1.2, remaining * 0.4))
            let group = DispatchGroup()
            let motion = Locked<MotionSample?>(nil)
            let att = Locked<AttestationResult?>(nil)
            let withMotion = motionOnCheck(action)
            let cap = withMotion ? max(0.15, min(Engine.motionCap, remaining * 0.6)) : budget
            if withMotion {
                group.enter()
                deps.motion.sample(window: min(Engine.motionWindow, max(0.1, cap - 0.05))) { m in
                    motion.set(m)
                    group.leave()
                }
            }
            if modAttest, let a = attestor {
                group.enter()
                a.attest(binding: binding, timeout: budget) { r in
                    att.set(r)
                    group.leave()
                }
            }
            if modIntegrity {
                group.enter()
                q.async {
                    self.runIntegrity { group.leave() }
                }
            }
            let once = Once()
            let send: @Sendable () -> Void = { [weak self] in
                guard once.run(), let self, self.pending[p.id] === p else { return }
                var acct: String?
                if !self.options.childDirected { acct = self.accountHash }
                var jkt: String?
                if self.inlineEnabled { jkt = self.inlineSnap.get().key?.thumbprint }
                var fields: JSON?
                if self.modTouch, let f = self.deps.platform.takeFields() {
                    fields = ["marked": .int(Int64(f.marked)), "paste": .int(Int64(f.pastes)), "dwell_b": .string(f.dwellBucket), "app_switch": .int(Int64(f.appSwitches))]
                }
                let input = self.modInput ? self.deps.platform.takeInput() : nil
                if self.fpDirty || (input?.total ?? 0) > 0 || self.options.collection == .strict && self.session?.fpSeq == 0 {
                    self.sendFp(input: input)
                }
                p.message = Wire.check(id: p.id, action: action, nonce: nonce, acct: acct, jkt: jkt,
                                       motion: motion.get()?.json, fields: fields, att: att.get()?.json)
                p.state = .sent
                self.sendRequest(p)
            }
            group.notify(queue: q, execute: send)
            let q = self.q
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + cap + 0.05) { q.async(execute: send) }
        }
    }

    static let motionWindow: TimeInterval = 1.0
    static let motionCap: TimeInterval = 1.5
    static let sensitiveActions: Set<String> = ["payment", "transfer", "payee_add", "withdrawal", "password_reset"]

    func motionOnCheck(_ action: String) -> Bool {
        guard modMotion else { return false }
        switch options.motionOnCheck {
        case .always: return true
        case .never: return false
        case .sensitive: return Engine.sensitiveActions.contains(action)
        }
    }

    func sendRequest(_ p: PendingRequest) {
        guard let m = p.message else { return }
        p.state = .sent
        guard let l = link, welcomed, let s = session, s.sid == p.preparedSid else {
            evaluate()
            return
        }
        p.sentGeneration = linkGeneration
        l.send([m], sid: s.sid)
    }

    func resendPending() {
        guard let s = session else { return }
        for id in pending.keys.sorted() {
            guard let p = pending[id] else { continue }
            switch p.state {
            case .waiting:
                prepare(p)
            case .preparing:
                continue
            case .sent:
                if p.sentGeneration == linkGeneration { continue }
                if p.preparedSid == s.sid {
                    sendRequest(p)
                } else {
                    p.state = .waiting
                    p.message = nil
                    p.preparedSid = nil
                    prepare(p)
                }
            }
        }
    }

    func requestError(_ p: PendingRequest, _ e: ServerError) {
        if e.code == .notReady && !p.notReadyRetried {
            p.notReadyRetried = true
            q.asyncAfter(deadline: .now() + 0.25) { [weak self] in
                guard let self, self.pending[p.id] === p else { return }
                p.sentGeneration = -1
                self.sendRequest(p)
            }
            return
        }
        let code: ErrorCode
        switch e.code {
        case .checkLimit: code = .checkLimit
        case .rateLimited: code = .rateLimited
        case .disabled: code = .disabled
        case .tooLarge, .badMessage: code = .protocol
        default: code = .unavailable
        }
        switch p.kind {
        case .check:
            let err = SdkError(code: code, message: "The check failed on the server (\(e.code.rawValue)).")
            finishCheck(p, .failedOpen(err, mode: effectiveMode, sessionId: sidSnap.get()))
        case .link:
            finishToken(p, nil)
        case .inline:
            finishToken(p, nil)
        }
        if code == .protocol { hub.emit(.error(SdkError(code: .protocol, message: "The server refused a message (\(e.code.rawValue)).")), now: now) }
    }

    func onVerdict(_ v: ServerVerdict) {
        guard let p = pending[v.id], p.isCheck else { return }
        let mode: Mode = options.monitorOnly ? .monitor : v.mode
        let action: Action = mode == .enforce ? v.applied : .allow
        let exp = v.exp > 0 ? Date(timeIntervalSince1970: TimeInterval(v.exp)) : nil
        let r = CheckResult(action: action, decided: v.decided, verdict: v.verdict, mode: mode, score: v.score,
                            scamRisk: v.scamRisk, agent: v.agent, reasons: v.reasons, token: v.token, tokenExpiresAt: exp,
                            sessionId: sidSnap.get(), failOpen: false, error: nil)
        finishCheck(p, r)
    }

    func onToken(_ t: ServerToken, inline: Bool) {
        guard let p = pending[t.id] else { return }
        switch p.kind {
        case .link where !inline, .inline where inline:
            finishToken(p, t)
        default:
            return
        }
    }

    func linkToken(completion: @escaping @Sendable (String?) -> Void) {
        let cq = hub.callbackQueue
        guard gateError() == nil, !off("link"), !(netKnown && !net.satisfied) else {
            cq.async { completion(nil) }
            return
        }
        let t = options.checkTimeout
        let p = PendingRequest(id: nextId("l"), kind: .link, deadline: now.addingTimeInterval(t), timeout: t)
        p.onToken = { tok in
            let value = tok.flatMap { $0.token }
            cq.async { completion(value) }
        }
        addPending(p) { [weak self] in self?.finishToken(p, nil) }
        if attempts >= Backoff.maxAttempts { resetRetries() }
        idleClosed = false
        if welcomed && session != nil { prepare(p) } else { evaluate() }
    }

    func maybeRequestInline(force: Bool) {
        guard active, inlineEnabled, foreground, !inlineInFlight else { return }
        var snap = inlineSnap.get()
        if snap.key == nil {
            let k = deps.makeProofKey()
            inlineSnap.update { $0.key = k }
            snap.key = k
        }
        guard snap.key != nil else { return }
        if !force, let tok = snap.token, now < tok.refreshAt {
            scheduleInlineRefresh(tok)
            return
        }
        inlineInFlight = true
        let p = PendingRequest(id: nextId("i"), kind: .inline, deadline: now.addingTimeInterval(10), timeout: 10)
        p.onToken = { [weak self] tok in
            guard let self else { return }
            self.inlineInFlight = false
            guard let tok else {
                self.scheduleInlineRetry()
                return
            }
            let it = InlineToken(token: tok.token, exp: Date(timeIntervalSince1970: TimeInterval(tok.exp)), fallbackIat: self.now)
            self.inlineSnap.update { $0.token = it }
            self.scheduleInlineRefresh(it)
        }
        addPending(p) { [weak self] in self?.finishToken(p, nil) }
        idleClosed = false
        if welcomed && session != nil { prepare(p) } else { evaluate() }
    }

    func scheduleInlineRefresh(_ tok: InlineToken) {
        inlineTimer?.cancel()
        let delay = max(1, tok.refreshAt.timeIntervalSince(now))
        let t = DispatchWorkItem { [weak self] in
            self?.inlineTimer = nil
            self?.maybeRequestInline(force: true)
        }
        inlineTimer = t
        q.asyncAfter(deadline: .now() + delay, execute: t)
    }

    func scheduleInlineRetry() {
        inlineTimer?.cancel()
        let t = DispatchWorkItem { [weak self] in
            self?.inlineTimer = nil
            self?.maybeRequestInline(force: true)
        }
        inlineTimer = t
        q.asyncAfter(deadline: .now() + 30, execute: t)
    }

    func identify(_ accountId: String?) {
        guard !options.childDirected else { return }
        guard let id = accountId else {
            accountHash = nil
            if active { send(Wire.account(hash: nil)) }
            return
        }
        guard !id.isEmpty, id.utf8.count <= 1024, let key = appKey else {
            hub.emit(.error(SdkError(code: .invalidArgument, message: "The account id must be 1 to 1024 bytes.")), now: now)
            return
        }
        let h = Crypto.accountHash(appKey: key, accountId: id)
        guard h != accountHash else { return }
        accountHash = h
        if active { send(Wire.account(hash: h)) }
    }

    func setConsent(_ granted: Bool) {
        guard started else {
            consent = granted
            return
        }
        guard granted != consent else { return }
        consent = granted
        if granted {
            activate()
        } else {
            let e = SdkError(code: .consentRequired, message: "Consent was withdrawn.")
            session = nil
            sidSnap.set(nil)
            deactivate(error: e)
        }
    }

    func setModule(_ m: Module, _ enabled: Bool) {
        hostModules[m] = enabled
        guard active else { return }
        if platformRunning { deps.platform.update(collectors: collectorsWanted()) }
        markDirty()
    }

    func setLocation(_ l: HostLocation?) {
        location = l
        if active && modLoc { markDirty() }
    }

    func headers(url: URL, method: String) -> [String: String] {
        let s = inlineSnap.get()
        guard s.active, let tok = s.token, let key = s.key, let host = url.host else { return [:] }
        guard let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http" else { return [:] }
        guard InlineSigner.hostMatches(host, patterns: s.hosts) else { return [:] }
        let t = now
        guard tok.exp.timeIntervalSince(t) > 5 else { return [:] }
        guard let proof = InlineSigner.proof(token: tok.token, method: method, url: url, key: key, now: t, jti: Crypto.base64url(Crypto.randomBytes(16))) else { return [:] }
        return ["GeoIPHub-Token": tok.token, "GeoIPHub-Proof": proof]
    }
}
