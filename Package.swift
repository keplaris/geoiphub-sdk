// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "GeoIPHubTraffic",
    platforms: [.iOS(.v14)],
    products: [
        .library(name: "GeoIPHubTraffic", targets: ["GeoIPHubTraffic"])
    ],
    targets: [
        .target(
            name: "GeoIPHubTraffic",
            path: "ios/Sources/GeoIPHubTraffic",
            resources: [.copy("PrivacyInfo.xcprivacy")]
        ),
        .testTarget(
            name: "GeoIPHubTrafficTests",
            dependencies: ["GeoIPHubTraffic"],
            path: "ios/Tests/GeoIPHubTrafficTests"
        )
    ]
)
