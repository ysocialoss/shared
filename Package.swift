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
            url: "https://github.com/ysocialoss/shared/releases/download/v0.0.3/SharedLogic.xcframework.zip",
            checksum: "d45dbf124d0db222e9ee4001835d49afa7a7716f470c44bd76089fdfe48fb959"
        )
    ]
)
