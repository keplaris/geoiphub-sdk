import Foundation
import ObjectiveC

protocol IntegrityRunning: AnyObject, Sendable {
    var version: String? { get }
    func run(set: String, params: JSON, completion: @escaping @Sendable (JSON?) -> Void)
}

final class IntegrityBridge: IntegrityRunning, @unchecked Sendable {
    private typealias VersionFn = @convention(c) (AnyClass, Selector) -> Unmanaged<NSString>?
    private typealias RunFn = @convention(c) (AnyClass, Selector, NSString, NSString) -> Unmanaged<NSString>?

    private let cls: AnyClass?
    let version: String?
    private let queue = DispatchQueue(label: "com.geoiphub.traffic.integrity", qos: .utility)
    private let busy = Locked(false)
    static let timeout: TimeInterval = 0.15

    init(className: String = "GHIntegrity", sdkVersion: String = GeoIPHubVersion.sdk) {
        guard let c = NSClassFromString(className) else {
            cls = nil
            version = nil
            return
        }
        let vSel = NSSelectorFromString("moduleVersion")
        let rSel = NSSelectorFromString("runWithSet:params:")
        guard let meta = object_getClass(c), IntegrityBridge.returnsObject(meta, vSel), IntegrityBridge.returnsObject(meta, rSel),
              let imp = class_getMethodImplementation(meta, vSel) else {
            cls = nil
            version = nil
            return
        }
        let fn = unsafeBitCast(imp, to: VersionFn.self)
        let v = fn(c, vSel)?.takeUnretainedValue() as String?
        guard let v, Patterns.semver.matches(v), IntegrityBridge.compatible(v, sdkVersion) else {
            if v != nil { Log.shared.warn("integrity module version does not match the SDK; not used") }
            cls = nil
            version = nil
            return
        }
        cls = c
        version = v
    }

    static func returnsObject(_ meta: AnyClass, _ sel: Selector) -> Bool {
        guard let m = class_getInstanceMethod(meta, sel), let enc = method_getTypeEncoding(m) else { return false }
        return enc.pointee == UInt8(ascii: "@")
    }

    static func compatible(_ a: String, _ b: String) -> Bool {
        let pa = a.split(separator: ".").prefix(2)
        let pb = b.split(separator: ".").prefix(2)
        return pa.count == 2 && pa == pb
    }

    func run(set: String, params: JSON, completion: @escaping @Sendable (JSON?) -> Void) {
        guard let cls, let v = version else {
            completion(nil)
            return
        }
        let started = busy.update { b -> Bool in
            if b { return false }
            b = true
            return true
        }
        guard started else {
            completion(nil)
            return
        }
        let once = Once()
        let clsBox = UncheckedBox<AnyClass>(cls)
        queue.async { [busy] in
            let rSel = NSSelectorFromString("runWithSet:params:")
            var out: JSON?
            autoreleasepool {
                if let meta = object_getClass(clsBox.value), let imp = class_getMethodImplementation(meta, rSel) {
                    let fn = unsafeBitCast(imp, to: RunFn.self)
                    let text = fn(clsBox.value, rSel, set as NSString, params.encoded() as NSString)?.takeUnretainedValue() as String?
                    if let text, text.utf8.count <= 8192, let j = JSON.parse(text) { out = IntegrityBridge.sanitise(j, version: v, set: set) }
                }
            }
            busy.set(false)
            if once.run() { completion(out) }
        }
        DispatchQueue.global(qos: .utility).asyncAfter(deadline: .now() + IntegrityBridge.timeout) {
            if once.run() { completion(nil) }
        }
    }

    static func sanitise(_ j: JSON, version: String, set: String) -> JSON? {
        guard let o = j.object else { return nil }
        var out = JSONObject()
        let v = o["v"]?.string.flatMap { Patterns.semver.matches($0) ? $0 : nil } ?? version
        out.set("v", v)
        let s = o["set"]?.string.flatMap { Patterns.probeSet.matches($0) ? $0 : nil } ?? set
        out.set("set", s)
        if let ms = o["ms"]?.int { out.set("ms", max(0, min(60000, ms))) }
        for g in ["emu", "root", "hook", "clone", "jb"] {
            guard let m = o[g], let n = m["n"]?.int else { continue }
            var mo = JSONObject()
            mo.set("n", max(0, min(64, n)))
            let ids = (m["m"]?.array ?? []).compactMap { $0.string }.filter { Patterns.marker.matches($0) }
            var seen = Set<String>()
            let uniq = ids.filter { seen.insert($0).inserted }.prefix(16)
            if !uniq.isEmpty { mo["m"] = .array(uniq.map { .string($0) }) }
            out[g] = mo.json
        }
        for b in ["debugger", "instr", "on_mac", "sim_env"] {
            if let x = o[b]?.bool { out.set(b, x) }
        }
        return out.json
    }
}
