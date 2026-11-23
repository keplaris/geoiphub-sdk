import Foundation
import UIKit

final class Engine: TransportListener, PlatformSink, @unchecked Sendable {
    let q = DispatchQueue(label: "com.geoiphub.traffic.state", qos: .utility)
    let hub = ListenerHub()
    let deps: Dependencies

    let decisionSnap = Locked(Decision.pending(mode: .monitor))
    let sidSnap = Locked<String?>(nil)
    let inlineSnap = Locked(InlineState(active: false, hosts: [], token: nil, key: nil))
    let wrapperSnap = Locked<WrapperInfo?>(nil)
    let startedSnap = Locked(false)

    var appKey: String?
    var options = GeoIPHubOptions()
    var started = false
    var dormantError: SdkError?
    var consent = true
    var hostModules = Modules()
    var cfg: RemoteConfig?
    var killed = false
    var disabledUntilRestart = false
    var badKey = false
    var foreground = false
    var net = NetFacts.unknown
    var netKnown = false
    var scam = ScamFacts.empty
    var location: HostLocation?
    var accountHash: String?
    var identity: InstallIdentity?
    var app: AppIdentity?
    var endpoints = Endpoints.make(base: nil, appKey: "")
    let pins = PinEvaluator()
    var configStore: ConfigStore
    var integrity: IntegrityRunning?
    var attestor: Attesting?
    var platformRunning = false
    var strictCollectors = false

    var session: SessionState?
    var serverMode: Mode?
    var lastBackgroundAt: Date?
    var link: Transport?
    var linkGeneration = 0
    var welcomed = false
    var preferHTTP = false
    var attempts = 0
    var retryTimer: DispatchWorkItem?
    var lingerTimer: DispatchWorkItem?
    var lingerExpired = false
    var idleClosed = false
    var decisionTimer: DispatchWorkItem?
    var fpTimer: DispatchWorkItem?
    var fpDirty = false
    var outbox: [JSON] = []
    var pending: [String: PendingRequest] = [:]
    var nextReq = 0
    var integrityResult: JSON?
    var integrityRan = false
    var probeFacts = ProbeFacts()
    var probesRunning = false
    var inlineInFlight = false
    var inlineTimer: DispatchWorkItem?
    var decisionDeadline: Date?
    var pollInFlight = false
    var pollTimer: DispatchWorkItem?

    init(deps: Dependencies) {
        self.deps = deps
        configStore = ConfigStore(defaults: deps.defaults)
    }

    var now: Date { deps.now() }

    var nowMs: Int64 { Int64((now.timeIntervalSince1970 * 1000).rounded()) }

    var consentOK: Bool { consent }

    var active: Bool {
        started && dormantError == nil && consentOK && !killed && !disabledUntilRestart
    }

    var effectiveMode: Mode {
        if options.monitorOnly { return .monitor }
        return serverMode ?? cfg?.enforcement ?? .monitor
    }

    func off(_ name: String) -> Bool { cfg?.isOff(name) ?? false }

    var modScam: Bool { hostModules.scam && !off("scam") }
    var modInput: Bool { hostModules.input && !off("input") }
    var modTouch: Bool { hostModules.touchBehaviour && !off("touch") && !options.childDirected }
    var modMotion: Bool { hostModules.motion && !off("motion") }
    var modProbes: Bool { hostModules.networkProbes && !off("net_probe") }
    var modAttest: Bool { hostModules.attestation && !off("attest") }
    var modLoc: Bool { hostModules.hostLocation && !off("loc") && !options.childDirected }
    var modIntegrity: Bool { (integrity?.version != nil) && !off("integrity") }
    var inlineEnabled: Bool { !(options.inline?.hosts.isEmpty ?? true) && !off("inline") }

    var maxChecks: Int { cfg?.maxChecks ?? 20 }
    var maxEvents: Int { cfg?.maxEvents ?? 50 }
    var bgSessionLimit: TimeInterval { TimeInterval(cfg?.bgSessionS ?? 1800) }

    func collectorsWanted() -> ActiveCollectors {
        let collect = options.collection == .full || strictCollectors
        return ActiveCollectors(scam: modScam && collect, input: modInput && collect, touch: modTouch && collect)
    }

    func start(appKey key: String, options opts: GeoIPHubOptions) {
        if started, appKey == key { return }
        if started { stopOnQueue() }
        options = opts
        options.checkTimeout = opts.clampedCheckTimeout
        Log.shared.setLevel(opts.logLevel)
        hub.setQueue(opts.callbackQueue)
        hostModules = opts.modules
        appKey = key
        started = true
        startedSnap.set(true)
        badKey = false
        killed = false
        disabledUntilRestart = false
        dormantError = nil
        guard Patterns.appKey.matches(key) else {
            dormantError = SdkError(code: .invalidArgument, message: "The app key does not have the expected shape.")
            Log.shared.error("invalid app key shape; the SDK stays dormant")
            setDecision(.failedOpen(dormantError!, mode: effectiveMode))
            hub.emit(.error(dormantError!), now: now)
            return
        }
        consent = !opts.consentRequired
        if let (c, at) = configStore.load(appKey: key) {
            cfg = c
            if c.kill && now.timeIntervalSince(at) < c.ttl { killed = true }
        } else {
            cfg = nil
        }
        app = deps.platform.appIdentity()
        let allowEndpoint = key.hasPrefix("ak_test_") || app?.debuggable == true
        if opts.endpoint != nil && !allowEndpoint { Log.shared.warn("endpoint override ignored on a release build with a live key") }
        endpoints = Endpoints.make(base: allowEndpoint ? opts.endpoint : nil, appKey: key)
        if integrity == nil { integrity = deps.makeIntegrity() }
        if let app { attestor = deps.makeAttestor(app, deps.defaults) }
        if modAttest && !killed { attestor?.prepare() }
        setDecision(.pending(mode: effectiveMode))
        if killed {
            failOpenAll(SdkError(code: .disabled, message: "Collection is switched off by remote configuration."))
            return
        }
        if !consentOK {
            setDecision(.failedOpen(SdkError(code: .consentRequired, message: "Consent is required and not given."), mode: effectiveMode))
        }
        activate()
    }

    func activate() {
        guard active else { return }
        if identity == nil {
            identity = Identity.load(store: deps.store, defaults: deps.defaults, now: now)
        }
        updateInlineSnapshot()
        if !platformRunning {
            platformRunning = true
            deps.platform.start(sink: self, collectors: collectorsWanted())
        } else {
            deps.platform.update(collectors: collectorsWanted())
        }
        if decisionSnap.get().failOpen && decisionSnap.get().error?.code == .consentRequired {
            setDecision(.pending(mode: effectiveMode))
        }
        evaluate()
    }

    func deactivate(error: SdkError) {
        closeLink(idle: false)
        cancelTimers()
        outbox = []
        if platformRunning {
            platformRunning = false
            deps.platform.stop()
        }
        strictCollectors = false
        failPending(error)
        setDecision(.failedOpen(error, mode: effectiveMode))
        updateInlineSnapshot()
    }

    func stopOnQueue() {
        guard started else { return }
        let e = SdkError(code: .notStarted, message: "The SDK was stopped.")
        closeLink(idle: false)
        cancelTimers()
        failPending(e)
        if platformRunning {
            platformRunning = false
            deps.platform.stop()
        }
        deps.platform.hideBlock()
        strictCollectors = false
        started = false
        startedSnap.set(false)
        session = nil
        sidSnap.set(nil)
        serverMode = nil
        outbox = []
        accountHash = nil
        location = nil
        probeFacts = ProbeFacts()
        integrityResult = nil
        integrityRan = false
        attempts = 0
        preferHTTP = false
        idleClosed = false
        lingerExpired = false
        dormantError = nil
        inlineSnap.update { $0 = InlineState(active: false, hosts: [], token: nil, key: $0.key) }
        decisionSnap.set(.pending(mode: effectiveMode))
    }

    func cancelTimers() {
        retryTimer?.cancel()
        retryTimer = nil
        lingerTimer?.cancel()
        lingerTimer = nil
        decisionTimer?.cancel()
        decisionTimer = nil
        fpTimer?.cancel()
        fpTimer = nil
        inlineTimer?.cancel()
        inlineTimer = nil
        resetPoll()
    }

    func failOpenAll(_ e: SdkError) {
        failPending(e)
        setDecision(.failedOpen(e, mode: effectiveMode))
        hub.emit(.error(e), now: now)
    }

    func setDecision(_ d: Decision) {
        let old = decisionSnap.update { v -> Decision in
            let o = v
            v = d
            return o
        }
        guard old != d else { return }
        hub.emit(.decision(d), now: now)
        if d.enforced && d.state == .block {
            hub.emit(.blocked(d), now: now)
            if options.blockScreen { showBlockScreen() }
        }
    }

    func showBlockScreen() {
        let t = options.blockScreenText
        let title = t?.title ?? "Access blocked"
        let message = t?.message ?? "Access to this app has been restricted."
        let ref = sidSnap.get().map { String($0.prefix(8)) }
        deps.platform.showBlock(title: title, message: message, reference: ref)
    }

    func evaluate() {
        guard active else { return }
        if foreground && netKnown && !net.satisfied && decisionSnap.get().state == .pending {
            setDecision(.failedOpen(SdkError(code: .offline, message: "No network."), mode: effectiveMode))
        }
        let wantSession = !pending.isEmpty || (options.collection == .full && !idleClosed)
        let can = foreground && (net.satisfied || !netKnown) && !badKey
        if can && wantSession {
            if link == nil && retryTimer == nil { openLink() }
        } else if !foreground, link != nil {
            closeLink(idle: false)
        }
    }

    func openLink() {
        guard appKey != nil else { return }
        linkGeneration += 1
        welcomed = false
        let kind: TransportKind = preferHTTP ? .http : .webSocket
        resetPoll()
        let t = deps.makeTransport(kind, endpoints, q, pins)
        t.listener = self
        link = t
        t.open()
    }

    func closeLink(idle: Bool) {
        if let l = link {
            l.listener = nil
            l.close()
        }
        link = nil
        welcomed = false
        resetPoll()
        if idle { idleClosed = true }
        lingerTimer?.cancel()
        lingerTimer = nil
    }

    func helloMessage() -> JSON {
        let tz = TimeZone.current.secondsFromGMT(for: now) / 60
        let input = HelloInput(
            appKey: appKey ?? "",
            sid: session?.sid,
            clientTimeMs: nowMs,
            tzOffsetMin: tz,
            mode: options.collection,
            child: options.childDirected,
            cfgVersion: cfgVersionForHello(),
            app: app ?? AppIdentity(bundleId: "unknown", version: "0"),
            sdkVersion: GeoIPHubVersion.sdk,
            wrapper: wrapperSnap.get(),
            integrityVersion: modIntegrity ? integrity?.version : nil)
        return Wire.hello(input)
    }

    func cfgVersionForHello() -> Int {
        guard let c = cfg, let key = appKey, let (_, at) = configStore.load(appKey: key) else { return 0 }
        return now.timeIntervalSince(at) < c.ttl ? c.version : 0
    }

    func transportDidOpen(_ transport: Transport) {
        guard transport === link else { return }
        transport.send([helloMessage()], sid: session?.sid)
        if session == nil, decisionTimer == nil {
            decisionDeadline = now.addingTimeInterval(deps.decisionWait)
            let t = DispatchWorkItem { [weak self] in
                guard let self else { return }
                self.decisionTimer = nil
                self.decisionDeadline = nil
                if self.decisionSnap.get().state == .pending {
                    self.setDecision(.failedOpen(SdkError(code: .timeout, message: "No session decision in time."), mode: self.effectiveMode))
                    self.scheduleLinger()
                }
            }
            decisionTimer = t
            q.asyncAfter(deadline: .now() + deps.decisionWait, execute: t)
        }
    }

    func transport(_ transport: Transport, didReceive messages: [JSON]) {
        guard transport === link else { return }
        for m in messages {
            handle(ServerMessage.parse(m))
            if link !== transport { break }
        }
    }

    func transport(_ transport: Transport, didFail failure: TransportFailure) {
        guard transport === link else { return }
        let hadWelcome = welcomed
        link = nil
        welcomed = false
        resetPoll()
        lingerTimer?.cancel()
        lingerTimer = nil
        guard active else { return }
        if transport.kind == .webSocket && !hadWelcome && !preferHTTP && failure != .tooLarge {
            preferHTTP = true
            evaluate()
            return
        }
        if transport.kind == .webSocket && hadWelcome {
            scheduleRetry(minDelay: 0, error: nil)
            return
        }
        preferHTTP = false
        let e = SdkError(code: .network, message: "Socket and HTTP both failed.")
        failPending(e)
        if decisionSnap.get().state == .pending {
            setDecision(.failedOpen(e, mode: effectiveMode))
        }
        hub.emit(.error(e), now: now)
        scheduleRetry(minDelay: 0, error: e)
    }

    func scheduleRetry(minDelay: TimeInterval, error: SdkError?) {
        guard retryTimer == nil, active, !badKey else { return }
        guard attempts < Backoff.maxAttempts else {
            Log.shared.info("reconnect attempts used up for this foreground period")
            return
        }
        let delay = max(minDelay, Backoff.delay(attempt: attempts, random: deps.random))
        attempts += 1
        let t = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.retryTimer = nil
            self.evaluate()
        }
        retryTimer = t
        q.asyncAfter(deadline: .now() + delay, execute: t)
    }

    func resetRetries() {
        attempts = 0
        retryTimer?.cancel()
        retryTimer = nil
    }

    func scheduleLinger() {
        guard options.collection == .full else { return }
        lingerTimer?.cancel()
        lingerExpired = false
        let t = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.lingerTimer = nil
            self.lingerExpired = true
            if self.pending.isEmpty { self.closeLink(idle: true) }
        }
        lingerTimer = t
        q.asyncAfter(deadline: .now() + deps.linger, execute: t)
    }

    func afterRequestFinished() {
        guard pending.isEmpty else { return }
        if options.collection == .strict {
            closeLink(idle: true)
            if strictCollectors {
                strictCollectors = false
                deps.platform.update(collectors: collectorsWanted())
            }
        } else if lingerExpired || idleClosed {
            closeLink(idle: true)
        }
    }

    func handle(_ m: ServerMessage) {
        switch m {
        case .welcome(let sid, let nonce, _):
            onWelcome(sid: sid, nonce: nonce)
        case .ping(let n, _):
            link?.send([Wire.pong(n: n, clientTimeMs: nowMs)], sid: session?.sid)
        case .cfg(let c):
            onConfig(c)
        case .decision(let d):
            onDecision(d)
        case .verdict(let v):
            onVerdict(v)
        case .link(let t):
            onToken(t, inline: false)
        case .inline(let t):
            onToken(t, inline: true)
        case .err(let e):
            onError(e)
        case .unknown:
            break
        }
    }

    func onWelcome(sid: String, nonce: String) {
        welcomed = true
        attempts = 0
        idleClosed = false
        let nonceBytes = Crypto.base64urlDecode(nonce) ?? Data()
        let isNew = session?.sid != sid
        if isNew {
            session = SessionState(sid: sid, nonce: nonce, nonceBytes: nonceBytes)
            sidSnap.set(sid)
            serverMode = nil
            integrityResult = nil
            integrityRan = false
            probeFacts = ProbeFacts()
            deps.platform.resetSessionCounters()
            if decisionSnap.get().state != .pending || decisionSnap.get().failOpen {
                setDecision(.pending(mode: effectiveMode))
            }
            hub.emit(.sessionStarted(sid), now: now)
            attestor?.prepare()
        } else {
            session?.nonce = nonce
            session?.nonceBytes = nonceBytes
        }
        if pins.lastPassedBuiltIn, let p = cfg?.pins { pins.setExtraPins(p) }
        if modProbes, let r = pins.result, probeFacts.pin != r {
            probeFacts.pin = r
            fpDirty = true
        }
        if session?.lockSet == nil { session?.lockSet = .some(deps.platform.lockSet()) }
        flushOutbox()
        if isNew {
            if let h = accountHash, !options.childDirected { send(Wire.account(hash: h)) }
            let sid = sid
            runIntegrity { [weak self] in
                guard let self, self.session?.sid == sid, self.session?.fpSeq == 0 else {
                    self?.markDirty()
                    return
                }
                self.sendFp(input: nil)
            }
            runProbes()
        } else if fpDirty {
            sendFp(input: nil)
        }
        if inlineEnabled { maybeRequestInline(force: isNew) }
        resendPending()
        if session?.decided == true && decisionTimer == nil { scheduleLinger() }
    }

    func onConfig(_ c: RemoteConfig) {
        cfg = c
        if let key = appKey { configStore.save(c, appKey: key, at: now) }
        if pins.lastPassedBuiltIn { pins.setExtraPins(c.pins) }
        if c.kill {
            killed = true
            let e = SdkError(code: .disabled, message: "Collection is switched off by remote configuration.")
            deactivate(error: e)
            hub.emit(.error(e), now: now)
            return
        }
        if platformRunning { deps.platform.update(collectors: collectorsWanted()) }
        updateInlineSnapshot()
        markDirty()
    }

    func onDecision(_ d: ServerDecision) {
        decisionTimer?.cancel()
        decisionTimer = nil
        decisionDeadline = nil
        if session?.decided == true && !decisionSnap.get().failOpen && decisionSnap.get().state != .pending { return }
        session?.decided = true
        if let m = d.mode {
            serverMode = m
        } else if d.applied == .block {
            serverMode = .enforce
        }
        let mode = effectiveMode
        let enforced = mode == .enforce && d.applied == .block
        let decision = Decision(state: enforced ? .block : .allow, enforced: enforced, decided: d.decided ?? d.applied,
                                mode: mode, verdict: d.verdict, failOpen: false, error: nil)
        setDecision(decision)
        scheduleLinger()
    }

    func onError(_ e: ServerError) {
        if let id = e.id {
            if let p = pending[id] { requestError(p, e) }
            return
        }
        let code: ErrorCode
        var retry = true
        switch e.code {
        case .badWebsite:
            code = .badKey
            badKey = true
            retry = false
        case .disabled:
            code = .disabled
            disabledUntilRestart = true
            retry = false
        case .rateLimited: code = .rateLimited
        case .unavailable: code = .unavailable
        case .tooLarge, .badMessage:
            code = .protocol
            retry = false
        default: code = .protocol
        }
        let err = SdkError(code: code, message: "The server ended the session (\(e.code.rawValue)).")
        closeLink(idle: false)
        session = nil
        sidSnap.set(nil)
        failPending(err)
        setDecision(.failedOpen(err, mode: effectiveMode))
        hub.emit(.error(err), now: now)
        if code == .badKey || code == .disabled {
            if platformRunning {
                platformRunning = false
                deps.platform.stop()
            }
            updateInlineSnapshot()
        }
        if retry {
            scheduleRetry(minDelay: TimeInterval(e.retryMs ?? 0) / 1000, error: err)
        } else {
            attempts = Backoff.maxAttempts
        }
    }

    func send(_ m: JSON) {
        if let l = link, welcomed {
            l.send([m], sid: session?.sid)
        } else {
            enqueue(m)
        }
    }

    func enqueue(_ m: JSON) {
        outbox.append(m)
        var bytes = outbox.reduce(0) { $0 + $1.byteCount }
        var evCount = outbox.filter { $0["t"]?.string == "ev" }.count
        while (bytes > 64 * 1024 || evCount > 50), let i = outbox.firstIndex(where: { $0["t"]?.string == "ev" }) {
            bytes -= outbox[i].byteCount
            outbox.remove(at: i)
            evCount -= 1
            session?.evDropped += 1
        }
        while bytes > 64 * 1024, !outbox.isEmpty {
            bytes -= outbox[0].byteCount
            outbox.removeFirst()
        }
    }

    func flushOutbox() {
        guard let l = link, welcomed, !outbox.isEmpty else { return }
        let msgs = outbox
        outbox = []
        l.send(msgs, sid: session?.sid)
    }

    func platformForeground(_ fg: Bool) {
        q.async { self.setForeground(fg) }
    }

    func setForeground(_ fg: Bool) {
        guard active else {
            foreground = fg
            return
        }
        if fg == foreground { return }
        foreground = fg
        if fg {
            if let bg = lastBackgroundAt, now.timeIntervalSince(bg) > bgSessionLimit {
                session = nil
                sidSnap.set(nil)
                serverMode = nil
                setDecision(.pending(mode: effectiveMode))
            }
            lastBackgroundAt = nil
            resetRetries()
            preferHTTP = false
            idleClosed = false
            lingerExpired = false
            if session != nil { enqueueEvent("fg", detail: nil) }
            deps.platform.refreshNetwork()
            evaluate()
            if inlineEnabled { maybeRequestInline(force: false) }
        } else {
            lastBackgroundAt = now
            if session != nil { enqueueEvent("bg", detail: nil) }
            retryTimer?.cancel()
            retryTimer = nil
            inlineTimer?.cancel()
            inlineTimer = nil
            closeLink(idle: false)
        }
    }

    func platformNetwork(_ f: NetFacts) {
        q.async { self.setNetwork(f) }
    }

    func setNetwork(_ f: NetFacts) {
        let old = net
        let wasKnown = netKnown
        net = f
        netKnown = true
        guard active else { return }
        if wasKnown {
            if old.transports != f.transports { enqueueEvent("net_change", detail: ["transport": .array(f.transports.map { .string($0) })]) }
            if (old.vpn ?? false) != (f.vpn ?? false) { enqueueEvent(f.vpn == true ? "vpn_on" : "vpn_off", detail: nil) }
            if (old.proxy?.set ?? false) != (f.proxy?.set ?? false) { enqueueEvent(f.proxy?.set == true ? "proxy_on" : "proxy_off", detail: nil) }
        }
        if old != f { markDirty() }
        if f.satisfied && (!old.satisfied || !wasKnown) {
            resetRetries()
            preferHTTP = false
            if decisionSnap.get().error?.code == .offline { setDecision(.pending(mode: effectiveMode)) }
        }
        if wasKnown && old.transports != f.transports && welcomed { runProbes() }
        evaluate()
    }

    func platformScam(_ f: ScamFacts, events: [String]) {
        q.async {
            let changed = self.scam != f
            self.scam = f
            guard self.active else { return }
            for e in events { self.enqueueEvent(e, detail: nil) }
            if changed { self.markDirty() }
        }
    }

    func platformAutomation() {
        q.async {
            guard self.active else { return }
            self.enqueueEvent("auto_input", detail: nil)
        }
    }

    func updateInlineSnapshot() {
        let hosts = options.inline?.hosts ?? []
        let on = active && inlineEnabled
        inlineSnap.update { s in
            s.active = on
            s.hosts = hosts
            if !on { s.token = nil }
        }
    }
}
