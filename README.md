# OpenDefence Matrix plugin (ODMatrix)

An ATAK 5.6 plugin that puts Matrix chat beside the map, on the same Matrix account the user has in Element X:
rooms, direct messages, threads, voice messages, photos, files and video, polls, voice and video calls, location on
messages, map items shared through rooms, and Element X users' live locations on the map. It is built for the
OpenDefence platform, which runs TAK Server and a Matrix stack side by side, and signs in from the TAK connection ATAK
already has. It uses the ATAK SDK's current plugin pattern (`IPlugin`, `IHostUIService`, `Pane`, `ToolbarItem`).

## Documentation

| Document                                     | What                                                           |
| -------------------------------------------- | -------------------------------------------------------------- |
| [docs/features.md](docs/features.md)         | What it does, feature by feature                               |
| [docs/ux.md](docs/ux.md)                     | UX principles and screen rules                                 |
| [docs/architecture.md](docs/architecture.md) | Processes, modules, the binder, what runs where                |
| [docs/security.md](docs/security.md)         | Assets, attack paths and guards; write-ups in `docs/security/` |
| [docs/decisions.md](docs/decisions.md)       | Design decisions B1 to B19                                     |
| [docs/platform.md](docs/platform.md)         | Changes ODMatrix needs elsewhere in the stack, P1 to P14       |
| [docs/licensing.md](docs/licensing.md)       | Third-party code, its notices, and the Element X rule          |
| [docs/development.md](docs/development.md)   | Running and testing on a device                                |
| [docs/roadmap.md](docs/roadmap.md)           | Status and open work                                           |
| [AGENTS.md](AGENTS.md)                       | Commands, boundaries and rules for contributors and agents     |

## Modules

- `:core` is plain Kotlin with no SDK, so public CI can build, test and measure it.
- `:app` is the ATAK edge. It needs the ATAK SDK, which may not be redistributed.
- `:matrix` runs the Matrix SDK in the plugin's own process ([docs/architecture.md](docs/architecture.md)).
- Every module compiles at ATAK's Kotlin level (2.2). Code in ATAK's process bundles nothing ATAK ships.

## Prerequisites

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI uses Temurin 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0` (AGP 8.13's default). The build never
  downloads SDK packages.
- The ATAK CIV 5.6.0.18 SDK from TAK.gov.
- prek and bump-my-version, per user (`uv tool install prek`, `uv tool install bump-my-version`), and for the
  release checks the SDK's `cmdline-tools;latest` (apkanalyzer).
- `local.properties` (gitignored), with the SDK's own development key for debug builds:

  ```properties
  sdk.dir=<Android SDK>
  sdk.path=<ATAK SDK folder>
  takDebugKeyFile=<ATAK SDK folder>/android_keystore
  takDebugKeyFilePassword=<signingConfigs.debug in the SDK's samples/helloworld/app/build.gradle>
  takDebugKeyAlias=<the same place>
  takDebugKeyPassword=<the same place>
  ```

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev to devkit mode, whose
  dependencies are not in this repository's verification metadata, so the build fails; and its `takdev.plugin` must
  name the jar, not a folder.

## Commands

See [AGENTS.md](AGENTS.md#commands).

## Third-party code

ODMatrix builds on the Apache-2.0 matrix-rust-sdk. No Element X, Compound or Element Call code or assets are used:
Element X is a feature target only ([docs/licensing.md](docs/licensing.md)). The APK ships the third-party notices
([docs/third-party-notices.md](docs/third-party-notices.md)).

## Release

1. Merge to `main`. CI tags `v<version>`, writes the release notes and attaches `OpenDefenceMatrix-<version>.zip`,
   the TPP submission: `git archive` of the tag under one root folder, plus `POINT_OF_CONTACT.txt`
   (contact@opendefence.fi). If the run warns that the version was already released, stop: the tag was not made by
   CI.
2. The named TAK.gov account holder downloads that zip from the release and submits it to the Third-Party Pipeline,
   which builds and signs it. TPP names the APK after the root folder (`ROOT` in
   `.github/workflows/push_to_main.yml`).
3. Optional, before submitting: on JDK 17, unpack a copy, add `local.properties` and build
   `./gradlew assembleCivRelease`. Check the APK: the exported components and permissions the manifest surface check
   allows (`apkanalyzer manifest print`), and only `lib/arm64-v8a`. A `kotlin` package is expected: `:matrix` bundles
   the stdlib for its own process, and ATAK's loader keeps its own copy in ATAK's process
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device.

## Support

| ATAK        | minSdk | Verified | By  |
| ----------- | ------ | -------- | --- |
| 5.6.0 (CIV) | 28     | Not yet  | –   |

Made from the OpenDefence ATAK plugin template (`atak-kotlin-opendefence-plugin-template`). Unreleased.

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version`. The Android
versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3 gives `506010203`), so moving to a newer ATAK
always upgrades.

## Rulesets (set by hand; templates do not copy them)

- `main`: a PR with one approval and last-push approval, linear history, rebase merging only (turn off squash
  and merge commits in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`. Require code-owner review once CODEOWNERS exists.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.

## Cut on purpose, and when to add it

| Cut                                                  | Add when                                                             |
| ---------------------------------------------------- | -------------------------------------------------------------------- |
| `gradlew.bat`                                        | Never: CRLF conflicts with `forbid-crlf`; Windows works through WSL2 |
| build-logic, convention plugins                      | Four or more modules                                                 |
| detekt, Spotless, Kover, JUnit 5, MockK, Robolectric | Not in the template; a plugin adds one only with a proof it can fail |
| androidx.test, Espresso in ATAK                      | Android logic that unit tests cannot reach                           |
| Compose, more styles or widgets                      | The first custom widget, or a decision for Compose                   |
| Native code, mil or gov flavors, App Bundle files    | The first native library, a mil or gov order, AAB distribution       |
| A plugin CI job with the SDK                         | The SDK-in-CI decision; a skipped job is a check that cannot fail    |
| CI cache, SBOM, PGP verification                     | CI time hurts, or TPP or a customer asks                             |
| CODEOWNERS                                           | The pvarki agent harness's adoption; then require code-owner review  |
| A styles repository                                  | Two shipped plugins share real UI code beyond one theme              |
