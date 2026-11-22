// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "geoiphub_traffic",
    platforms: [.iOS("14.0")],
    products: [
        .library(name: "geoiphub-traffic", targets: ["geoiphub_traffic"])
    ],
    dependencies: [
        .package(url: "https://github.com/keplaris/geoiphub-sdk.git", exact: "0.9.0")
    ],
    targets: [
        .target(
            name: "geoiphub_traffic",
            dependencies: [
                .product(name: "GeoIPHubTraffic", package: "geoiphub-sdk")
            ]
        )
    ]
)
