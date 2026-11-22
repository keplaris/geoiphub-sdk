import Foundation

enum JSON: Equatable, Sendable {
    case null
    case bool(Bool)
    case int(Int64)
    case double(Double)
    case string(String)
    case array([JSON])
    case object([String: JSON])

    subscript(key: String) -> JSON? {
        if case .object(let o) = self { return o[key] }
        return nil
    }

    var string: String? {
        if case .string(let s) = self { return s }
        return nil
    }

    var int: Int64? {
        switch self {
        case .int(let i): return i
        case .double(let d) where d.rounded() == d && abs(d) < 9.0e15: return Int64(d)
        default: return nil
        }
    }

    var bool: Bool? {
        if case .bool(let b) = self { return b }
        return nil
    }

    var array: [JSON]? {
        if case .array(let a) = self { return a }
        return nil
    }

    var object: [String: JSON]? {
        if case .object(let o) = self { return o }
        return nil
    }

    var isNull: Bool {
        if case .null = self { return true }
        return false
    }

    static func parse(_ data: Data) -> JSON? {
        guard let any = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else { return nil }
        return from(any)
    }

    static func parse(_ text: String) -> JSON? {
        parse(Data(text.utf8))
    }

    static func from(_ any: Any?) -> JSON? {
        guard let any else { return .null }
        switch any {
        case is NSNull:
            return .null
        case let n as NSNumber:
            if CFGetTypeID(n) == CFBooleanGetTypeID() { return .bool(n.boolValue) }
            let t = String(cString: n.objCType)
            if t == "d" || t == "f" {
                let d = n.doubleValue
                if d.rounded() == d && abs(d) < 9.0e15 { return .int(Int64(d)) }
                return .double(d)
            }
            return .int(n.int64Value)
        case let s as String:
            return .string(s)
        case let a as [Any]:
            var out: [JSON] = []
            out.reserveCapacity(a.count)
            for x in a {
                guard let j = from(x) else { return nil }
                out.append(j)
            }
            return .array(out)
        case let o as [String: Any]:
            var out: [String: JSON] = [:]
            for (k, v) in o {
                guard let j = from(v) else { return nil }
                out[k] = j
            }
            return .object(out)
        default:
            return nil
        }
    }

    var foundation: Any {
        switch self {
        case .null: return NSNull()
        case .bool(let b): return b
        case .int(let i): return Int(i)
        case .double(let d): return d
        case .string(let s): return s
        case .array(let a): return a.map { $0.foundation }
        case .object(let o): return o.mapValues { $0.foundation }
        }
    }

    func encoded(sorted: Bool = false) -> String {
        var out = ""
        write(into: &out, sorted: sorted)
        return out
    }

    var data: Data { Data(encoded().utf8) }

    var byteCount: Int { encoded().utf8.count }

    private func write(into out: inout String, sorted: Bool) {
        switch self {
        case .null: out += "null"
        case .bool(let b): out += b ? "true" : "false"
        case .int(let i): out += String(i)
        case .double(let d):
            if d.isFinite {
                if d.rounded() == d && abs(d) < 9.0e15 { out += String(Int64(d)) } else { out += "\(d)" }
            } else {
                out += "null"
            }
        case .string(let s): JSON.writeString(s, into: &out)
        case .array(let a):
            out += "["
            for (i, x) in a.enumerated() {
                if i > 0 { out += "," }
                x.write(into: &out, sorted: sorted)
            }
            out += "]"
        case .object(let o):
            out += "{"
            let keys = sorted ? o.keys.sorted() : Array(o.keys)
            for (i, k) in keys.enumerated() {
                if i > 0 { out += "," }
                JSON.writeString(k, into: &out)
                out += ":"
                o[k]!.write(into: &out, sorted: sorted)
            }
            out += "}"
        }
    }

    private static func writeString(_ s: String, into out: inout String) {
        out += "\""
        for u in s.unicodeScalars {
            switch u {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            default:
                if u.value < 0x20 {
                    out += String(format: "\\u%04x", u.value)
                } else {
                    out.unicodeScalars.append(u)
                }
            }
        }
        out += "\""
    }
}

extension JSON: ExpressibleByStringLiteral, ExpressibleByIntegerLiteral, ExpressibleByBooleanLiteral,
    ExpressibleByArrayLiteral, ExpressibleByDictionaryLiteral, ExpressibleByFloatLiteral, ExpressibleByNilLiteral {
    init(stringLiteral value: String) { self = .string(value) }
    init(integerLiteral value: Int) { self = .int(Int64(value)) }
    init(booleanLiteral value: Bool) { self = .bool(value) }
    init(arrayLiteral elements: JSON...) { self = .array(elements) }
    init(dictionaryLiteral elements: (String, JSON)...) {
        var o: [String: JSON] = [:]
        for (k, v) in elements { o[k] = v }
        self = .object(o)
    }
    init(floatLiteral value: Double) { self = .double(value) }
    init(nilLiteral: ()) { self = .null }
}

struct JSONObject {
    private(set) var storage: [String: JSON] = [:]

    init() {}

    subscript(key: String) -> JSON? {
        get { storage[key] }
        set { storage[key] = newValue }
    }

    mutating func set(_ key: String, _ value: String?) {
        if let value { storage[key] = .string(value) }
    }

    mutating func set(_ key: String, _ value: Int?) {
        if let value { storage[key] = .int(Int64(value)) }
    }

    mutating func set(_ key: String, _ value: Int64?) {
        if let value { storage[key] = .int(value) }
    }

    mutating func set(_ key: String, _ value: Bool?) {
        if let value { storage[key] = .bool(value) }
    }

    mutating func set(_ key: String, _ value: JSON?) {
        if let value { storage[key] = value }
    }

    var isEmpty: Bool { storage.isEmpty }

    var json: JSON { .object(storage) }
}
