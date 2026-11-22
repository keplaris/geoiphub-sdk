// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "GeoiphubTrafficCapacitor",
    platforms: [.iOS(.v14)],
    products: [
        .library(name: "GeoiphubTrafficCapacitor", targets: ["GeoIPHubPlugin"])
    ],
    dependencies: [
        .package(url: "https://github.com/ionic-team/capacitor-swift-pm.git", from: "6.0.0"),
        .package(url: "https://github.com/keplaris/geoiphub-sdk.git", exact: "0.9.0")
    ],
    targets: [
        .target(
            name: "GeoIPHubPlugin",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor-swift-pm"),
                .product(name: "Cordova", package: "capacitor-swift-pm"),
                .product(name: "GeoIPHubTraffic", package: "geoiphub-sdk")
            ],
            path: "ios/Sources/GeoIPHubPlugin"
        )
    ]
)
