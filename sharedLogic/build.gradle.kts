import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
    `maven-publish`
}

// The version is passed by the release workflow via -Pversion=X.Y.Z.
group = "cc.ysocial.shared"

kotlin {
    compilerOptions {
        allWarningsAsErrors = providers.gradleProperty("warningsAsErrors")
            .map { it.toBoolean() }
            .orElse(false)
    }
    val xcf = XCFramework("SharedLogic")
    // cryptography-kotlin's CryptoKit provider (used for AES-GCM) links Swift's compatibility
    // libraries from a hardcoded /Applications/Xcode.app path. Add the selected Xcode's path so
    // linking works wherever Xcode is installed (e.g. Xcode_27.2.app on CI).
    val macHost = System.getProperty("os.name").startsWith("Mac")
    val swiftLibraries = providers.exec { commandLine("xcode-select", "-p") }
        .standardOutput.asText
        .map { "${it.trim()}/Toolchains/XcodeDefault.xctoolchain/usr/lib/swift" }
    listOf(
        iosArm64() to "iphoneos",
        iosSimulatorArm64() to "iphonesimulator",
    ).forEach { (iosTarget, swiftPlatform) ->
        iosTarget.binaries.framework {
            baseName = "SharedLogic"
            isStatic = true
            xcf.add(this)
        }
        if (macHost) iosTarget.binaries.all { linkerOpts("-L${swiftLibraries.get()}/$swiftPlatform") }
    }
    js {
        outputModuleName = "sharedLogic"
        browser()
        binaries.library()
        generateTypeScriptDefinitions()
        compilations.getByName("main").packageJson {
            // GitHub Packages requires the npm package to be scoped to the repository owner.
            name = "@ysocialoss/shared"
            customField("repository", mapOf("type" to "git", "url" to "https://github.com/ysocialoss/shared.git"))
            customField("publishConfig", mapOf("registry" to "https://npm.pkg.github.com"))
        }
        compilerOptions {
            target = "es2015"
            optIn.add("kotlin.js.ExperimentalJsExport")
            optIn.add("kotlin.js.ExperimentalJsStatic")
        }
    }
    android {
        namespace = "cc.ysocial.shared.sharedLogic"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
        withHostTest {}
    }
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.contentNegotiation)
            implementation(libs.ktor.serialization.kotlinxJson)
            implementation(libs.kotlincrypto.hash.sha2)
            implementation(libs.kotlincrypto.random)
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.provider.optimal)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            // RSA-OAEP with a label (DM key envelopes): Apple's Security framework can't do it.
            implementation(libs.cryptography.provider.openssl3.prebuilt)
        }
        jsMain.dependencies {
            implementation(libs.wrappers.browser)
            implementation(libs.ktor.client.js)
        }
    }
}

publishing {
    // GitHub Packages rejects artifact IDs with uppercase letters (HTTP 422),
    // so publish "sharedLogic-android" as "sharedlogic-android".
    publications.withType<MavenPublication>().configureEach {
        artifactId = artifactId.lowercase()
    }
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/ysocialoss/shared")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
    }
}

// The Kotlin plugin registers Xcode checks that expect an app at iosApp/iosApp.xcodeproj.
// This repo is a library only (the iOS app consumes the SharedLogic framework from elsewhere),
// so skip those checks unless such a project exists.
val xcodeProjectExists = rootProject.file("iosApp/iosApp.xcodeproj/project.pbxproj").exists()
tasks.matching { it.name == "convertPbxprojToJson" || it.name == "checkXcodeProjectConfiguration" }
    .configureEach { enabled = xcodeProjectExists }