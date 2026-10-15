import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlin.jvm)
    jacoco
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Code the deny scan must refuse, one file per family: scanProbes (root build.gradle.kts) checks the scanner against
// it. Compiled like main, but never on main's classpath, in the jar or in :app.
val probe = sourceSets.create("probe")

listOf("compileKotlin", "compileProbeKotlin").forEach {
    tasks.named<KotlinCompile>(it) {
        // Link against JDK 17's API, whatever newer JDK runs the build.
        compilerOptions.freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    compileOnly(libs.kotlin.stdlib) // ATAK provides it at runtime
    testImplementation(libs.kotlin.test.junit)
    probe.compileOnlyConfigurationName(libs.kotlin.stdlib)
}

tasks.jacocoTestCoverageVerification {
    setOnlyIf { true } // no test run means 0% coverage, not a skipped check
    violationRules {
        rule {
            limit {
                counter = "INSTRUCTION"
                minimum = "0.75".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                minimum = "0.75".toBigDecimal()
            }
        }
    }
}
tasks.check { dependsOn(tasks.jacocoTestCoverageVerification) }
