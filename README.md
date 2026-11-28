This is the shared Kotlin Multiplatform core of ysocial, targeting Android, iOS and Web (JS).

It contains no UI. Its purpose is to hold code shared across clients:

* API calls
* API contracts (request/response models)
* Authentication

## Structure

* [/sharedLogic](./sharedLogic/src) is the shared core module.
  The most important subfolder is [commonMain](./sharedLogic/src/commonMain/kotlin). Platform-specific
  implementations go into `androidMain`, `iosMain` and `jsMain`.

## Artifacts

- Android: `./gradlew :sharedLogic:assemble`
- iOS framework (`SharedLogic`): `./gradlew :sharedLogic:linkReleaseFrameworkIosArm64`
- JS library with TypeScript definitions: `./gradlew :sharedLogic:jsBrowserProductionLibraryDistribution`

## Running tests

- Common/Android: `./gradlew :sharedLogic:testAndroidHostTest`
- Web: `./gradlew :sharedLogic:jsTest`
- iOS: `./gradlew :sharedLogic:iosSimulatorArm64Test`

## How to release

Releases are started by manually and only run from `main`:
GitHub → Actions → **Release** → Run workflow → pick the bump type (`patch`, `minor` or `major`).

this will create three platform targets:

| Platform | Where | Handle |
|---|---|---|
| Web | GitHub Packages (npm) | `@ysocialoss/shared` |
| Android | GitHub Packages (Maven) | `cc.ysocial.shared:sharedlogic-android` |
| iOS | GitHub Release asset + Swift Package | `https://github.com/ysocialoss/shared` |