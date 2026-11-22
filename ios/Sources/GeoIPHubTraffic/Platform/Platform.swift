import Foundation
import UIKit

protocol PlatformSink: AnyObject, Sendable {
    func platformForeground(_ foreground: Bool)
    func platformNetwork(_ facts: NetFacts)
    func platformScam(_ facts: ScamFacts, events: [String])
    func platformAutomation()
}

struct ActiveCollectors: Equatable, Sendable {
    var scam: Bool
    var input: Bool
    var touch: Bool
}

protocol Platform: AnyObject, Sendable {
    func start(sink: PlatformSink, collectors: ActiveCollectors)
    func update(collectors: ActiveCollectors)
    func stop()
    func refreshNetwork()
    func deviceFacts() -> DeviceFacts
    func vendorId() -> String?
    func appIdentity() -> AppIdentity
    func takeInput() -> InputFacts
    func takeFields() -> FieldFacts?
    func scamSnapshot() -> ScamFacts
    func resetSessionCounters()
    func lockSet() -> Bool?
    func showBlock(title: String, message: String, reference: String?)
    func hideBlock()
    func markSensitive(_ view: UIView)
}

func onMain(_ f: @escaping @MainActor () -> Void) {
    if Thread.isMainThread {
        MainActor.assumeIsolated { f() }
    } else {
        DispatchQueue.main.async { MainActor.assumeIsolated { f() } }
    }
}

final class IOSPlatform: Platform, @unchecked Sendable {
    private let network = NetworkCollector()
    private let scam: ScamCollector
    private let input = InputCollector()
    private let block = BlockScreen()
    private let store: SecureStore
    private let tokens = Locked<[NSObjectProtocol]>([])
    private let sinkBox = Locked<WeakBox<AnyObject>>(WeakBox(nil))
    private let device = Locked<DeviceFacts?>(nil)
    private let vendor = Locked<String?>(nil)
    private let identity = Locked<AppIdentity?>(nil)
    private let wanted = Locked(ActiveCollectors(scam: false, input: false, touch: false))
    private let running = Locked(false)

    init(store: SecureStore, now: @escaping @Sendable () -> Date) {
        self.store = store
        scam = ScamCollector(now: now)
    }

    private var sink: PlatformSink? { sinkBox.get().value as? PlatformSink }

    func start(sink: PlatformSink, collectors: ActiveCollectors) {
        sinkBox.set(WeakBox(sink))
        let first = running.update { r -> Bool in
            if r { return false }
            r = true
            return true
        }
        guard first else {
            update(collectors: collectors)
            return
        }
        wanted.set(collectors)
        network.start { [weak self] f in self?.sink?.platformNetwork(f) }
        onMain { [weak self] in
            guard let self, self.running.get() else { return }
            let idiom = UIDevice.current.userInterfaceIdiom
            self.device.set(DeviceFacts(model: DeviceInfo.machine(), os: idiom == .pad ? "ipados" : "ios", osVersion: DeviceInfo.osVersion()))
            self.vendor.set(UIDevice.current.identifierForVendor?.uuidString)
            let nc = NotificationCenter.default
            var t: [NSObjectProtocol] = []
            t.append(nc.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
                self?.sink?.platformForeground(true)
                self?.network.refresh()
            })
            t.append(nc.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
                self?.sink?.platformForeground(true)
            })
            t.append(nc.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
                self?.sink?.platformForeground(false)
            })
            self.tokens.set(t)
            self.sink?.platformForeground(UIApplication.shared.applicationState != .background)
            self.apply(old: ActiveCollectors(scam: false, input: false, touch: false))
        }
    }

    func update(collectors: ActiveCollectors) {
        let old = wanted.update { a -> ActiveCollectors in
            let o = a
            a = collectors
            return o
        }
        guard running.get(), old != collectors else { return }
        onMain { self.apply(old: old) }
    }

    @MainActor
    private func apply(old: ActiveCollectors) {
        guard running.get() else { return }
        let c = wanted.get()
        if c.scam && !old.scam {
            scam.start { [weak self] f, ev in self?.sink?.platformScam(f, events: ev) }
        } else if !c.scam && old.scam {
            scam.stop()
        }
        if c.input && !old.input {
            input.onAutomation = { [weak self] in self?.sink?.platformAutomation() }
            input.start(behaviour: c.touch)
        } else if !c.input && old.input {
            input.stop()
        } else if c.touch != old.touch {
            input.setBehaviour(c.touch)
        }
    }

    func stop() {
        let was = running.update { r -> Bool in
            let w = r
            r = false
            return w
        }
        guard was else { return }
        network.stop()
        wanted.set(ActiveCollectors(scam: false, input: false, touch: false))
        let t = tokens.update { v -> [NSObjectProtocol] in
            let o = v
            v = []
            return o
        }
        let box = UncheckedBox(t)
        onMain {
            for x in box.value { NotificationCenter.default.removeObserver(x) }
            self.scam.stop()
            self.input.stop()
        }
    }

    func refreshNetwork() {
        network.refresh()
    }

    func deviceFacts() -> DeviceFacts {
        device.get() ?? DeviceFacts(model: DeviceInfo.machine(), os: "ios", osVersion: DeviceInfo.osVersion())
    }

    func vendorId() -> String? {
        vendor.get()
    }

    func appIdentity() -> AppIdentity {
        if let i = identity.get() { return i }
        let i = DeviceInfo.appIdentity(keychainTeam: store.accessGroupPrefix())
        identity.set(i)
        return i
    }

    func takeInput() -> InputFacts { input.takeInput() }

    func takeFields() -> FieldFacts? { input.takeFields() }

    func scamSnapshot() -> ScamFacts { scam.facts.get() }

    func resetSessionCounters() { scam.resetSessionCounters() }

    func lockSet() -> Bool? { Attestor.lockSet() }

    func showBlock(title: String, message: String, reference: String?) {
        onMain { self.block.show(title: title, message: message, reference: reference) }
    }

    func hideBlock() {
        onMain { self.block.hide() }
    }

    func markSensitive(_ view: UIView) {
        let box = UncheckedBox(view)
        onMain { self.input.markSensitive(box.value) }
    }
}
