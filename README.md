# OpenDefence Matrix plugin (ODMatrix)

An ATAK plugin, for ATAK 5.6 and 5.8, that puts Matrix chat beside the map, on the same Matrix account the user has in
Element X: rooms, direct messages, threads, voice messages, photos, files and video, polls, voice and video calls,
location on messages, map items shared through rooms, and Element X users' live locations on the map. It is built for
the OpenDefence platform, which runs TAK Server and a Matrix stack side by side, and signs in from the TAK connection
ATAK already has. It uses the ATAK SDK's current plugin pattern (`IPlugin`, `IHostUIService`, `Pane`, `ToolbarItem`).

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

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI and TPP use JDK 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0` (AGP 8.13's default). AGP installs a missing
  one from Google, as on TPP's build hosts; only Maven dependencies are hash-verified.
- The ATAK CIV SDK from TAK.gov for each ATAK line you build: 5.6.0.18 for 5.6 and 5.8.0.7 for 5.8
  ([Release](#release)). It may not be redistributed, so it is never in this repo.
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

  To build both lines from one checkout, replace `sdk.path` with `sdk.path.5.6=<5.6 SDK folder>` and
  `sdk.path.5.8=<5.8 SDK folder>`: takdev reads a plain `sdk.path` before anything else, so it would build every line
  against that SDK, and the build refuses that. Both SDKs ship the same development key.

  A build uses one SDK folder for takdev and `main.jar`, and fails unless that folder holds the line's SDK release
  (the line table in `app/build.gradle.kts`). With no `sdk.path` set, a checkout in an SDK's `samples/` folder uses
  that SDK. A checkout inside another SDK or an ATAK source tree fails, because takdev would take that `main.jar`.

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev to devkit mode, whose
  dependencies are not in this repository's verification metadata, so the build fails; and the build refuses its
  `takdev.plugin`: takdev comes from the SDK folder.

## Commands

See [AGENTS.md](AGENTS.md#commands).

## Third-party code

ODMatrix builds on the Apache-2.0 matrix-rust-sdk. No Element X, Compound or Element Call code or assets are used:
Element X is a feature target only ([docs/licensing.md](docs/licensing.md)). The APK ships the third-party notices
([docs/third-party-notices.md](docs/third-party-notices.md)).

## Release

ODMatrix ships one APK per ATAK line (major.minor), every line from `main`. TPP builds the line that `atakVersion` in
`gradle.properties` names, so CI makes one source zip per line from the same release tag, with only `atakVersion`
changed.

| Line | `atakVersion` | TPP zip                                   |
| ---- | ------------- | ----------------------------------------- |
| 5.6  | `5.6.0`       | `OpenDefenceMatrix-<version>-atak5.6.zip` |
| 5.8  | `5.8.0`       | `OpenDefenceMatrix-<version>-atak5.8.zip` |

`main` names 5.6, because Google Play ships it. A line joins `LINES` in `push_to_main.yml` only with its pins in the
line table and a reviewed sweep of its main.jar into the deny rules (AGENTS.md, Gotchas); 5.6's and 5.8's are done.

TPP fetches takdev and the SDK from artifacts.tak.gov, which is not publicly downloadable, so their hashes cannot be
recorded in advance. `gradle/verification-metadata.xml` trusts exactly those coordinates instead, takdev at its pinned
version and the SDK at the line's patch releases (`5.6.0.<n>`, as takdev picks the newest there), and the build takes
`com.atakmap` from the TAK repo only. Everything else stays hash-verified. A
new SDK release or takdev moves its trust lines with it; the `gradle-verification-strict` hook accepts no other trust.

1. Check that no heading in `gradle/class-scan-*.txt` says "security review pending": each one blocks the release
   until it names who reviewed it and when.
2. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches one TPP submission per line, `OpenDefenceMatrix-<version>-atak<line>.zip`: `git archive` of the
   tag under one root folder, `OpenDefenceMatrix/`, with `atakVersion` set to the line, without the deny scanner's
   probes (`.gitattributes`), plus `POINT_OF_CONTACT.txt` (contact@opendefence.fi). It also attaches
   `OpenDefenceMatrix-<version>-sbom.cdx.json`, a CycloneDX list of the libraries the APK ships
   (`app/gradle.lockfile`), and marks the release a pre-release: it has no signed APK yet. If the run warns that the
   version was already released, stop: the tag was not made by CI.
3. The named TAK.gov account holder downloads each zip from the `v<version>` release and submits it to the
   Third-Party Pipeline, which builds it in devkit mode (AGENTS.md, Gotchas) and signs it. TPP names the APK after
   the root folder. It returns `app-civ-release-unsigned.apk`, signed despite its name (signer
   `CN=TAK Product Center ATAK Untrusted Plugin Release, OU=Product Center, O=TAK`, certificate SHA-256
   `f24a38057275fcecf67be975ab803d12f75dc23581bef69cba9eb03a15bb8c17`), with `app-civ-release.aab` and
   `civRelease-app-mapping.txt`.
4. Attach each line's APK to the same release as `OpenDefenceMatrix-<version>-atak<line>.apk`, then run the Signed
   build workflow for the tag. `tpp-upload` (python-atak-tpp-preflight) does both from TPP's downloads, naming each
   APK from its manifest. By hand:

   ```sh
   gh release upload v<version> OpenDefenceMatrix-<version>-atak5.6.apk OpenDefenceMatrix-<version>-atak5.8.apk
   gh workflow run signed_build.yml -f tag=v<version>
   ```

   It checks each APK against the tag: TPP's certificate as its only signer, the package, the version and the ATAK
   line, and no debug build. It removes an APK that fails. Once every line's APK has passed, it attaches `SHA256SUMS`
   and makes the release a full release, the latest one unless a newer version is already out. Until then the release
   stays a pre-release, and a run that ends short of publishing makes a full release a pre-release again. Testers take
   the APKs from the latest release.

5. Optional, before submitting: on JDK 17, unpack a copy of each, add `local.properties` with that line's SDK as
   `sdk.path`, and build `./gradlew assembleCivRelease`. Check the APK: the exported components and permissions the
   manifest surface check allows (`apkanalyzer manifest print`), and only `lib/arm64-v8a`. A `kotlin` package is
   expected: `:matrix` bundles the stdlib for its own process, and ATAK's loader keeps its own copy in ATAK's process
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device.

## Vulnerabilities

`.github/workflows/vulnerabilities.yml` runs daily, on pull requests that change dependencies, and by hand. It checks
two lists against OSV's database, which it downloads whole, so no package name leaves the run:

- What the APK ships, `app/gradle.lockfile`. A known vulnerability fails the run, and GitHub mails whoever last
  changed the workflow's schedule. Update the library, or accept the advisory in `osv-scanner.toml` with an end date
  and a reason; either way it is a pull request, so a release.
- What the build runs, `gradle/verification-metadata.xml`. AGP, lint and the compilers bring their own libraries, none
  of them in the APK. Their findings are listed in the run's summary and never fail it.

The lockfile lists the JVM libraries only. The Rust crates compiled into `sdk-android`'s native library
(`libmatrix_sdk_ffi.so`, listed in [docs/third-party-notices.md](docs/third-party-notices.md)) are not in it, so OSV's
Maven data cannot see a vulnerability in one of them. Watch matrix-rust-sdk's security advisories (the
`matrix-org/matrix-rust-sdk` repository on GitHub), and move to the `sdk-android` release that fixes one.

## TPP preflight

Each pull request from a branch of this repository replays TPP's build of every ATAK line (`tpp_preflight.yml`) on a
GitHub-hosted runner (`ubuntu-24.04`), with the python-atak-tpp-preflight action. The job reads each line's ATAK SDK
from the private package `ghcr.io/pvarki/atak-civ-sdk` with its own `GITHUB_TOKEN` (`packages: read`), and the action
checks every file against the hashes it keeps. The SDK is in that package only, never in git, caches, artifacts or zips.

So everyone who can push a branch here can read the SDK through this job, and the pull request's build code runs
beside it: write access is only for people who may hold the ATAK SDK. Dependabot's pull requests are skipped, whoever
pushes to them: run the workflow by hand on that branch, after reading the change. A fork's pull request would run its
own copy of the workflow, so "Run workflows from fork pull requests" stays off (Settings, Actions, General); to replay
one, push its head to a branch here after reading it. The check is not required.

The repository needs read access to the package (the package's Manage Actions access), and the action's repository must
be accessible from here. The package, the hashes and a new SDK release are in python-atak-tpp-preflight's `docs/ci.md`.
If a build runs out of memory on the standard runner (2 vCPU, 8 GB), `runs-on` moves to a 4-core larger runner.

## Support

| ATAK        | minSdk | Verified | By  |
| ----------- | ------ | -------- | --- |
| 5.6.0 (CIV) | 28     | Not yet  | –   |
| 5.8.0 (CIV) | 28     | Not yet  | –   |

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version`. The Android
versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3 gives `506010203`, ATAK 5.8 `508010203`), so moving
to a newer ATAK always upgrades. Both lines carry the same version.

## Rulesets (set by hand in the repository settings)

- `main`: a PR with one approval and last-push approval, linear history, rebase merging only (turn off squash
  and merge commits in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.
