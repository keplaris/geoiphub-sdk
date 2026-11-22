import CoreMotion
import Foundation

struct MotionSample: Equatable, Sendable {
    var count: Int
    var ms: Int
    var acc: Int?
    var gyr: Int?
    var constant: Bool?

    var json: JSON {
        var o = JSONObject()
        o.set("n", min(1000, count))
        o.set("ms", min(10000, ms))
        o.set("acc", acc)
        o.set("gyr", gyr)
        o.set("const", constant)
        return o.json
    }

    static let accEdges: [Double] = [1e-7, 1e-6, 1e-5, 1e-4, 1e-3, 1e-2, 1e-1]
    static let gyrEdges: [Double] = [1e-7, 1e-6, 1e-5, 1e-4, 1e-3, 1e-2, 1e-1]

    static func bucket(variance: Double, edges: [Double]) -> Int {
        for (i, e) in edges.enumerated() where variance < e { return i }
        return 7
    }

    static func variance(_ xs: [Double]) -> Double {
        guard xs.count >= 2 else { return 0 }
        let m = xs.reduce(0, +) / Double(xs.count)
        return xs.reduce(0) { $0 + ($1 - m) * ($1 - m) } / Double(xs.count)
    }

    static func summarise(acc: [(Double, Double, Double)], gyr: [(Double, Double, Double)], ms: Int) -> MotionSample {
        let am = acc.map { ($0.0 * $0.0 + $0.1 * $0.1 + $0.2 * $0.2).squareRoot() }
        let gm = gyr.map { ($0.0 * $0.0 + $0.1 * $0.1 + $0.2 * $0.2).squareRoot() }
        let all = acc + gyr
        var constant: Bool?
        if all.count >= 2 {
            let aConst = acc.count < 2 || acc.allSatisfy { $0 == acc[0] }
            let gConst = gyr.count < 2 || gyr.allSatisfy { $0 == gyr[0] }
            constant = aConst && gConst
        }
        return MotionSample(
            count: acc.count + gyr.count,
            ms: ms,
            acc: am.count >= 2 ? bucket(variance: variance(am), edges: accEdges) : nil,
            gyr: gm.count >= 2 ? bucket(variance: variance(gm), edges: gyrEdges) : nil,
            constant: constant)
    }
}

protocol MotionSampling: AnyObject, Sendable {
    func sample(window: TimeInterval, completion: @escaping @Sendable (MotionSample?) -> Void)
}

final class MotionSampler: MotionSampling, @unchecked Sendable {
    private let manager = CMMotionManager()
    private let queue: OperationQueue = {
        let q = OperationQueue()
        q.maxConcurrentOperationCount = 1
        q.qualityOfService = .utility
        return q
    }()
    private let lock = NSLock()
    private var busy = false

    func sample(window: TimeInterval, completion: @escaping @Sendable (MotionSample?) -> Void) {
        guard manager.isAccelerometerAvailable || manager.isGyroAvailable else {
            completion(nil)
            return
        }
        lock.lock()
        if busy {
            lock.unlock()
            completion(nil)
            return
        }
        busy = true
        lock.unlock()
        let acc = Locked<[(Double, Double, Double)]>([])
        let gyr = Locked<[(Double, Double, Double)]>([])
        let started = Date()
        let interval = 1.0 / 50.0
        manager.accelerometerUpdateInterval = interval
        manager.gyroUpdateInterval = interval
        if manager.isAccelerometerAvailable {
            manager.startAccelerometerUpdates(to: queue) { d, _ in
                guard let a = d?.acceleration else { return }
                acc.update { if $0.count < 500 { $0.append((a.x, a.y, a.z)) } }
            }
        }
        if manager.isGyroAvailable {
            manager.startGyroUpdates(to: queue) { d, _ in
                guard let r = d?.rotationRate else { return }
                gyr.update { if $0.count < 500 { $0.append((r.x, r.y, r.z)) } }
            }
        }
        DispatchQueue.global(qos: .utility).asyncAfter(deadline: .now() + max(0.1, window)) { [weak self] in
            guard let self else { return }
            self.manager.stopAccelerometerUpdates()
            self.manager.stopGyroUpdates()
            self.queue.addOperation {
                let ms = Int(Date().timeIntervalSince(started) * 1000)
                let s = MotionSample.summarise(acc: acc.get(), gyr: gyr.get(), ms: ms)
                self.lock.lock()
                self.busy = false
                self.lock.unlock()
                completion(s)
            }
        }
    }
}
