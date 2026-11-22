import Foundation
import MachO
import UIKit
import UIKit.UIGestureRecognizerSubclass

struct InputFacts: Equatable, Sendable {
    var total = 0
    var injected = 0
    var taps = 0
    var swipes = 0
    var tapHistogram = [Int](repeating: 0, count: 6)
    var keyHistogram = [Int](repeating: 0, count: 6)
    var pressures: [Double] = []
    var sizes: [Double] = []

    static func bucket(ms: Double, edges: [Double]) -> Int {
        for (i, e) in edges.enumerated() where ms < e { return i }
        return edges.count
    }

    static let tapEdges: [Double] = [40, 80, 120, 200, 400]
    static let keyEdges: [Double] = [20, 50, 100, 200, 500]

    static func sd(_ xs: [Double]) -> Double? {
        guard xs.count >= 2 else { return nil }
        let m = xs.reduce(0, +) / Double(xs.count)
        let v = xs.reduce(0) { $0 + ($1 - m) * ($1 - m) } / Double(xs.count)
        return v.squareRoot()
    }
}

struct FieldFacts: Equatable, Sendable {
    var marked: Int
    var pastes: Int
    var dwell: TimeInterval
    var appSwitches: Int

    var dwellBucket: String {
        if dwell < 2 { return "lt2s" }
        if dwell < 10 { return "2to10s" }
        if dwell < 60 { return "10to60s" }
        return "gt60s"
    }
}

enum Automation {
    static func present() -> Bool {
        if NSClassFromString("XCTestCase") != nil || NSClassFromString("XCUIApplication") != nil { return true }
        let n = _dyld_image_count()
        for i in 0..<n {
            guard let c = _dyld_get_image_name(i) else { continue }
            let s = String(cString: c)
            if s.contains("/XCTest.framework/") || s.contains("XCTAutomationSupport") || s.contains("WebDriverAgent") { return true }
        }
        return false
    }
}

@MainActor
final class TouchObserver: UIGestureRecognizer, UIGestureRecognizerDelegate {
    var onBegan: ((UITouch) -> Void)?
    var onEnded: ((UITouch, Bool) -> Void)?

    override init(target: Any?, action: Selector?) {
        super.init(target: target, action: action)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
        requiresExclusiveTouchType = false
        delegate = self
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        for t in touches { onBegan?(t) }
        super.touchesBegan(touches, with: event)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        for t in touches { onEnded?(t, false) }
        super.touchesEnded(touches, with: event)
        if numberOfTouches == 0 || touches.count >= numberOfTouches { state = .failed }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        for t in touches { onEnded?(t, true) }
        super.touchesCancelled(touches, with: event)
        state = .failed
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    nonisolated func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}

@MainActor
final class InputCollector {
    private struct Live {
        let began: TimeInterval
        let point: CGPoint
        var force: Double?
        var size: Double
    }

    private struct Shared {
        var input = InputFacts()
        var fields = FieldFacts(marked: 0, pastes: 0, dwell: 0, appSwitches: 0)
        var editingSince: TimeInterval?
        var firstFocusAt: TimeInterval?
        var lastKeyAt: TimeInterval?
        var markedCount = 0
        var behaviour = false
        var automation = false
        var automationReported = false
    }

    private nonisolated let shared = Locked(Shared())
    private var live: [ObjectIdentifier: Live] = [:]
    private var observers: [ObjectIdentifier: TouchObserver] = [:]
    private var tokens: [NSObjectProtocol] = []
    private let marked = NSHashTable<UIView>.weakObjects()
    private var lengths: [ObjectIdentifier: Int] = [:]
    private var running = false
    var onAutomation: (@Sendable () -> Void)?

    nonisolated init() {}

    func start(behaviour: Bool) {
        let auto = Automation.present()
        shared.update {
            $0.behaviour = behaviour
            $0.automation = auto
        }
        guard !running else { return }
        running = true
        let nc = NotificationCenter.default
        tokens.append(nc.addObserver(forName: UIWindow.didBecomeKeyNotification, object: nil, queue: .main) { [weak self] n in
            let w = UncheckedBox(n.object as? UIWindow)
            MainActor.assumeIsolated { if let w = w.value { self?.attach(w) } }
        })
        tokens.append(nc.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.shared.update { InputCollector.wentBackground(&$0) }
        })
        for name in [UITextField.textDidBeginEditingNotification, UITextView.textDidBeginEditingNotification] {
            tokens.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] n in
                let o = UncheckedBox(n.object)
                MainActor.assumeIsolated { self?.fieldBegan(o.value) }
            })
        }
        for name in [UITextField.textDidEndEditingNotification, UITextView.textDidEndEditingNotification] {
            tokens.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] n in
                let o = UncheckedBox(n.object)
                MainActor.assumeIsolated { self?.fieldEnded(o.value) }
            })
        }
        for name in [UITextField.textDidChangeNotification, UITextView.textDidChangeNotification] {
            tokens.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] n in
                let o = UncheckedBox(n.object)
                MainActor.assumeIsolated { self?.fieldChanged(o.value) }
            })
        }
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            for w in scene.windows { attach(w) }
        }
    }

    func setBehaviour(_ on: Bool) {
        shared.update { $0.behaviour = on }
    }

    func stop() {
        guard running else { return }
        running = false
        for t in tokens { NotificationCenter.default.removeObserver(t) }
        tokens = []
        for (_, o) in observers { o.view?.removeGestureRecognizer(o) }
        observers = [:]
        live = [:]
    }

    func markSensitive(_ view: UIView) {
        marked.add(view)
        if let tf = view as? UITextField { lengths[ObjectIdentifier(tf)] = tf.text?.count ?? 0 }
        if let tv = view as? UITextView { lengths[ObjectIdentifier(tv)] = tv.text?.count ?? 0 }
        refreshMarkedCount()
    }

    nonisolated func takeInput() -> InputFacts {
        shared.update { s -> InputFacts in
            let out = s.input
            s.input = InputFacts()
            return out
        }
    }

    nonisolated func takeFields() -> FieldFacts? {
        let now = ProcessInfo.processInfo.systemUptime
        return shared.update { s -> FieldFacts? in
            var f = s.fields
            if let since = s.editingSince {
                f.dwell += max(0, now - since)
                s.editingSince = now
            }
            f.marked = min(100, s.markedCount)
            s.fields = FieldFacts(marked: 0, pastes: 0, dwell: 0, appSwitches: 0)
            if s.editingSince == nil { s.firstFocusAt = nil }
            return f.marked > 0 ? f : nil
        }
    }

    private func attach(_ w: UIWindow) {
        guard running else { return }
        let id = ObjectIdentifier(w)
        if observers[id] != nil { return }
        let o = TouchObserver(target: nil, action: nil)
        o.onBegan = { [weak self] t in self?.began(t) }
        o.onEnded = { [weak self] t, c in self?.ended(t, cancelled: c) }
        w.addGestureRecognizer(o)
        observers[id] = o
    }

    private func began(_ t: UITouch) {
        let p = t.location(in: nil)
        let force: Double? = t.maximumPossibleForce > 0 ? Double(t.force / t.maximumPossibleForce) : nil
        live[ObjectIdentifier(t)] = Live(began: t.timestamp, point: p, force: force, size: Double(t.majorRadius))
        let report = shared.update { s -> Bool in
            s.input.total = min(100000, s.input.total + 1)
            guard s.automation else { return false }
            s.input.injected = min(100000, s.input.injected + 1)
            if s.automationReported { return false }
            s.automationReported = true
            return true
        }
        if report { onAutomation?() }
    }

    private func ended(_ t: UITouch, cancelled: Bool) {
        guard let l = live.removeValue(forKey: ObjectIdentifier(t)), !cancelled else { return }
        let p = t.location(in: nil)
        let dist = hypot(p.x - l.point.x, p.y - l.point.y)
        let ms = max(0, (t.timestamp - l.began) * 1000)
        shared.update { s in
            guard s.behaviour else { return }
            if dist < 10 {
                s.input.taps = min(100000, s.input.taps + 1)
                let b = InputFacts.bucket(ms: ms, edges: InputFacts.tapEdges)
                s.input.tapHistogram[b] = min(100000, s.input.tapHistogram[b] + 1)
            } else {
                s.input.swipes = min(100000, s.input.swipes + 1)
            }
            if s.input.sizes.count < 200 { s.input.sizes.append(l.size) }
            if let f = l.force, s.input.pressures.count < 200 { s.input.pressures.append(f) }
        }
    }

    private func refreshMarkedCount() {
        let n = marked.allObjects.count
        shared.update { $0.markedCount = n }
    }

    private func isMarked(_ o: Any?) -> UIView? {
        guard let v = o as? UIView, marked.contains(v) else { return nil }
        return v
    }

    private func fieldBegan(_ o: Any?) {
        guard isMarked(o) != nil else { return }
        refreshMarkedCount()
        let now = ProcessInfo.processInfo.systemUptime
        shared.update { s in
            s.editingSince = now
            if s.firstFocusAt == nil { s.firstFocusAt = now }
        }
    }

    private func fieldEnded(_ o: Any?) {
        guard isMarked(o) != nil else { return }
        let now = ProcessInfo.processInfo.systemUptime
        shared.update { s in
            if let since = s.editingSince { s.fields.dwell += max(0, now - since) }
            s.editingSince = nil
        }
    }

    private func fieldChanged(_ o: Any?) {
        guard let v = isMarked(o) else { return }
        let id = ObjectIdentifier(v)
        let newLen: Int
        if let tf = v as? UITextField { newLen = tf.text?.count ?? 0 } else if let tv = v as? UITextView { newLen = tv.text?.count ?? 0 } else { return }
        let old = lengths[id] ?? 0
        lengths[id] = newLen
        let now = ProcessInfo.processInfo.systemUptime
        shared.update { s in
            if newLen - old >= 2 { s.fields.pastes = min(1000, s.fields.pastes + 1) }
            if s.behaviour, newLen - old == 1 {
                if let last = s.lastKeyAt {
                    let b = InputFacts.bucket(ms: (now - last) * 1000, edges: InputFacts.keyEdges)
                    s.input.keyHistogram[b] = min(100000, s.input.keyHistogram[b] + 1)
                }
                s.lastKeyAt = now
            }
        }
    }

    private nonisolated static func wentBackground(_ s: inout Shared) {
        let now = ProcessInfo.processInfo.systemUptime
        if s.firstFocusAt != nil { s.fields.appSwitches = min(1000, s.fields.appSwitches + 1) }
        if let since = s.editingSince {
            s.fields.dwell += max(0, now - since)
            s.editingSince = nil
        }
        s.lastKeyAt = nil
    }
}
