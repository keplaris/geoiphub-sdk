import DeviceCheck
import Foundation
import LocalAuthentication

struct AttestationResult: Equatable, Sendable {
    var keyId: String?
    var attestation: String?
    var assertion: String?
    var environment: String?
    var appAttestError: String?
    var deviceCheck: String?
    var deviceCheckError: String?

    var json: JSON {
        var o = JSONObject()
        if let kid = keyId, attestation != nil || assertion != nil {
            var aa = JSONObject()
            aa.set("kid", kid)
            aa.set("att", attestation)
            aa.set("asr", assertion)
            aa.set("env", environment)
            o["aa"] = aa.json
        } else if let e = appAttestError {
            o.set("aa_err", e)
        }
        if let dc = deviceCheck {
            o.set("dc", dc)
        } else if let e = deviceCheckError {
            o.set("dc_err", e)
        }
        return o.json
    }
}

protocol Attesting: AnyObject, Sendable {
    func prepare()
    func attest(binding: Data, timeout: TimeInterval, completion: @escaping @Sendable (AttestationResult) -> Void)
}

final class Attestor: Attesting, @unchecked Sendable {
    private let defaults: UserDefaults
    private let environment: String?
    private let entitled: Bool?
    private let keyIdKey = "com.geoiphub.traffic.aa.kid"
    private let attestedKey = "com.geoiphub.traffic.aa.attested"
    private let queue = DispatchQueue(label: "com.geoiphub.traffic.attest", qos: .utility)
    private var generating: [(@Sendable (String?, String?) -> Void)] = []

    init(defaults: UserDefaults, environment: String?, entitled: Bool?) {
        self.defaults = defaults
        self.environment = environment
        self.entitled = entitled
    }

    static func lockSet() -> Bool? {
        let ctx = LAContext()
        var err: NSError?
        let ok = ctx.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err)
        if ok { return true }
        if let e = err, e.domain == LAErrorDomain, e.code == LAError.passcodeNotSet.rawValue { return false }
        return nil
    }

    func prepare() {
        queue.async {
            guard self.appAttestSupported, self.entitled != false, self.defaults.string(forKey: self.keyIdKey) == nil else { return }
            self.keyId { _, _ in }
        }
    }

    private var appAttestSupported: Bool {
        DCAppAttestService.shared.isSupported
    }

    private func keyId(_ done: @escaping @Sendable (String?, String?) -> Void) {
        if let k = defaults.string(forKey: keyIdKey) {
            done(k, nil)
            return
        }
        generating.append(done)
        guard generating.count == 1 else { return }
        DCAppAttestService.shared.generateKey { [weak self] kid, error in
            guard let self else { return }
            self.queue.async {
                if let kid {
                    self.defaults.set(kid, forKey: self.keyIdKey)
                    self.defaults.set(false, forKey: self.attestedKey)
                }
                let e = kid == nil ? Attestor.map(error) : nil
                let waiting = self.generating
                self.generating = []
                for w in waiting { w(kid, e) }
            }
        }
    }

    static func map(_ error: Error?) -> String {
        guard let e = error as NSError? else { return "other" }
        if e.domain == DCError.errorDomain {
            switch DCError.Code(rawValue: e.code) {
            case .featureUnsupported: return "unsupported"
            case .serverUnavailable: return "network"
            default: return "other"
            }
        }
        if e.domain == NSURLErrorDomain { return "network" }
        return "other"
    }

    func attest(binding: Data, timeout: TimeInterval, completion: @escaping @Sendable (AttestationResult) -> Void) {
        let result = Locked(AttestationResult(environment: environment))
        let group = DispatchGroup()
        let once = Once()
        let finish: @Sendable () -> Void = { [weak self] in
            guard once.run() else { return }
            let r = result.get()
            if r.attestation != nil, let self { self.defaults.set(true, forKey: self.attestedKey) }
            completion(r)
        }
        group.enter()
        queue.async {
            self.appAttest(binding: binding) { r in
                result.update { cur in
                    cur.keyId = r.keyId
                    cur.attestation = r.attestation
                    cur.assertion = r.assertion
                    cur.appAttestError = r.appAttestError
                }
                group.leave()
            }
        }
        group.enter()
        deviceCheck { token, err in
            result.update { cur in
                cur.deviceCheck = token
                cur.deviceCheckError = err
            }
            group.leave()
        }
        group.notify(queue: queue, execute: finish)
        queue.asyncAfter(deadline: .now() + timeout) {
            result.update { cur in
                if cur.keyId == nil && cur.appAttestError == nil { cur.appAttestError = "timeout" }
                if cur.deviceCheck == nil && cur.deviceCheckError == nil { cur.deviceCheckError = "timeout" }
            }
            finish()
        }
    }

    private func appAttest(binding: Data, done: @escaping @Sendable (AttestationResult) -> Void) {
        guard appAttestSupported else {
            done(AttestationResult(appAttestError: "unsupported"))
            return
        }
        if entitled == false {
            done(AttestationResult(appAttestError: "not_configured"))
            return
        }
        keyId { [weak self] kid, err in
            guard let self, let kid else {
                done(AttestationResult(appAttestError: err ?? "other"))
                return
            }
            self.queue.async {
                if self.defaults.bool(forKey: self.attestedKey) {
                    DCAppAttestService.shared.generateAssertion(kid, clientDataHash: binding) { data, error in
                        self.queue.async {
                            if let data {
                                done(AttestationResult(keyId: kid, assertion: data.base64EncodedString()))
                            } else {
                                if (error as NSError?)?.code == DCError.Code.invalidKey.rawValue { self.resetKey() }
                                done(AttestationResult(appAttestError: Attestor.map(error)))
                            }
                        }
                    }
                } else {
                    DCAppAttestService.shared.attestKey(kid, clientDataHash: binding) { data, error in
                        self.queue.async {
                            if let data {
                                done(AttestationResult(keyId: kid, attestation: data.base64EncodedString()))
                            } else {
                                let code = (error as NSError?)?.code
                                if code == DCError.Code.invalidKey.rawValue || code == DCError.Code.invalidInput.rawValue { self.resetKey() }
                                done(AttestationResult(appAttestError: Attestor.map(error)))
                            }
                        }
                    }
                }
            }
        }
    }

    private func resetKey() {
        defaults.removeObject(forKey: keyIdKey)
        defaults.removeObject(forKey: attestedKey)
    }

    private func deviceCheck(_ done: @escaping @Sendable (String?, String?) -> Void) {
        let dev = DCDevice.current
        guard dev.isSupported else {
            done(nil, "unsupported")
            return
        }
        dev.generateToken { data, error in
            if let data, data.count <= 6000 {
                done(data.base64EncodedString(), nil)
            } else {
                done(nil, Attestor.map(error))
            }
        }
    }
}
