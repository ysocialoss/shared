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
            url: "https://github.com/ysocialoss/shared/releases/download/v1.1.0/SharedLogic.xcframework.zip",
            checksum: "71ecf7c5c33c60568ada9f42d0e6dd36cbbef81eab7fe3062b547c46f0026a68"
        )
    ]
)
