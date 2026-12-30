# OpenDefence Matrix plugin (ODMatrix)

ODMatrix is an ATAK plugin: Matrix chat beside the map, on the same Matrix account the user has in Element X. One
APK per ATAK line in `gradle/atak-lines.txt`, every line from `main`.
The design is in `docs/` (README lists it); `docs/decisions.md` binds, and a change to a decision is a change to that
file. Keep this file small.

## Commands

- Setup: a JDK 17 to 24, and `local.properties` with `sdk.dir`, `sdk.path` and the four `takDebugKey*` settings
  (README). Settings come from any Gradle property source or `local.properties`, never a committed
  `gradle.properties` (the commit hook refuses one; TPP's build host writes its own there). A checkout that builds
  every ATAK line names each SDK as `sdk.path.<major.minor>`, and sets no `sdk.path`.
- Test without the SDK: `./gradlew -PsdkFree=true check` (coverage floor: `:core` 75% instructions and branches,
  fail-closed).
- Full local gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease` builds the line `atakVersion` in
  `gradle.properties` names. Another line from the same checkout: add `-PatakVersion=<major.minor>.0`, and
  `-Psdk.path=<that SDK>` unless `local.properties` names it as `sdk.path.<major.minor>`. Run every line's gate
  before a PR, on JDK 17 as TPP builds.
- ATAK lines: `gradle/atak-lines.txt` lists them; `./gradlew -PsdkFree=true checkAtakLines`, also part of `check`,
  checks their trust lines and sweep records. Adding or retiring a line: README, ATAK lines.
- Deny scan (J1), also part of `check`: `./gradlew scanClasses` (`:core` alone with `-PsdkFree=true`). Rules in
  `gradle/class-scan-rules.txt`, findings in `<module>/build/reports/class-scan/`. `scanProbes`, also part of
  `check`, guards the scanner itself: scanProbes keeps the probe set refused; scanClasses refuses it anywhere it ships.
- Surface lock (J1), also part of `check`: `./gradlew checkClassSurface`. After a reviewed change,
  `./gradlew writeClassSurface` rewrites `gradle/class-surface-*.txt` (`core`, `app` and `matrix`); review the
  diff.
- Lint and format: `prek run --all-files`; `./gradlew ktlintFormat`.
- Version bump, once per PR, last: `bump-my-version bump patch|minor|major`.
- Hooks, once per clone, with prek installed per user (`uv tool install prek`):
  `prek install --hook-type pre-commit --hook-type commit-msg`.
- Dependency change: empty `<components>` in `gradle/verification-metadata.xml` (Gradle never prunes, and the
  build refuses a missing file). From an empty `GRADLE_USER_HOME`, run
  `./gradlew --write-verification-metadata sha256 --rerun-tasks -PsdkFree=true check`, then each line's full gate
  the same way, the oldest line's with `--write-locks` added: the APK's lock refuses a library it does not list, so
  the lock is written in that run, or the run stops there with the metadata half written (`--write-locks` also writes
  a root `settings-gradle.lockfile`, which git ignores). The other lines' gates then have to pass on that lock. Add the other
  OSes' `aapt2-<version>-{linux,osx,windows}.jar` sha256 by hand, after checking its sha1 against Google Maven's. Review
  the diff, and `app/gradle.lockfile`: it is what the APK ships, and the vulnerability scan reads it.
- User manual: `docs/user_manual/usermanual.typ` and its `images/`, content only (`docs/user_manual/README.md`); update
  it in the same PR as any change a user sees. CI's `manual-preview` job builds the PDF as the release does, with
  python-tpp-preflight's `tpp-manual` action and OpenDefence's template; the release adds it to the TPP zips
  (README, Release).
- Manual check, in every PR: a change a user sees updates the user manual's text and screenshots in the same PR, and
  the built PDF (CI's `manual-preview`) is checked against `docs/user_manual/STYLE.md`: layout, page breaks and
  screenshot sizes. A PR that changes nothing a user sees says "No manual change".
- TPP zips: CI attaches `OpenDefenceMatrix-<version>-atak<line>.zip` for each line in `gradle/atak-lines.txt` to
  the `v<version>` release, under the root folder `OpenDefenceMatrix/` that names the signed APK, each with the user
  manual, plus `OpenDefenceMatrix-<version>-usermanual.pdf` (the newest line's) and
  `OpenDefenceMatrix-<version>-sbom.cdx.json`. TPP builds the line the zip's `gradle.properties` names. The release
  stays a pre-release until `signed_build.yml` has checked each line's TPP-signed APK (README, Release).
- Vulnerabilities: `vulnerabilities.yml`, daily. A finding in `app/gradle.lockfile` fails it; accept one only in
  `osv-scanner.toml`, with `ignoreUntil` and a reason (README, Vulnerabilities).
- TPP preflight: pull requests from this repository's own branches (not forks, not Dependabot) replay TPP's build
  (`tpp_preflight.yml`; README, TPP preflight). Anyone who can push a branch here can read the ATAK SDK through
  it: write access is only for people who may hold it.
- Shared CI: `signed_build.yml` and `vulnerabilities.yml` only call python-tpp-preflight's reusable workflows,
  pinned by full sha. Change what they do there (that repository's `docs/ci.md`).

- Agent sandbox: add `--gradle-user-home .gradle-home --no-daemon` to Gradle runs.

## Architecture & boundaries

- Layers: core `core/` (plain Kotlin, no Android or ATAK types: `PluginLog`, `CotRules`, `Rooms` and the other pure
  logic); edge `app/` (the ATAK plugin; ATAK's `main.jar` is compileOnly); edge `matrix/` (an Android library that
  runs in the plugin's own process: matrix-rust-sdk, never loaded in ATAK); composition `MatrixPlugin`, the single
  root in ATAK's process, entered only through `app/src/main/assets/plugin.xml`.
- Allowed directions: `:app` → `:core`, `:matrix` → `:core`, and `:app` → `:matrix`'s AIDL package only, over a
  binder to the other process. ATAK's side never calls into `:matrix` directly: the deny scan would follow it there.
- Contracts: the SDK's current pattern, `IPlugin` with `IHostUIService`, `Pane` and `ToolbarItem`. Never
  `AbstractPlugin`, `DropDownMapComponent` or `DropDownReceiver`: the SDK keeps them for migration only.
- Do not copy: the ATAK SDK samples (SDK licence section 6), the GPL-3.0 atak-civ examples, or XVoice build files.
- ODMatrix aims at features similar to Element X's (docs/features.md), built on matrix-rust-sdk and its Kotlin
  bindings (Apache-2.0) from the SDK's docs and the Matrix specification. Element X, Compound and Element Call are
  AGPL-3.0 and are not part of the APK (docs/licensing.md).
- Tripwire: `git grep -nE '^import (androidx?|dalvik|com\.atak|com\.atakmap|gov\.tak)\.' -- core/` prints nothing.

## Crown jewels

The assets and attack paths are in docs/security.md. Never put details of unpatched weaknesses in other systems into
this repository: its source archive goes to TAK.gov.

- J1, ATAK's process (TAK key, positions, map): plugin code runs there. Chokepoints: the deny scan and surface locks,
  whose one exception (`gradle/class-scan-exceptions-app.txt`: `TakKeySockets`, zero-touch sign-in) is written up in
  docs/security/zero-touch-sign-in.md. And CotImport, which lets only allowed types and details through.
- JM, the Matrix session and E2EE keys, Keystore-sealed in the `:matrix` data dir. Chokepoints: the process split,
  CallerGate on every binder call, `TrustAnchors`, and Files/Attach, which leave nothing decrypted in shared storage.
- JP (platform), matrixrmapi's MAS admin credential: it mints any user's session. Chokepoint: matrixrmapi's mesh policy
  and edge-identity check; the client-session route (docs/platform.md, P3) only behind both.
- J2 release and signing (TPP signs; `git archive` of a tag on reviewed `main`, with only `atakVersion` set per line; a
  release stays a pre-release until `signed_build.yml` has checked every line's APK against TPP's pinned certificate,
  the package, the version and the line), J3 the supply chain (wrapper sha256, strict verification, the sha256 pins of
  each ATAK line's takdev and main.jar (another patch release of the line builds locally with a warning),
  osv-scanner by sha256, the APK's dependency lock, exact versions, fences), J4 SDK licence material (`no-binaries`,
  `ci-sealed`, and the SDKs only in the internal packages `ghcr.io/pvarki/atak-civ-sdk-<line>`, read by the preflight
  job: README, TPP preflight).

## Gotchas

- The ATAK SDK may not be redistributed: never in git, CI caches, artifacts or zips.
- One build per ATAK line (major.minor), every line from `main`: `atakVersion` in `gradle.properties` picks the line
  (5.8.0, the default for a checkout), and CI bakes each line's TPP zip from the same tag (README, ATAK lines). Code
  uses the API every line's main.jar shares: no reflection, no version checks. Where a newer line deprecates such an
  API, the deprecation is suppressed on the narrowest scope, naming the replacement (`TakKeySockets`). Code that only
  one line needs goes in `app/src/atak<major.minor>/kotlin`, which only that line compiles; run the full gate per
  line. The surface lock is one file per module, so line-only code that reaches other APIs needs per-line locks first.
- A new line follows the checklist in README, ATAK lines: its row in `gradle/atak-lines.txt`, its `com.atakmap` trust
  lines and its main.jar's sweep record, which `checkAtakLines` checks. The lines share the catalog's `kotlinStdlib`,
  the ATAK-ships list in the root `build.gradle.kts`, the first part of `proguard-rules.pro`, `minSdk` and the surface
  locks: check each against the new SDK's `docs/dependencies.txt` and `proguard-release-keep.txt`. Shared library
  versions follow the oldest line: `kotlinStdlib` and every compileOnly version are no newer than any line ships
  (5.6 to 5.9 ship kotlin-stdlib 2.2.0 or newer).
- takdev reads `sdk.path` from `local.properties` before `-P` or anything the build sets, and takes `main.jar` from an
  ATAK source tree or the SDK two folders up before any `sdk.path`. So the build resolves one SDK folder and takes
  takdev from it. It refuses `takdev.plugin`, and a `local.properties` `sdk.path` or a checkout layout that would give
  takdev another SDK. The SDKs ship the same development key.
- Code in ATAK's process never bundles a library ATAK ships; declare it compileOnly. `:matrix` is the one
  exception: `pluginProcessShips` in the root build lists the exact coordinates it bundles, and
  `atakProvidedPackages` the packages ATAK loads parent-first, where reachability stops. Both are reviewed
  decisions (docs/decisions.md, B12); a change needs review. Every other runtime dependency of `:matrix` is a
  decision of its own (docs/decisions.md, B6).
- takdev blocks Gradle 9 and AGP 9, and the configuration cache. Gradle stays on 8.14.x patches, which run on JDK
  17 to 24 only: JDK 25 fails with a bare version number.
- takdev 3.6.0 and 3.7.0, which the lines' SDKs ship, add `installRequiredNdk`, which starts the Android SDK's
  sdkmanager on CI; the build turns it off. ODMatrix's native libraries come prebuilt and need no NDK.
- TPP builds in devkit mode (`takrepo.force`, `.url`, `.user`, `.password` and `.snapshot`, written into
  gradle.properties): takdev and the SDK (`com.atakmap.app.civ.common:api` and `:javadoc`, and `:coreRules`,
  `:mapping` and `:apk` from `com.atakmap.app.civ.release` in TPP's production builds, `.sdk` for debug, `.odk`
  otherwise, and `com.atakmap.app.civ.release:keystore`, which takdev's `civReleaseKeystore` configuration names and
  only TPP's SBOM step resolves) come from artifacts.tak.gov, and from that repo only: takdev at its pinned version,
  the SDK at the newest patch release of `atakVersion` there, as in the SDK's samples (that repo may not hold the local
  SDK's exact release). Their hashes cannot be recorded in advance, so `gradle/verification-metadata.xml` trusts
  takdev's version and the line's SDK patch releases (README, Release); the `gradle-verification-strict` hook accepts
  no other trust. An init script routes every repository through TAK's mirror first, which serves the Gradle Plugin
  Portal's copies: `also-trust` holds their exact sha256 where the bytes differ from Central's or Google's.
- TPP runs Fortify over the zip's sources. The deny scanner's probes, deliberately unsafe code that never ships,
  stay out of the zip through `.gitattributes`. Fortify reports a string constant whose name says password (a
  preference key's name too) as a hard-coded password, and a `//` comment in Kotlin that says secret
  (`pragma: allowlist secret` included) as a password in a comment: name such constants for what they hold
  (`CREDENTIAL`), and keep detect-secrets' exceptions for Kotlin sources in `.secrets.baseline`. `tpp-check` points
  at both, and finds missing POM trust lines, without a build.
- The SDK's manual template (`formatting.typ`, `titlepage.svg`, its fonts) may not be redistributed either:
  `no-binaries` refuses it. The manual uses OpenDefence's template, which python-tpp-preflight ships.
- Every ATAK line checks against one rules file and one set of surface locks, and a line needs a reviewed sweep of its
  main.jar into the rules before its first tag: the sweep records in the header of `gradle/class-scan-rules.txt` name
  each main.jar and its review. A name that only a newer line has fails the oldest line's gate and release build, and
  a lock line that only a newer line's build writes shows in review.
- Gradle never verifies `files()`, `fileTree()` or `apply(from)`; the fences refuse them, apart from takdev's
  hash-checked jar.
- Use `object :`, never SAM lambdas, in ATAK callbacks. Never add `proguard-android-optimize.txt`.
- Never use `android.R.style.Theme_Holo` in code: it is deprecated and fails the build. Use `R.style.PluginTheme`.
- The plugin description is one line. Versions come from `gradle.properties`, never takdev's git-based ones,
  because TPP builds have no `.git`.
- takdev's lint runs in release builds only.
- `:core` is bounded to the JDK 17 API, but no lint checks Android's API level there: review `:core` changes
  against the plugin's minSdk.
- Never set `takrepo.requireMavenLocal` or `requireMavenLocal`; the build refuses both.
- Debug (SDK-key) builds go on test handsets only. A signer change needs an uninstall.
- Emulators and test handsets: see docs/development.md.
- Dispatch the PR workflow from a branch: on `main` it fails `no-commit-to-branch`.
- A Dependabot PR needs a version-bump commit before it can merge.
- Logging is settled: logcat through JUL (`PluginLog` in `:core`), with the AUDIT level for security events.
  Never log keys, credentials, positions or message content.
- What ATAK and TPP do unexpectedly at run time (preference dialogs, Clear Content, signers, class loading) is in
  [ATAK-NOTES.md](ATAK-NOTES.md); add to it what a plugin learns.
- The UI follows the phone's language: English in `values/`, Finnish in `values-fi/`, and no language setting in
  the plugin. ATAK keeps its own language at en-US, so every plugin string goes through the context `PhoneLanguage`
  wraps; never take strings, layouts or pages from ATAK's plugin context or the map's. Format dates, units and
  numbers with that context's locale (`resources.configuration.locales[0]`), not `Locale.getDefault()`, which is
  ATAK's en-US. Every text a user sees comes from a resource, including those built in code: spoken or written cues,
  names of modes and kinds, and text a server sends in a fixed language. A string missing from `values-fi/` shows
  in English, so add both in the same change, and check that the longer Finnish text still fits.
- Prettier formats Markdown tables to their widest cell, so one long row re-pads the whole table and prek fails on
  the reformat. Keep table cells short, or run `prek run --all-files` and commit what it writes.
- Deliberate deviations from the pvarki standards: no Dockerfile (the ATAK SDK cannot go in an image; the
  SDK-free build is pinned by the wrapper and dependency verification); and config-ci-library's `general-check`
  still runs its own actions by tag and `validate-bumpversion@main`, and its `release-notes` runs
  `docker/login-action` by tag. Those two are fixed upstream, not here.
- Commit subjects of 50 characters or fewer are checked in review; the commit-msg hook checks the type only.
- Read a bus message's extras inside a `try`: an extra that cannot be unparcelled makes `getStringExtra` throw on
  ATAK's main thread, which kills ATAK.
- Java's regex engine recurses once per repetition of a group, and the `StackOverflowError` it throws on a long input
  is no `RuntimeException`: cap the length of anything from outside before matching it against a pattern that repeats
  a group.

## Kotlin rules

- ktlint's official style through `.editorconfig`. Android Lint and `allWarningsAsErrors` are gates, with no
  baselines.
- JUnit 4, kotlin-test and hand-written fakes; no mocking framework.
- Every dependency needs the maintainers' approval (docs/decisions.md, B6).
- Sources are Kotlin and build scripts `.kts` only.
- The deny scan is J1's hard stop over the entry points `gradle/class-scan-rules.txt` enumerates in the JDK, Android,
  Kotlin and ATAK: reflection, class loading, process execution, custom trust, process-wide JVM hooks, web content and
  the ATAK credential, certificate, key and token stores it names. It reads `:core`'s classes, and in every `:app`
  variant the dexed classes reachable from `plugin.xml`'s `impl` classes, the only ones ATAK's process instantiates
  (docs/decisions.md, B12). A missing root fails the scan; the rest of the APK runs in the plugin's own process.
  `scanReach` proves the pruning on `:core`'s reach probes. It also refuses invokedynamic, which the root compiler flags
  keep Kotlin from emitting. A class rule also matches subtypes, and a method or field rule also matches a reference
  through a subtype, resolved from the scanned classes, the compile classpath and the build's JDK (the SDK-free `:core`
  scan has no android.jar; `:app` rescans `:core` with it). ATAK's `main.jar` itself is not scanned, so an ATAK API the
  rules do not name passes: review covers the rest. A rule change needs security review. `kotlin-forbidden-apis` is
  advisory early feedback on the usual spellings in source.
- The surface lock is J1's reviewed guard: `gradle/class-surface-core.txt` (`:core`, checked by the SDK-free job)
  and `gradle/class-surface-app.txt` (`:app` civRelease) list every external class, field and method the
  classes reference, without descriptors. `check` fails on an added or a stale line and prints both. Known
  ceiling: a field or method a plugin class inherits, used through a plugin-typed receiver (`this` included), has
  the plugin class as its owner and is left out of the lock; review sees only the supertype's class line.

## Related repos

- pvarki/config-ci-library: the pre-commit config, `general-check`, `tag-release` and `release-notes`.
- pvarki/markdown-pvarki-best_practises: the standards.
