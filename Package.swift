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
            url: "https://github.com/ysocialoss/shared/releases/download/v0.0.1/SharedLogic.xcframework.zip",
            checksum: "5d63644057a7b7d1b2c8f20561b3b426c489211b148eb3f372ad4656cbd3ba06"
        )
    ]
)
