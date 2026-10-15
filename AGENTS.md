# OpenDefence Matrix plugin (ODMatrix)

ODMatrix is an ATAK 5.6 plugin: Matrix chat beside the map, on the same Matrix account the user has in Element X.
`PLAN.md` is the plan of record; its decisions bind. Keep this file small.

TODO(owner): the pvarki agent standard block arrives with harness 1.0.0 (template plan, D8). Nothing is copied
from the unreleased harness branch.

## Commands

- Setup: a JDK 17 to 24, and `local.properties` with `sdk.dir`, `sdk.path` and the four `takDebugKey*` settings
  (README). Settings come from `-P` or `local.properties` only, never the committed `gradle.properties`.
- Test without the SDK: `./gradlew -PsdkFree=true check` (coverage floor: `:core` 75% instructions and branches,
  fail-closed).
- Full local gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease`.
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
  `./gradlew --write-verification-metadata sha256 --rerun-tasks -PsdkFree=true check`, then the full gate the
  same way. Add the other OS's `aapt2-<version>-{linux,osx}.jar` sha256 by hand, after checking its sha1 against
  Google Maven's. Review the diff.
- TPP zip, only from a tag on reviewed `main`:

  ```sh
  git fetch origin main --tags && git merge-base --is-ancestor v<version> origin/main && git archive --format=zip --prefix=<repo>/ -o <scratch>/<repo>-<version>.zip v<version>
  ```

- Agent sandbox: add `--gradle-user-home .gradle-home --no-daemon` to Gradle runs.

## Architecture & boundaries

- Layers: core `core/` (plain Kotlin, no Android or ATAK types; today `PluginLog`); edge `app/` (the ATAK
  plugin; ATAK's `main.jar` is compileOnly); edge `matrix/` (an Android library that runs in the plugin's own
  process: matrix-rust-sdk, never loaded in ATAK); composition `MatrixPlugin`, the single root in ATAK's process,
  entered only through `app/src/main/assets/plugin.xml`.
- Allowed directions: `:app` → `:core`, `:matrix` → `:core`, and `:app` → `:matrix`'s AIDL package only, over a
  binder to the other process. ATAK's side never calls into `:matrix` directly: the deny scan would follow it there.
- Contracts: the SDK's current pattern, `IPlugin` with `IHostUIService`, `Pane` and `ToolbarItem`. Never
  `AbstractPlugin`, `DropDownMapComponent` or `DropDownReceiver`: the SDK keeps them for migration only.
- Do not copy: the ATAK SDK samples (SDK licence section 6), the GPL-3.0 atak-civ examples, or XVoice build files.
- Element X is a feature target, never a source (AGPL-3.0; PLAN.md §3). Watch the app; read its source only to
  learn which SDK call backs a feature, then write ours from the SDK's docs with that file closed. Never copy,
  translate or paraphrase its code, strings, icons, Compound or Element Call. Never put Element X source in an
  agent's context while it writes code. matrix-rust-sdk and its Kotlin bindings are Apache-2.0 and fine to use.
- Tripwire: `git grep -nE '^import (androidx?|dalvik|com\.atak|com\.atakmap|gov\.tak)\.' -- core/` prints nothing.

## Crown jewels

TODO(owner): confirm with `pvarki-crown-jewels`.

- J1, ATAK's process (TAK credentials, certificates, positions): plugin code runs there. Guarded by the deny scan
  (the hard stop) and the surface lock (reviewed) of every dexed class ATAK's process can reach, review, no runtime
  dependencies outside the plugin process's allow-list, the compileOnly stdlib, `no-java-sources` and the ATAK-ships guard. CODEOWNERS, at harness adoption, owns
  `gradle/class-scan-rules.txt`, `gradle/class-surface-core.txt` and `gradle/class-surface-app.txt`.
- J2, release and signing: release builds are unsigned and TPP signs them; the debug key loads only in developer
  ATAK; the TPP zip comes from `git archive` of a tag on reviewed `main`, and `v*` tags cannot move.
- J3, the build supply chain: wrapper sha256, strict dependency verification, the takdev sha256 pin, exact
  versions, the `gradle-*` and `no-groovy-scripts` fences and actions pinned by SHA.
- JM, the Matrix session and E2EE keys: they live only in the plugin process's data dir and never cross the binder
  outwards. Guarded by the process split, CallerGate on every binder call (S3), and `TrustAnchors` (ISRG roots plus
  a deployment CA, CA certificates only).
- J4, SDK licence material: the `no-binaries` and `ci-sealed` fences and the ignored `espresso/`; every file here
  is written fresh.

## Gotchas

- The ATAK SDK may not be redistributed: never in git, CI caches, artifacts or zips.
- One build per ATAK major.minor. `atakVersion`, the catalog's `kotlinStdlib`, the ATAK-ships list in the root
  `build.gradle.kts` and takdev's version and sha256 pin in `app/build.gradle.kts` move together, from the new
  SDK's `docs/dependencies.txt` and its `atak-gradle-takdev.jar`. Re-check the first part of
  `proguard-rules.pro`, `minSdk` and the README support table against the new SDK.
- Code in ATAK's process never bundles a library ATAK ships; declare it compileOnly. `:matrix` is the one
  exception: `pluginProcessShips` in the root build lists the exact coordinates it bundles, and
  `atakProvidedPackages` the packages ATAK loads parent-first, where reachability stops. Both are owner-approved
  (PLAN.md B12); a change needs review. Every other runtime dependency of `:matrix` is a B6-style owner decision.
- takdev 3.5.3 blocks Gradle 9 and AGP 9, and the configuration cache. Gradle stays on 8.14.x patches, which run
  on JDK 17 to 24 only: JDK 25 fails with a bare version number.
- Gradle never verifies `files()`, `fileTree()` or `apply(from)`; the fences refuse them, apart from takdev's
  hash-checked jar.
- Use `object :`, never SAM lambdas, in ATAK callbacks. Never add `proguard-android-optimize.txt`.
- Never use `android.R.style.Theme_Holo` in code: it is deprecated and fails the build. Use `R.style.PluginTheme`.
- The plugin description is one line. Versions come from `gradle.properties`, never takdev's git-based ones,
  because TPP builds have no `.git`.
- takdev's lint runs in release builds only, and its repackage check never fires for this layout: only the
  rename check in the template's README catches a template name left behind.
- `:core` is bounded to the JDK 17 API, but no lint checks Android's API level there: review `:core` changes
  against the plugin's minSdk.
- Never set `takrepo.requireMavenLocal` or `requireMavenLocal`; the build refuses both.
- Debug (SDK-key) builds go on test handsets only. A signer change needs an uninstall.
- Emulators: developer ATAK crashes with "No config chosen" until an empty `/sdcard/atak/opengl.broken` exists; grant
  storage with `adb shell appops set --uid com.atakmap.app.civ MANAGE_EXTERNAL_STORAGE allow`. Ask before using a
  shared test handset: other sessions test on it.
- Dispatch the PR workflow from a branch: on `main` it fails `no-commit-to-branch`.
- A Dependabot PR needs a version-bump commit before it can merge.
- Logging is settled: logcat through JUL (`PluginLog` in `:core`), with the AUDIT level for security events.
  Never log keys, credentials, positions or message content.
- Deliberate deviations from the pvarki standards: no Dockerfile (the ATAK SDK cannot go in an image; the
  SDK-free build is pinned by the wrapper and dependency verification); and config-ci-library's `general-check`
  still runs its own actions by tag and `validate-bumpversion@main`, and its `release-notes` runs
  `docker/login-action` by tag. Those two are fixed upstream, not here.
- Commit subjects of 50 characters or fewer are checked in review; the commit-msg hook checks the type only.

## Interim Kotlin rules (until the best-practices Kotlin guide lands)

- ktlint's official style through `.editorconfig`. Android Lint and `allWarningsAsErrors` are gates, with no
  baselines.
- JUnit 4, kotlin-test and hand-written fakes; no mocking framework.
- The owner approves every dependency.
- Sources are Kotlin and build scripts `.kts` only.
- The deny scan is J1's hard stop over the entry points `gradle/class-scan-rules.txt` enumerates in the JDK,
  Android, Kotlin and ATAK: reflection, class loading, process execution, custom trust, process-wide JVM hooks,
  web content and the ATAK credential, certificate, key and token stores it names. It reads `:core`'s classes, and
  in every `:app` variant the dexed classes reachable from `plugin.xml`'s `impl` classes, the only ones ATAK's
  process instantiates (PLAN.md B12). A missing root fails the scan; the rest of the APK runs in the plugin's own
  process. `scanReach` proves the pruning on `:core`'s reach probes. It also refuses invokedynamic, which the root
  compiler flags keep Kotlin from emitting. A class rule also matches subtypes, and a method or field rule also matches a reference
  through a subtype, resolved from the scanned classes, the compile classpath and the build's JDK (the SDK-free
  `:core` scan has no android.jar; `:app` rescans `:core` with it). ATAK's `main.jar` itself is not scanned, so
  an ATAK API the rules do not name passes: review covers the rest. A rule change needs security review.
  `kotlin-forbidden-apis` is advisory early feedback on the usual spellings in source.
- The surface lock is J1's reviewed guard: `gradle/class-surface-core.txt` (`:core`, checked by the SDK-free job)
  and `gradle/class-surface-app.txt` (`:app` civRelease) list every external class, field and method the
  classes reference, without descriptors. `check` fails on an added or a stale line and prints both. Known
  ceiling: a field or method a plugin class inherits, used through a plugin-typed receiver (`this` included), has
  the plugin class as its owner and is left out of the lock; review sees only the supertype's class line.

## Related repos

- pvarki/config-ci-library: the pre-commit config, `general-check`, `tag-release` and `release-notes`.
- pvarki/markdown-pvarki-best_practises: the standards and the agent harness.
