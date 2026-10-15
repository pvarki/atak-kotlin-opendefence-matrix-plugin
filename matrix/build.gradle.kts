// The Matrix process (PLAN.md §5): matrix-rust-sdk runs here, never in ATAK's process. Its dependencies are the
// owner-approved allow-list (B6, B12); its own classes still pass the deny scan.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "fi.opendefence.atak.matrix.service"
    compileSdk = 36
    defaultConfig {
        minSdk = 21
        consumerProguardFiles("consumer-rules.pro") // JNA and the SDK's bindings, kept by name
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { warningsAsErrors = true }
}

dependencies {
    implementation(libs.kotlin.stdlib) // bundled: this process has no ATAK to provide it
    implementation(libs.kotlinx.coroutines)
    implementation(libs.matrix.sdk) {
        exclude(group = "androidx.annotation") // compile-time annotations only; keeps AndroidX out of the APK
    }
    testImplementation(libs.kotlin.test.junit)
}
