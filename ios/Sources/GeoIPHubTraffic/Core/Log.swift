import Foundation
import os

final class Log: @unchecked Sendable {
    static let shared = Log()

    private let logger = Logger(subsystem: "com.geoiphub.traffic", category: "sdk")
    private let level = Locked<LogLevel>(.warn)

    func setLevel(_ l: LogLevel) {
        level.set(l)
    }

    private func enabled(_ l: LogLevel) -> Bool {
        let current = level.get()
        return current != .none && l.rank <= current.rank
    }

    func error(_ message: @autoclosure () -> String) {
        guard enabled(.error) else { return }
        let m = message()
        logger.error("\(m, privacy: .public)")
    }

    func warn(_ message: @autoclosure () -> String) {
        guard enabled(.warn) else { return }
        let m = message()
        logger.warning("\(m, privacy: .public)")
    }

    func info(_ message: @autoclosure () -> String) {
        guard enabled(.info) else { return }
        let m = message()
        logger.info("\(m, privacy: .public)")
    }

    func debug(_ message: @autoclosure () -> String) {
        guard enabled(.debug) else { return }
        let m = message()
        logger.debug("\(m, privacy: .private)")
    }
}

extension LogLevel {
    var rank: Int {
        switch self {
        case .none: return 0
        case .error: return 1
        case .warn: return 2
        case .info: return 3
        case .debug: return 4
        }
    }
}
