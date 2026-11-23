import Foundation
import GeoIPHubTraffic

@MainActor
final class SampleModel: ObservableObject {
    @Published var decision = GeoIPHub.decision
    @Published var sessionId: String?
    @Published var lastCheck: CheckResult?
    @Published var lastError: SdkError?
    @Published var linkToken: String?
    @Published var signedHeaders: [String: String] = [:]
    @Published var busy = false
    @Published var consent = true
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
            Task { @MainActor [weak model] in model?.sessionId = sessionId }
        }

        func decisionChanged(_ decision: Decision) {
            Task { @MainActor [weak model] in model?.decision = decision }
        }

        func error(_ error: SdkError) {
            Task { @MainActor [weak model] in model?.lastError = error }
        }
    }
}
