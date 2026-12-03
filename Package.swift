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
            url: "https://github.com/ysocialoss/shared/releases/download/v0.0.2/SharedLogic.xcframework.zip",
            checksum: "d3c881e9020fa5cba02b2806cc9d66dde32cc062723d339cf3f5be4cc718a13c"
        )
    ]
)
