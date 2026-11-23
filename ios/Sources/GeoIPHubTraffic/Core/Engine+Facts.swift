import Foundation

extension Engine {
    static let defaultStun = [StunServer(host: "stun.geoiphub.com", port: 3478, own: true)]
    static let defaultDnsZone = "d.geoiphub.com"
    static let defaultV4 = "v4.d.geoiphub.com"
    static let defaultV6 = "v6.d.geoiphub.com"

    func markDirty() {
        fpDirty = true
        guard welcomed, session != nil else { return }
        guard options.collection == .full || !pending.isEmpty else { return }
        guard fpTimer == nil else { return }
        let t = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.fpTimer = nil
            if self.fpDirty && self.welcomed { self.sendFp(input: nil) }
        }
        fpTimer = t
        q.asyncAfter(deadline: .now() + deps.fpDebounce, execute: t)
    }

    func sendFp(input: InputFacts?) {
        guard var s = session, s.fpSeq < 1000 else { return }
        s.fpSeq += 1
        session?.fpSeq = s.fpSeq
        fpDirty = false
        fpTimer?.cancel()
        fpTimer = nil
        let taken = input ?? (modInput ? deps.platform.takeInput() : nil)
        let app = buildFpApp(seq: s.fpSeq, evDropped: s.evDropped, input: taken, lockSet: s.lockSet ?? nil)
        send(Wire.fp(app: app))
    }

    func modsJSON() -> JSON {
        ["scam": .bool(modScam), "input": .bool(modInput), "touch": .bool(modTouch), "motion": .bool(modMotion),
         "net_probe": .bool(modProbes), "attest": .bool(modAttest), "a11y": false, "ra_q": false,
         "loc": .bool(modLoc && location != nil), "integrity": .bool(modIntegrity)]
    }

    func buildFpApp(seq: Int, evDropped: Int, input: InputFacts?, lockSet: Bool?) -> JSON {
        let t = now
        var app = JSONObject()
        app.set("seq", seq)
        app["mods"] = modsJSON()
        if evDropped > 0 { app.set("ev_dropped", min(100000, evDropped)) }

        let dev = deps.platform.deviceFacts()
        var hw = JSONObject()
        if !options.childDirected, let m = dev.model { hw.set("model", m) }
        hw.set("os", dev.os)
        hw.set("os_ver", dev.osVersion)
        app["hw"] = hw.json

        if !options.childDirected, let key = appKey, let id = identity {
            var ids = JSONObject()
            ids.set("iid", id.iid)
            ids.set("iid_new", id.created)
            ids.set("iid_age_d", id.ageDays)
            if let v = deps.platform.vendorId() { ids.set("vid_h", Crypto.keyedHash(appKey: key, v)) }
            if id.restored { ids.set("kc", true) }
            app["ids"] = ids.json
        }

        app["locale"] = LocaleFacts.current(now: t).json
        app["clock"] = ["ct": .int(nowMs)]

        var netO = JSONObject()
        if netKnown {
            if !net.transports.isEmpty { netO["transport"] = .array(net.transports.map { .string($0) }) }
            if let v = net.vpn { netO["vpn"] = ["on": .bool(v), "src": "heuristic"] }
            netO.set("metered", net.metered)
            netO.set("constrained", net.constrained)
            if let p = net.proxy {
                var po = JSONObject()
                po.set("set", p.set)
                if p.set {
                    po.set("kind", p.kind)
                    po.set("cls", p.cls)
                    if let hp = p.hostPort, let key = appKey { po.set("h", Crypto.keyedHash(appKey: key, hp)) }
                }
                netO["proxy"] = po.json
            }
        }
        if !netO.isEmpty { app["net"] = netO.json }

        if integrity?.version == nil {
            app["integrity_local"] = .null
        } else if modIntegrity {
            app["integrity_local"] = integrityResult ?? .null
        }

        if modScam {
            let sc = deps.platform.scamSnapshot()
            var so = JSONObject()
            if let c = sc.call {
                so.set("call", c)
                if c { so.set("call_b", ScamFacts.callBucket(startedAt: sc.callStartedAt, now: t)) }
            }
            so.set("cap", sc.capture)
            so.set("mirror", sc.mirror)
            so.set("ext_display", sc.externalDisplays)
            so.set("shots", sc.screenshots)
            app["scam"] = so.json
        }

        var bhvDropped = false
        if modInput, let i = input {
            var io = JSONObject()
            io.set("total", i.total)
            io.set("inj", i.injected)
            if modTouch, i.taps + i.swipes > 0 || i.keyHistogram.contains(where: { $0 > 0 }) {
                var b = JSONObject()
                b.set("taps", i.taps)
                b.set("swipes", i.swipes)
                b["tap_ms"] = .array(i.tapHistogram.map { .int(Int64($0)) })
                b["key_ms"] = .array(i.keyHistogram.map { .int(Int64($0)) })
                if let p = InputFacts.sd(i.pressures) { b["press_sd"] = .double(min(10, (p * 100).rounded() / 100)) }
                if let s = InputFacts.sd(i.sizes) { b["size_sd"] = .double(min(10, (s / 10 * 100).rounded() / 100)) }
                io["bhv"] = b.json
            }
            app["input"] = io.json
        }

        if let l = lockSet { app["attest_local"] = ["lock_set": .bool(l)] }

        if modProbes, let np = probeFacts.json { app["net_probe"] = np }

        if modLoc, let l = location { app["loc"] = l.json(now: t) }

        var out = app.json
        if out.byteCount > 16 * 1024 {
            for drop in ["loc", "input", "net_probe", "scam", "locale"] {
                app[drop] = nil
                bhvDropped = true
                out = app.json
                if out.byteCount <= 16 * 1024 { break }
            }
            if bhvDropped {
                app.set("trunc", true)
                out = app.json
            }
        }
        return out
    }

    func enqueueEvent(_ kind: String, detail: JSON?) {
        guard active, !off("ev") else { return }
        if options.collection == .strict && !strictCollectors { return }
        if session != nil {
            let sent = session?.evSent ?? 0
            if sent >= maxEvents {
                session?.evDropped += 1
                return
            }
            session?.evSent = sent + 1
        }
        send(Wire.ev(kind: kind, atMs: nowMs, detail: detail))
    }

    func runIntegrity(_ done: @escaping @Sendable () -> Void) {
        guard modIntegrity, let ig = integrity else {
            done()
            return
        }
        let set = cfg?.probeSet ?? "i1"
        let params = cfg?.probeParams ?? .object([:])
        ig.run(set: set, params: params) { [weak self] result in
            guard let self else { return }
            self.q.async {
                self.applyIntegrity(result)
                done()
            }
        }
    }

    func applyIntegrity(_ result: JSON?) {
        guard let result else {
            if !integrityRan { integrityRan = true }
            return
        }
        let old = integrityResult
        integrityResult = result
        integrityRan = true
        if old != result { fpDirty = true }
        let wasDebugger = old?["debugger"]?.bool ?? false
        if result["debugger"]?.bool == true && !wasDebugger { enqueueEvent("debugger_on", detail: nil) }
        let oldHooks = old?["hook"]?["n"]?.int ?? 0
        let newHooks = result["hook"]?["n"]?.int ?? 0
        if newHooks > oldHooks { enqueueEvent("hook_seen", detail: ["n": .int(min(1000, newHooks))]) }
    }

    func runProbes() {
        guard active, modProbes, let s = session, welcomed, !probesRunning else { return }
        probesRunning = true
        let e = self
        let sid = s.sid
        let nonceBytes = s.nonceBytes
        let group = DispatchGroup()
        let probes = deps.probes
        if !off("udp") {
            let servers = (cfg?.stun.isEmpty == false ? cfg!.stun : Engine.defaultStun)
            let ownFirst = servers.first { $0.own }
            let fallback = servers.first { !$0.own }
            group.enter()
            let runPublic: @Sendable () -> Void = {
                guard let f = fallback else {
                    group.leave()
                    return
                }
                probes.stun(server: f, transactionId: Crypto.randomBytes(12), timeout: 1.5) { r in
                    e.q.async {
                        e.reportUdp(r, sid: sid)
                        group.leave()
                    }
                }
            }
            if let o = ownFirst, nonceBytes.count >= 12 {
                probes.stun(server: o, transactionId: nonceBytes.prefix(12), timeout: 1.5) { r in
                    e.q.async {
                        e.reportUdp(r, sid: sid)
                        if r.ok { group.leave() } else { runPublic() }
                    }
                }
            } else {
                runPublic()
            }
        }
        if nonceBytes.count >= 10 {
            let zone = cfg?.dnsZone ?? Engine.defaultDnsZone
            let name = "n" + Crypto.hex(nonceBytes.prefix(10)) + "." + zone
            group.enter()
            probes.dns(name: name, timeout: 2.5) { r in
                e.q.async {
                    if e.session?.sid == sid { e.probeFacts.dns = r }
                    group.leave()
                }
            }
        }
        let v4 = cfg?.dualV4 ?? Engine.defaultV4
        let v6 = cfg?.dualV6 ?? Engine.defaultV6
        for (host, isV4) in [(v4, true), (v6, false)] {
            group.enter()
            probes.dual(host: host, sid: sid, timeout: 3) { ok in
                e.q.async {
                    if e.session?.sid == sid {
                        if isV4 { e.probeFacts.v4 = .some(ok) } else { e.probeFacts.v6 = .some(ok) }
                    }
                    group.leave()
                }
            }
        }
        group.notify(queue: q) {
            e.probesRunning = false
            if e.session?.sid == sid { e.markDirty() }
        }
    }

    func reportUdp(_ r: StunResult, sid: String) {
        guard session?.sid == sid, active else { return }
        send(Wire.udp(r))
    }
}
