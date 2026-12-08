# ysocial shared

> *The shared Kotlin Multiplatform core of ysocial for Android, iOS and the web.*

This library holds the code every ysocial client needs, so it is written once: API calls, API contracts (request and response models) and authentication. It contains no UI. The Android app builds it from source, and the web client uses it as the `@ysocialoss/shared` npm package.

Full documentation lives at [docs.ysocial.cc](https://docs.ysocial.cc).


## Highlights

- One API client and one set of models for Android, iOS and JavaScript
- TypeScript definitions are generated for the web build
- The `YS-xxxx` trace code table shared by all clients (`TraceCodes.kt`)
- Published to GitHub Packages (npm and Maven) and as a Swift Package from a single release workflow


## Overview

| Path | Contents |
| --- | --- |
| [`sharedLogic/src/commonMain`](./sharedLogic/src/commonMain/kotlin) | Shared code for all platforms |
| `sharedLogic/src/androidMain` | Android implementations |
| `sharedLogic/src/iosMain` | iOS implementations |
| `sharedLogic/src/jsMain` | Web implementations |
| `sharedLogic/src/commonTest` | Tests for shared code |

### Error codes

API error strings are mapped to trace codes in `sharedLogic/src/commonMain/kotlin/cc/ysocial/shared/network/TraceCodes.kt`. When the API gets a new error string, add it there in the matching range. The full table is in the [error code reference](https://docs.ysocial.cc/reference/error-codes).


## Usage

### Web

```sh
pnpm add @ysocialoss/shared
```

The package comes from GitHub Packages. See the [web README](https://git.ysocial.cc/web) for registry login and for linking a local checkout.

### Android

```kotlin
implementation("cc.ysocial.shared:sharedlogic-android:<version>")
```

The Android app in this project family uses `includeBuild("../shared")` instead, so it always builds against your local checkout.

### iOS

Add `https://github.com/ysocialoss/shared` as a Swift Package and import `SharedLogic`.


## Installation

Build each artifact with Gradle:

| Target | Command |
| --- | --- |
| Android | `./gradlew :sharedLogic:assemble` |
| iOS framework (`SharedLogic`) | `./gradlew :sharedLogic:linkReleaseFrameworkIosArm64` |
| JS library with TypeScript definitions | `./gradlew :sharedLogic:jsBrowserProductionLibraryDistribution` |

Run the tests:

| Platform | Command |
| --- | --- |
| Common and Android | `./gradlew :sharedLogic:testAndroidHostTest` |
| Web | `./gradlew :sharedLogic:jsTest` |
| iOS | `./gradlew :sharedLogic:iosSimulatorArm64Test` |


## Releasing

Releases are started by hand and only run from `main`: GitHub, **Actions**, **Release**, **Run workflow**, then pick `patch`, `minor` or `major`. One release publishes all three platforms:

| Platform | Where | Name |
| --- | --- | --- |
| Web | GitHub Packages (npm) | `@ysocialoss/shared` |
| Android | GitHub Packages (Maven) | `cc.ysocial.shared:sharedlogic-android` |
| iOS | GitHub Release asset and Swift Package | `https://github.com/ysocialoss/shared` |


## Contributing

Open an issue or a pull request. Pull requests run the tests in CI. Keep UI out of this library; it belongs in the clients.


## Further reading

- [Architecture](https://docs.ysocial.cc/introduction/architecture)
- [API reference](https://docs.ysocial.cc/reference/api)
- [Error codes](https://docs.ysocial.cc/reference/error-codes)
