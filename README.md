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
