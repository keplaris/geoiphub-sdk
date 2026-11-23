import CallKit
import Foundation
import UIKit

struct ScamFacts: Equatable, Sendable {
    var call: Bool?
    var callStartedAt: Date?
    var capture: Bool?
    var mirror: Bool?
    var externalDisplays: Int?
    var screenshots: Int

    static let empty = ScamFacts(call: nil, callStartedAt: nil, capture: nil, mirror: nil, externalDisplays: nil, screenshots: 0)

    static func callBucket(startedAt: Date?, now: Date) -> String? {
        guard let s = startedAt else { return nil }
        let d = now.timeIntervalSince(s)
        if d < 60 { return "lt1m" }
        if d < 300 { return "1to5m" }
        if d < 900 { return "5to15m" }
        return "gt15m"
    }
}

@MainActor
final class ScamCollector: NSObject, CXCallObserverDelegate {
    typealias Sink = @Sendable (ScamFacts, [String]) -> Void

    nonisolated let facts = Locked(ScamFacts.empty)
    private var callObserver: CXCallObserver?
    private var callStarts: [UUID: Date] = [:]
    private var sink: Sink?
    private var tokens: [NSObjectProtocol] = []
    private var traitRegistrations: [ObjectIdentifier: AnyObject] = [:]
    private var running = false
    private let now: @Sendable () -> Date

    nonisolated init(now: @escaping @Sendable () -> Date) {
        self.now = now
        super.init()
    }

    func start(_ sink: @escaping Sink) {
        guard !running else { return }
        running = true
        self.sink = sink
        let o = CXCallObserver()
        o.setDelegate(self, queue: .main)
        callObserver = o
        updateCalls(o.calls)
        startScreens()
        refreshScreens(emit: false)
    }

    func stop() {
        guard running else { return }
        running = false
        for t in tokens { NotificationCenter.default.removeObserver(t) }
        tokens = []
        traitRegistrations = [:]
        sink = nil
        callObserver?.setDelegate(nil, queue: nil)
        callObserver = nil
        callStarts = [:]
    }

    nonisolated func resetSessionCounters() {
        facts.update { $0.screenshots = 0 }
    }

    private func publish(_ events: [String]) {
        sink?(facts.get(), events)
    }

    nonisolated func callObserver(_ callObserver: CXCallObserver, callChanged call: CXCall) {
        let calls = UncheckedBox(callObserver.calls)
        MainActor.assumeIsolated {
            self.updateCalls(calls.value)
        }
    }

    private func updateCalls(_ calls: [CXCall]) {
        guard running else { return }
        let t = now()
        let live = calls.filter { !$0.hasEnded }
        var starts: [UUID: Date] = [:]
        for c in live { starts[c.uuid] = callStarts[c.uuid] ?? t }
        callStarts = starts
        let active = !live.isEmpty
        let earliest = starts.values.min()
        let event = facts.update { f -> String? in
            var e: String?
            if f.call != active, f.call != nil || active { e = active ? "call_start" : "call_end" }
            f.call = active
            f.callStartedAt = active ? earliest : nil
            return e
        }
        publish(event.map { [$0] } ?? [])
    }

    private func startScreens() {
        let nc = NotificationCenter.default
        tokens.append(nc.addObserver(forName: UIApplication.userDidTakeScreenshotNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.facts.update { $0.screenshots = min(100000, $0.screenshots + 1) }
                self.publish(["shot"])
            }
        })
        for name in [UIScreen.didConnectNotification, UIScreen.didDisconnectNotification, UIScreen.modeDidChangeNotification, UIScreen.capturedDidChangeNotification] {
            tokens.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.refreshScreens(emit: true) }
            })
        }
        tokens.append(nc.addObserver(forName: UIScene.didActivateNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                self?.observeScenes()
                self?.refreshScreens(emit: true)
            }
        })
        observeScenes()
    }

    private func observeScenes() {
        guard #available(iOS 17.0, *) else { return }
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            let id = ObjectIdentifier(scene)
            if traitRegistrations[id] != nil { continue }
            let reg = scene.registerForTraitChanges([UITraitSceneCaptureState.self]) { [weak self] (_: UIWindowScene, _: UITraitCollection) in
                self?.refreshScreens(emit: true)
            }
            traitRegistrations[id] = reg as AnyObject
        }
    }

    private func captureActive() -> Bool {
        if #available(iOS 17.0, *) {
            for case let scene as UIWindowScene in UIApplication.shared.connectedScenes
            where scene.traitCollection.sceneCaptureState == .active {
                return true
            }
            return false
        }
        return UIScreen.main.isCaptured
    }

    private func refreshScreens(emit: Bool) {
        guard running else { return }
        let screens = UIScreen.screens
        let ext = max(0, min(16, screens.count - 1))
        let mirror = screens.contains { $0.mirrored != nil }
        let cap = captureActive()
        let events = facts.update { f -> [String] in
            var events: [String] = []
            if emit {
                if let old = f.capture, old != cap { events.append(cap ? "cap_start" : "cap_end") }
                if let old = f.mirror, old != mirror { events.append(mirror ? "mirror_start" : "mirror_end") }
                if let old = f.externalDisplays, (old > 0) != (ext > 0) { events.append(ext > 0 ? "ext_display_on" : "ext_display_off") }
            }
            f.capture = cap
            f.mirror = mirror
            f.externalDisplays = ext
            return events
        }
        publish(events)
    }
}
