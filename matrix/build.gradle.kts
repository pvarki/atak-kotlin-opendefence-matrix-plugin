import java.util.Properties

// The Matrix process (docs/architecture.md): matrix-rust-sdk runs here, never in ATAK's process. Its dependencies are
// a reviewed allow-list (docs/decisions.md B6, B12); its own classes still pass the deny scan.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val devElementCall: String =
    Properties()
        .apply {
            rootDir
                .resolve("local.properties")
                .takeIf { it.isFile }
                ?.reader()
                ?.use(::load)
        }.getProperty("odmatrix.elementCallUrl", "")
        .also {
            require(
                it.isEmpty() || Regex("http://localhost:[0-9]{1,5}").matches(it),
            ) { "odmatrix.elementCallUrl must be http://localhost:<port>" }
        }

android {
    namespace = "fi.opendefence.atak.matrix.service"
    resourcePrefix = "matrix_" // the APK merges :matrix's resources with :app's: a shared name would silently override
    compileSdk = 36
    defaultConfig {
        minSdk = 28 // CallerGate needs PackageManager.hasSigningCertificate (Android 9)
        consumerProguardFiles("consumer-rules.pro") // JNA and the SDK's bindings, kept by name
        // The plugin's version, for the User-Agent MAS shows in the user's session list.
        buildConfigField("String", "PLUGIN_VERSION", "\"${providers.gradleProperty("pluginVersion").get()}\"")
    }
    buildFeatures {
        aidl = true
        buildConfig = true
    }
    buildTypes {
        // The ATAK signers CallerGate admits, as SHA-256. Debug: the SDK's development key, which signs developer ATAK
        // and is public, so debug builds belong on test handsets only. Release: the production ATAK-CIV key
        // ("O=ATAK Development Group"), read from the Google Play build 5.6.0.12 with `apksigner verify --print-certs`.
        // TAK.gov's ATAK-CIV civSmall release APKs 5.6.0.24, 5.7.0.17 and 5.8.0.10 (2026-11-19) and 5.7.0.18, 5.8.0.12
        // and 5.9.0.4 (2026-12-13) carry the same single signer, with valid v2 and v3 signatures (and v1, except for
        // 5.9.0.4) and no key rotation. An ATAK signed by any other key is refused (fails closed).
        debug {
            buildConfigField(
                "String",
                "ATAK_SIGNERS",
                "\"CC:B0:99:4D:EF:1E:51:28:77:A0:2B:F8:4E:F1:09:9E:BA:E3:D1:56:DD:78:E6:38:B7:7F:5C:31:C9:AC:72:34\"",
            )
            // Where the deployment does not serve Element Call (docs/platform.md, P14): a copy on the developer's
            // machine, reached over adb reverse, from local.properties (docs/development.md). Release builds use the
            // deployment's call.<domain> only.
            buildConfigField("String", "ELEMENT_CALL_URL", "\"$devElementCall\"")
        }
        release {
            buildConfigField(
                "String",
                "ATAK_SIGNERS",
                "\"94:CF:4B:AC:08:AC:FD:8A:90:DD:FC:E8:8F:57:72:21:5A:E0:63:98:33:D5:DD:8B:FE:3F:D6:81:9C:89:61:DA\"",
            )
            buildConfigField("String", "ELEMENT_CALL_URL", "\"\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { warningsAsErrors = true }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlin.stdlib) // bundled: this process has no ATAK to provide it
    implementation(libs.kotlinx.coroutines)
    implementation(libs.matrix.sdk) {
        exclude(group = "androidx.annotation") // compile-time annotations only; keeps AndroidX out of the APK
    }
    testImplementation(libs.kotlin.test.junit)
}
