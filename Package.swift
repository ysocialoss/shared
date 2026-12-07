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
            url: "https://github.com/ysocialoss/shared/releases/download/v1.0.0/SharedLogic.xcframework.zip",
            checksum: "3862010c034b4ef7a7588eb6991588cd81e53226fd0b208277a19fba511808ae"
        )
    ]
)
