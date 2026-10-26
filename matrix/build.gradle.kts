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
        // and is public, so debug builds belong on test handsets only. Release: none until the production ATAK
        // signer is known, so a release build refuses every caller (fails closed).
        debug {
            buildConfigField(
                "String",
                "ATAK_SIGNERS",
                "\"CC:B0:99:4D:EF:1E:51:28:77:A0:2B:F8:4E:F1:09:9E:BA:E3:D1:56:DD:78:E6:38:B7:7F:5C:31:C9:AC:72:34\"",
            )
            // Until the deployment serves Element Call (docs/platform.md, P14) (docs/features.md, Calls): a copy on the
            // developer's machine, reached over adb reverse, from local.properties. Release builds use the deployment's
            // call.<domain> only.
            buildConfigField("String", "ELEMENT_CALL_URL", "\"$devElementCall\"")
        }
        release {
            buildConfigField("String", "ATAK_SIGNERS", "\"\"")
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
