import Foundation
import GeoIPHubTraffic
import Observation

@MainActor
@Observable
final class SampleModel {
    var decision = GeoIPHub.decision
    var sessionId: String?
    var lastCheck: CheckResult?
    var lastError: SdkError?
    var linkToken: String?
    var signedHeaders: [String: String] = [:]
    var busy = false
    var consent = true
    private var subscription: Subscription?

    init() {
        subscription = GeoIPHub.addListener(Relay(model: self))
    }

    func check(_ action: String) {
        busy = true
        Task {
            let r = await GeoIPHub.check(action, nonce: "sample-" + String(Int(Date().timeIntervalSince1970)))
            lastCheck = r
            busy = false
        }
    }

    func requestLink() {
        Task { linkToken = await GeoIPHub.linkToken() }
    }

    func sign() {
        var req = URLRequest(url: URL(string: "https://api.example.com/v1/orders")!)
        req.httpMethod = "POST"
        GeoIPHub.sign(&req)
        signedHeaders = req.allHTTPHeaderFields ?? [:]
    }

    func setConsent(_ on: Bool) {
        consent = on
        GeoIPHub.setConsent(on)
    }

    final class Relay: GeoIPHubListener, @unchecked Sendable {
        weak var model: SampleModel?
        init(model: SampleModel) { self.model = model }

        func sessionStarted(_ sessionId: String) {
            MainActor.assumeIsolated { model?.sessionId = sessionId }
        }

        func decisionChanged(_ decision: Decision) {
            MainActor.assumeIsolated { model?.decision = decision }
        }

        func error(_ error: SdkError) {
            MainActor.assumeIsolated { model?.lastError = error }
        }
    }
}
