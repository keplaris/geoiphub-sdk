import Foundation
import Network

final class NetworkCollector: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "com.geoiphub.traffic.net", qos: .utility)
    private var onChange: (@Sendable (NetFacts) -> Void)?
    private var last: NetFacts?
    private var started = false

    func start(_ onChange: @escaping @Sendable (NetFacts) -> Void) {
        queue.async { [weak self] in
            guard let self, !self.started else { return }
            self.started = true
            self.onChange = onChange
            self.monitor.pathUpdateHandler = { [weak self] path in
                self?.handle(path)
            }
            self.monitor.start(queue: self.queue)
        }
    }

    func refresh() {
        queue.async {
            guard self.started else { return }
            self.handle(self.monitor.currentPath)
        }
    }

    func stop() {
        queue.async {
            guard self.started else { return }
            self.started = false
            self.monitor.cancel()
            self.onChange = nil
        }
    }

    private func handle(_ path: NWPath) {
        let facts = NetworkCollector.facts(path: path, settings: ProxySettings.read())
        guard facts != last else { return }
        last = facts
        onChange?(facts)
    }

    static func facts(path: NWPath, settings: (proxy: ProxyFacts?, vpn: Bool?)) -> NetFacts {
        let satisfied = path.status == .satisfied
        var t: [String] = []
        if satisfied {
            if path.usesInterfaceType(.wifi) { t.append("wifi") }
            if path.usesInterfaceType(.cellular) { t.append("cellular") }
            if path.usesInterfaceType(.wiredEthernet) { t.append("ethernet") }
            if t.isEmpty && path.usesInterfaceType(.other) { t.append("other") }
        } else {
            t = ["none"]
        }
        var vpn = settings.vpn
        if satisfied, vpn != true {
            let tunnel = path.availableInterfaces.contains { i in
                i.type == .other && ProxySettings.tunnelPrefixes.contains { i.name.lowercased().hasPrefix($0) }
            }
            if tunnel && path.usesInterfaceType(.other) { vpn = true }
        }
        let constrained: Bool? = path.isConstrained
        return NetFacts(satisfied: satisfied, transports: Array(t.prefix(4)), vpn: vpn, metered: path.isExpensive,
                        constrained: constrained, proxy: settings.proxy)
    }
}
