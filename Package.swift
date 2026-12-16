// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "SharedLogic",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "SharedLogic", targets: ["SharedLogic"])
    ],
    targets: [
        .binaryTarget(
            name: "SharedLogic",
            url: "https://github.com/ysocialoss/shared/releases/download/v1.3.0/SharedLogic.xcframework.zip",
            checksum: "85d1d643c5398e0fac3da588333e5712a6c346b753d2d7c94beab709f8bc953a"
        )
    ]
)
