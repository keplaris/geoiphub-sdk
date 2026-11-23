import CoreLocation
import Foundation

struct LocaleFacts: Equatable, Sendable {
    var tz: String
    var tzOffsetMin: Int
    var langs: [String]
    var region: String?
    var h24: Bool?

    static func current(now: Date = Date(), timeZone: TimeZone = .current, locale: Locale = .current,
                        preferred: [String] = Locale.preferredLanguages) -> LocaleFacts {
        let tzo = timeZone.secondsFromGMT(for: now) / 60
        var region: String?
        if let r = locale.regionCode?.lowercased(), r.count == 2, r.allSatisfy({ $0.isLetter && $0.isASCII }) { region = r }
        let fmt = DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: locale)
        let h24 = fmt.map { !$0.contains("a") }
        let langs = preferred.prefix(8).map { String($0.prefix(35)) }
        return LocaleFacts(tz: String(timeZone.identifier.prefix(64)), tzOffsetMin: max(-1440, min(1440, tzo)),
                           langs: Array(langs), region: region, h24: h24)
    }

    var json: JSON {
        var o = JSONObject()
        o.set("tz", tz)
        o.set("tzo", tzOffsetMin)
        if !langs.isEmpty { o["langs"] = .array(langs.map { .string($0) }) }
        o.set("region", region)
        o.set("h24", h24)
        return o.json
    }
}

struct HostLocation: Equatable, Sendable {
    var lat: Double
    var lon: Double
    var accuracy: Double?
    var timestamp: Date
    var mock: Bool?

    init(lat: Double, lon: Double, accuracy: Double?, timestamp: Date, mock: Bool?) {
        self.lat = lat
        self.lon = lon
        self.accuracy = accuracy
        self.timestamp = timestamp
        self.mock = mock
    }

    init?(_ l: CLLocation) {
        let c = l.coordinate
        guard CLLocationCoordinate2DIsValid(c) else { return nil }
        let mock = l.sourceInformation.map { $0.isSimulatedBySoftware || $0.isProducedByAccessory }
        self.init(lat: c.latitude, lon: c.longitude, accuracy: l.horizontalAccuracy >= 0 ? l.horizontalAccuracy : nil,
                  timestamp: l.timestamp, mock: mock)
    }

    func json(now: Date) -> JSON {
        var o = JSONObject()
        o["lat"] = .double(HostLocation.round1(max(-90, min(90, lat))))
        o["lon"] = .double(HostLocation.round1(max(-180, min(180, lon))))
        if let a = accuracy {
            o.set("acc", a < 100 ? "lt100m" : a < 1000 ? "lt1km" : a < 10000 ? "lt10km" : "gt10km")
        }
        o.set("age_s", max(0, min(86400, Int(now.timeIntervalSince(timestamp)))))
        if let m = mock { o.set("mock", m) }
        return o.json
    }

    static func round1(_ v: Double) -> Double {
        (v * 10).rounded() / 10
    }
}
