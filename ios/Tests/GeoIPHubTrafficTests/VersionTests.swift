import XCTest
@testable import GeoIPHubTraffic

final class VersionTests: XCTestCase {
    func testVersion() {
        XCTAssertEqual(GeoIPHubVersion.sdk, "0.9.0")
        XCTAssertEqual(GeoIPHubVersion.protocolVersion, "1.0")
    }
}
