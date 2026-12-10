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
            url: "https://github.com/ysocialoss/shared/releases/download/v1.2.0/SharedLogic.xcframework.zip",
            checksum: "6bfed29ae3170f97b6e3e34d92e740f1adfc8adc3f1560d919b65537174561b4"
        )
    ]
)
