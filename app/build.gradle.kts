import java.io.ByteArrayOutputStream

plugins {
    // Version set in the root build script (buildscript classpath).
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
}

// Version from git: versionName = `git describe` (rolling release tags excluded), versionCode = number of commits.
fun git(vararg args: String): String? =
    try {
        val out = ByteArrayOutputStream()
        val p = ProcessBuilder("git", *args).directory(rootDir).redirectErrorStream(true).start()
        p.inputStream.copyTo(out)
        if (p.waitFor() == 0) out.toString().trim() else null
    } catch (_: Exception) {
        null
    }

// "-<branch>" at the end of versionName: the branch (edition) the APK was built from (GITHUB_REF_NAME in the CI).
fun branchName(): String = System.getenv("GITHUB_REF_NAME")?.takeIf { it.isNotBlank() } ?: git("rev-parse", "--abbrev-ref", "HEAD") ?: "local"

android {
    namespace = "org.librehu.service"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.librehu.service"
        // The UJC201 runs Android 9.
        minSdk = 28
        targetSdk = 35
        versionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
        versionName = (git("describe", "--tags", "--always", "--dirty", "--exclude", "latest-*", "--exclude", "build-*") ?: "dev") + "-" + branchName()

        ndk {
            // The AC8257 is arm64; armeabi-v7a too for head units running a 32-bit Android (librehu_hw builds cleanly
            // for both). `-PextraAbi=x86_64`: also for an emulator (.github/workflows/diagnostics-test.yml).
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            providers.gradleProperty("extraAbi").orNull?.let { abiFilters += it }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildFeatures {
        aidl = true
        compose = true
    }
    // No signing key here: the CI signs the release APK with the LibreHU apps key 2026
    // (tools/ci/sign_apps_key_2026.sh, APK Signature Scheme v3). Debug builds use the Android debug key.

    buildTypes {
        // What the CI publishes: not debuggable, so that ART compiles it fully, and optimised by R8 (code and
        // resources shrunk, without renaming: proguard-rules.pro).
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Lint runs on its own; it must not block the release APK.
        checkReleaseBuilds = false
        // Privileged-only permission (SET_TIME) and a device stuck on Android 9 are expected here.
        disable += setOf("ProtectedPermissions", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
    // android.os.HwBinder & co. (system APIs): signatures only, the device's framework provides them.
    compileOnly(project(":hidlstub"))
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    // Material 3 Expressive (MaterialExpressiveTheme, MaterialShapes, connected button groups, wavy progress): 1.5.0
    // above the BOM's version, as the vault's mock-up (prototypes/service-designs, flavor aosp).
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation(libs.compose.material.icons)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.usb.serial)
    // QR code of the phone app pairing (bridge/).
    implementation(libs.zxing.core)
    implementation(libs.serialization.json)
}
