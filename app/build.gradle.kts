import com.android.build.api.artifact.SingleArtifact
import org.w3c.dom.Element
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

buildscript {
    // This block compiles on its own, without the imports or the script's other declarations.
    // Settings come from any Gradle property source, as the SDK's own template reads them, else the gitignored
    // local.properties. TPP's build host writes its own into gradle.properties; the commit hook keeps them out of the
    // committed one (gradle-properties-build-host).
    val local =
        java.util.Properties().apply {
            rootDir
                .resolve("local.properties")
                .takeIf { it.isFile }
                ?.reader()
                ?.use(::load)
        }
    project.extensions.extraProperties["localProperties"] = local

    fun prop(key: String): String? = project.findProperty(key)?.toString() ?: local.getProperty(key)
    // Which build-host settings gradle.properties carries, by name only: their values may hold the TAK credential.
    listOf(rootDir, projectDir)
        .map { it.resolve("gradle.properties") }
        .filter { it.isFile }
        .flatMap { file ->
            java.util
                .Properties()
                .apply { file.reader().use(::load) }
                .stringPropertyNames()
                .filter { it.startsWith("takrepo.") || it.startsWith("sdk.path") || it == "takdev.plugin" || "org.gradle.project." in it }
        }.takeIf { it.isNotEmpty() }
        ?.let { project.logger.lifecycle("gradle.properties sets ${it.sorted().joinToString()}") }
    // takdev would otherwise add the Maven local repository, whose artifacts nobody can verify.
    // It reads both keys, from any property source.
    check(listOf("takrepo.requireMavenLocal", "requireMavenLocal").all { prop(it) == null }) {
        "takrepo.requireMavenLocal and requireMavenLocal must not be set"
    }
    // One build per ATAK line (major.minor), chosen by atakVersion. Each line builds against one SDK release: devkit
    // mode fetches it by version, and a local SDK must have its main.jar. Its takdev is pinned by version for devkit
    // mode and by sha256 for the SDK's jar, because takdev runs inside the build with full access.
    val atakVersion = project.providers.gradleProperty("atakVersion").get()
    val line = atakVersion.split('.').take(2).joinToString(".")
    val (sdkVersion, mainJarSha256, takdevVersion, takdevSha256) =
        mapOf(
            // line to (SDK release, its main.jar's sha256, its takdev version, its atak-gradle-takdev.jar's sha256)
            "5.6" to
                listOf(
                    "5.6.0.18",
                    "36645a2d67f010ca05a141972bb9a947be8572a520287200dd9d195151013796", // pragma: allowlist secret
                    "3.5.3",
                    "50b05fd4fe7600042ab6e63a05bf688c955a300beb682bfeca973ec93cad0436", // pragma: allowlist secret
                ),
            "5.8" to
                listOf(
                    "5.8.0.7",
                    "5c7fbf78897b3cc184734fa7e5000c9adf0238e3e34a646009878b6982d1b27f", // pragma: allowlist secret
                    "3.6.0",
                    "ab445f52ad491db2304723c4e9905f806867d7e27daba73ca392bfde27a256ba", // pragma: allowlist secret
                ),
        )[line] ?: error("atakVersion $atakVersion: ATAK $line has no entry in the line table in app/build.gradle.kts")
    check(sdkVersion.startsWith("$atakVersion.")) { "atakVersion $atakVersion is not that of ATAK $line's SDK, $sdkVersion" }
    project.extensions.extraProperties["atakSdkVersion"] = sdkVersion
    val takrepo = prop("takrepo.url") // devkit mode: set only where the TAK repo is reachable
    repositories {
        if (takrepo != null) {
            // The TAK credential goes to one repo, for one group, and Central never serves that group. Filters on these
            // repositories only, never exclusiveContent: that edits every repository added later, and TPP's init script
            // adds back its own after the build has used it, which Gradle refuses.
            maven(takrepo) {
                credentials {
                    username = prop("takrepo.user")
                    password = prop("takrepo.password")
                }
                content { includeGroup("com.atakmap.gradle") }
            }
            mavenCentral { content { excludeGroupByRegex("""com\.atakmap(\..+)?""") } } // whatever takdev depends on
        }
    }
    dependencies {
        if (takrepo != null) {
            project.logger.lifecycle("ATAK SDK $sdkVersion: devkit mode, from ${java.net.URI(takrepo).host}")
            classpath("com.atakmap.gradle:atak-gradle-takdev:$takdevVersion") // exact pin, never a dynamic version
        } else {
            fun sha256(file: File): String? {
                if (!file.isFile) return null
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                java.security.DigestInputStream(file.inputStream(), digest).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
                return digest.digest().joinToString("") { "%02x".format(it) }
            }
            // Local mode: one SDK folder, the line's, gives both takdev and main.jar. A Gradle property sdk.path, else
            // sdk.path.<line> (a checkout that builds both lines), else sdk.path, else the SDK samples layout (two
            // folders up).
            val named =
                project.findProperty("sdk.path")?.toString()
                    ?: local.getProperty("sdk.path.$line")
                    ?: local.getProperty("sdk.path")
            val samples = rootDir.resolve("../..").canonicalFile
            val sdk =
                named?.let { File(it).canonicalFile }
                    ?: samples.takeIf { it.resolve("main.jar").isFile }
                    ?: error("Set sdk.path.$line or sdk.path in local.properties, or build with -PsdkFree=true")
            // takdev reads local.properties' sdk.path before any other setting, and takes main.jar from an ATAK source
            // tree or the samples layout before any sdk.path: refuse each one that is not this SDK.
            check(local.getProperty("sdk.path")?.let { File(it).canonicalFile } in listOf(null, sdk)) {
                "local.properties' sdk.path, which takdev reads first, is not $sdk: name each line's SDK as sdk.path.<major.minor>"
            }
            check(!samples.resolve("ATAK/app/build/libs/main.jar").exists()) {
                "takdev would compile against $samples/ATAK/app/build/libs/main.jar: build outside an ATAK source tree"
            }
            check(samples == sdk || !samples.resolve("main.jar").exists()) {
                "takdev would compile against $samples/main.jar, not $sdk's: build ATAK $line from a checkout outside that SDK"
            }
            check(prop("takdev.plugin") == null) { "takdev.plugin is not read: the build takes takdev from the line's SDK" }
            // The line table names the SDK release whose main.jar and takdev were reviewed. Another patch release of the
            // same line builds too, with a warning that names its hashes. An SDK of another line still fails, and so
            // does a takdev of another version.
            val mainJar = sha256(sdk.resolve("main.jar")) ?: error("$sdk has no main.jar")
            val found =
                if (mainJar == mainJarSha256) {
                    sdkVersion
                } else {
                    val release = Regex("""^\+ ATAK CIV (\d+(\.\d+){3}) SDK\b""")
                    sdk
                        .resolve("CHANGELOG.txt")
                        .takeIf { it.isFile }
                        ?.useLines { lines -> lines.firstNotNullOfOrNull { release.find(it)?.groupValues?.get(1) } }
                        ?: error("$sdk is not the ATAK $sdkVersion SDK, and its CHANGELOG.txt names no SDK release")
                }
            check(found.startsWith("$atakVersion.")) { "$sdk is the ATAK $found SDK, not an ATAK $atakVersion one" }
            val jar = sdk.resolve("atak-gradle-takdev.jar")
            val takdev = sha256(jar) ?: error("$sdk has no atak-gradle-takdev.jar")
            if (takdev != takdevSha256) {
                val shipped =
                    java.util.jar
                        .JarFile(jar)
                        .use { it.manifest?.mainAttributes?.getValue("takdevVersion") }
                check(shipped == takdevVersion) { "$jar is takdev $shipped, not takdev $takdevVersion, which ATAK $line builds with" }
            }
            if (mainJar != mainJarSha256 || takdev != takdevSha256) {
                project.logger.warn(
                    "ATAK SDK $found in $sdk is not the reviewed release, $sdkVersion: main.jar sha256 $mainJar, " +
                        "atak-gradle-takdev.jar sha256 $takdev. Check that this SDK is TAK.gov's; the deny rules and the " +
                        "surface locks were reviewed against $sdkVersion.",
                )
            }
            project.extensions.extraProperties["sdk.path"] = sdk.path
            project.logger.lifecycle("ATAK SDK $found: local, $sdk")
            classpath(files(jar))
        }
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Read once, in the buildscript block above.
val local = extra["localProperties"] as Properties

fun prop(key: String): String? = findProperty(key)?.toString() ?: local.getProperty(key)

val atakVersion = providers.gradleProperty("atakVersion").get()
val pluginVersion = providers.gradleProperty("pluginVersion").get()
val devKit = prop("takrepo.url") != null

// The build settings takdev reads while it applies (the SDK's documented build interface).
extra["ATAK_VERSION"] = atakVersion
extra["isDevKitEnabled"] =
    object : groovy.lang.Closure<Boolean>(this) {
        fun doCall() = devKit
    }
extra["takrepoUrl"] = prop("takrepo.url").orEmpty()
extra["takrepoUser"] = prop("takrepo.user").orEmpty()
extra["takrepoPassword"] = prop("takrepo.password").orEmpty()
// Devkit mode: no takrepo.devkit.version, as in the SDK's samples. takdev takes the newest patch release of atakVersion
// on the TAK repo: that repo has not had the local SDK's exact release (TPP, 2026-10-26).
// Every com.atakmap artifact comes from the TAK repo, never Google or Central (their filters below). Declared before
// takdev applies, because takdev uses its own repositories while it applies. Filters, not exclusiveContent (buildscript
// block above).
if (devKit) {
    repositories {
        maven(prop("takrepo.url")!!) {
            name = "takrepoAtak"
            credentials {
                username = prop("takrepo.user")
                password = prop("takrepo.password")
            }
            content { includeGroupByRegex("""com\.atakmap(\..+)?""") }
        }
    }
}
apply(plugin = "atak-takdev-plugin")
// takdev 3.6.0 (the ATAK 5.8 line) runs installRequiredNdk before every build: on CI, for a build file that names an
// ndkVersion (AGP always reports a default), it starts the Android SDK's sdkmanager, which downloads outside dependency
// verification. ODMatrix's native libraries come prebuilt and need no NDK.
tasks.matching { it.name == "installRequiredNdk" }.configureEach { enabled = false }
// Devkit mode: takdev logs only "Failed to resolve remote" when the SDK does not resolve, and not which version it took.
// Resolve atakVersion's patch releases as takdev does and name the version found or each failure's causes; Gradle's
// messages carry no credentials.
if (devKit) {
    val sdk = "[$atakVersion,${atakVersion.substringBeforeLast('.')}.${atakVersion.substringAfterLast('.').toInt() + 1})"

    fun causes(t: Throwable) = generateSequence(t) { it.cause }.joinToString(" <- ") { it.message?.lineSequence()?.first() ?: "$it" }
    for (module in listOf("api", "javadoc")) {
        val probe = configurations.detachedConfiguration(dependencies.create("com.atakmap.app.civ.common:$module:$sdk"))
        probe.incoming.resolutionResult.root.dependencies.forEach {
            when (it) {
                is org.gradle.api.artifacts.result.ResolvedDependencyResult -> logger.lifecycle("ATAK SDK $module: ${it.selected.id}")
                is org.gradle.api.artifacts.result.UnresolvedDependencyResult -> logger.lifecycle("ATAK SDK $module: ${causes(it.failure)}")
            }
        }
        probe.incoming
            .artifactView {
                lenient(
                    true,
                )
            }.artifacts.failures
            .forEach { logger.lifecycle("ATAK SDK $module artifact: ${causes(it)}") }
    }
}

repositories {
    // takdev adds a project repository, which hides the settings repositories here.
    google { content { excludeGroupByRegex("""com\.atakmap(\..+)?""") } }
    mavenCentral { content { excludeGroupByRegex("""com\.atakmap(\..+)?""") } }
}

// Layout AAaaMMmmpp: ATAK major and minor, then the plugin's major, minor and patch, two digits each (a leading
// zero drops). ATAK 5.6 with 1.2.3 gives 506_010_203. The ATAK baseline leads, so moving to a newer ATAK always
// upgrades. The maximum stays below Android's 2_100_000_000.
fun versionCodeOf(
    plugin: String,
    atak: String,
): Int {
    val (major, minor, patch) = plugin.substringBefore('+').split('.').map(String::toInt)
    val (atakMajor, atakMinor) = atak.split('.').map(String::toInt)
    require(atakMajor in 1..20 && listOf(atakMinor, major, minor, patch).all { it in 0..99 }) {
        "$plugin for ATAK $atak does not fit the versionCode layout"
    }
    return (atakMajor * 100 + atakMinor) * 1_000_000 + major * 10_000 + minor * 100 + patch
}

android {
    namespace = "fi.opendefence.atak.matrix"
    compileSdk = 36 // AGP 8.13 compiles against API 36.1 at most; API 37 needs AGP 9, which takdev blocks
    // ATAK's key-carrying socket factory extends Apache's, which ATAK loads at runtime; TakKeySockets compiles against
    // it.
    useLibrary("org.apache.http.legacy")
    defaultConfig {
        minSdk = 28 // the Matrix process's CallerGate needs Android 9
        // Plugin code runs in ATAK's process under ATAK's own target; this one governs only the Matrix process.
        targetSdk = 37
        // From gradle.properties: TPP builds have no .git, so never takdev's git-based versions.
        versionName = pluginVersion
        versionCode = versionCodeOf(pluginVersion, atakVersion)
        // The version ODMain shows (docs/features.md, ODMain).
        buildConfigField("String", "PLUGIN_VERSION", "\"$pluginVersion\"")
        ndk { abiFilters += "arm64-v8a" } // the Matrix SDK's native library, for 64-bit ARM only (docs/decisions.md B6)
    }
    buildFeatures { buildConfig = true }
    // Code that only one ATAK line needs: src/atak<major.minor>/kotlin, built only when atakVersion names that line.
    sourceSets["main"].kotlin.srcDir("src/atak${atakVersion.substringBeforeLast('.')}/kotlin")
    flavorDimensions += "application"
    productFlavors {
        create("civ") {
            dimension = "application"
            manifestPlaceholders["atakApiVersion"] = "com.atakmap.app@$atakVersion.CIV"
        }
    }
    // The SDK development key, trusted only by developer ATAK; nothing secret in the repo.
    // Set only when all four settings exist, so a missing one never nulls AGP's debug config.
    val (keyFile, storePass, alias, keyPass) =
        listOf("takDebugKeyFile", "takDebugKeyFilePassword", "takDebugKeyAlias", "takDebugKeyPassword").map(::prop)
    if (keyFile != null && storePass != null && alias != null && keyPass != null) {
        signingConfigs.getByName("debug") {
            storeFile = rootProject.file(keyFile) // absolute stays absolute; relative means the repo root
            storePassword = storePass
            keyAlias = alias
            keyPassword = keyPass
        }
    } else {
        logger.warn("No takDebugKey* settings in local.properties: debug APKs get the Android debug key, which developer ATAK refuses")
    }
    buildTypes {
        debug { matchingFallbacks += "sdk" } // takdev's devkit variants, which TPP builds with
        release {
            // Unsigned: TAK.gov's TPP signs it.
            isMinifyEnabled = true
            proguardFiles("proguard-rules.pro") // never proguard-android-optimize.txt
            matchingFallbacks += "odk"
            vcsInfo.include = false // TPP builds have no .git: the same bytes from a checkout or an archive
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = true } } // takdev's lint fails release builds without it
    bundle {
        storeArchive { enable = false } // TAK's inner signing check needs it off
        // Every language in every install: a split could leave values-fi off the device (lint AppBundleLocaleChanges).
        language { enableSplit = false }
    }
    lint {
        warningsAsErrors = true
    }
}

// The merged manifest exports exactly the discovery stub and the Matrix process's two entry points, and requests the
// network and, for calls, what a call needs. Anything but an absent attribute or a literal false counts as exported, so
// a resource reference cannot hide one.
androidComponents.onVariants { variant ->
    val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    val checkSurface =
        tasks.register("check${variant.name.replaceFirstChar { it.uppercase() }}ManifestSurface") {
            group = LifecycleBasePlugin.VERIFICATION_GROUP
            inputs.file(manifest)
            doLast {
                val ns = "http://schemas.android.com/apk/res/android"
                val doc =
                    DocumentBuilderFactory
                        .newInstance()
                        .apply {
                            isNamespaceAware = true
                            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                        }.newDocumentBuilder()
                        .parse(manifest.get().asFile)

                fun names(
                    vararg tags: String,
                    keep: (Element) -> Boolean = { true },
                ) = tags
                    .flatMap { tag -> doc.getElementsByTagName(tag).let { l -> List(l.length) { l.item(it) as Element } } }
                    .filter(keep)
                    .map { it.getAttributeNS(ns, "name") }
                    .toSet()
                val exported =
                    names("activity", "activity-alias", "service", "receiver", "provider") {
                        it.getAttributeNS(ns, "exported") !in setOf("", "false")
                    }
                val permissions = names("uses-permission", "uses-permission-sdk-23")
                // ATAK's plugin stub, and the Matrix process's binder and OAuth redirect (docs/architecture.md);
                // nothing else.
                val allowed =
                    setOf(
                        "com.atakmap.app.component",
                        "fi.opendefence.atak.matrix.service.MatrixService",
                        "fi.opendefence.atak.matrix.service.LoginActivity",
                    )
                check(exported == allowed) { "Exported components: $exported" }
                // The Matrix process's network; then calls (docs/features.md, Calls): the microphone and camera, audio
                // routing, the call notifications and the ring's full screen, and the foreground service that keeps a
                // call going behind the map.
                val requested =
                    setOf("INTERNET", "RECORD_AUDIO", "CAMERA", "MODIFY_AUDIO_SETTINGS", "POST_NOTIFICATIONS") +
                        setOf("USE_FULL_SCREEN_INTENT", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE") +
                        setOf("FOREGROUND_SERVICE_CAMERA")
                check(permissions == requested.map { "android.permission.$it" }.toSet()) { "Requested permissions: $permissions" }
            }
        }
    tasks.named("check") { dependsOn(checkSurface) }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":matrix")) // runs in the plugin's own process; ATAK's side may reach only its AIDL
    compileOnly(libs.kotlin.stdlib) // ATAK provides it; takdev adds ATAK's main.jar compileOnly
}

// What the APK ships is locked: a new or changed library fails the build until app/gradle.lockfile is rewritten, so
// it shows in review, and the vulnerability scan reads that file (README, Vulnerabilities).
dependencyLocking { lockMode.set(LockMode.STRICT) }
configurations.matching { it.name == "civReleaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
