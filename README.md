# OpenDefence Matrix plugin (ODMatrix)

[![Release](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/actions/workflows/push_to_main.yml/badge.svg)](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/actions/workflows/push_to_main.yml)
[![Vulnerabilities](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/actions/workflows/vulnerabilities.yml/badge.svg)](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/actions/workflows/vulnerabilities.yml)
[![Version 1.8.2+261219](https://img.shields.io/badge/version-1.8.2+261219-0969da?labelColor=24292e)](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/releases)
[![ATAK 5.6 to 5.9](https://img.shields.io/badge/ATAK-5.6%20to%205.9-5b6b2e?labelColor=24292e)](#support)
[![TAK.gov TPP signed releases](https://img.shields.io/badge/TAK.gov%20TPP-signed%20releases-2da44e?labelColor=24292e)](https://github.com/pvarki/atak-kotlin-opendefence-matrix-plugin/releases/latest)
[![Licence MPL 2.0](https://img.shields.io/badge/licence-MPL%202.0-6e7781?labelColor=24292e)](LICENSE)

An ATAK plugin, for the newest ATAK lines ([ATAK lines](#atak-lines)), that puts Matrix chat beside the map.

<img src="docs/images/odmatrix-groups.png" alt="ODMatrix under the ATAK map, listing the group rooms 97-Offtopic, 98-General and 99-Helpdesk." width="360">

### Features

The plugin aims to offer similar features as the Matrix ecosystem's flagship client, ElementX:

- rooms
- direct messages
- threads
- voice messages
- photos
- files
- polls

as well as

- video, voice and video calls if the backend server supports them.

Moreover, powered by ATAK and intended for tactical/defence use, ODMatrix offers also

- location on messages
- ATAK map items shared through rooms
- users' live locations on the map
- ATAK GeoChat replacement so that with ODMatrix, messaging in ATAK takes place through ODMatrix.

### Availability

It is primarily build to be used against the OpenDefence platform. The platform usually runs a TAK Server and a Matrix stack side by side so, that users have a client cert and user valid to both backends of Deploy App's work. So, ODMatrix automatically attempts to sign in to the deployment's Matrix server using the TAK connection ATAK already has.

While OpenDefence platform conformity is the primary target of the plugin, you can also use ODMatrix against any spec-conforming Matrix server.

### Built upon

- ATAK: ODMatrix uses TAK SDK's current plugin pattern (`IPlugin`, `IHostUIService`, `Pane`, `ToolbarItem`).
- Matrix ecosystem: The plugin is built upon the [Matrix Rust SDK](https://github.com/matrix-org/matrix-rust-sdk).

## Documentation

| Document                                     | What                                                           |
| -------------------------------------------- | -------------------------------------------------------------- |
| [docs/features.md](docs/features.md)         | What it does, feature by feature                               |
| [docs/ux.md](docs/ux.md)                     | UX principles and screen rules                                 |
| [docs/architecture.md](docs/architecture.md) | Processes, modules, the binder, what runs where                |
| [docs/security.md](docs/security.md)         | Assets, attack paths and guards; write-ups in `docs/security/` |
| [docs/decisions.md](docs/decisions.md)       | Design decisions B1 to B20                                     |
| [docs/platform.md](docs/platform.md)         | Changes ODMatrix needs elsewhere in the stack, P1 to P14       |
| [docs/licensing.md](docs/licensing.md)       | Third-party code and its notices                               |
| [docs/development.md](docs/development.md)   | Running and testing on a device                                |
| [docs/roadmap.md](docs/roadmap.md)           | Status and open work                                           |
| [AGENTS.md](AGENTS.md)                       | Commands, boundaries and rules for contributors and agents     |

## Modules

- `:core` is plain Kotlin with no SDK, so public CI can build, test and measure it.
- `:app` is the ATAK edge. It needs the ATAK SDK, which may not be redistributed.
- `:matrix` runs the Matrix SDK in the plugin's own process ([docs/architecture.md](docs/architecture.md)).
- Every module compiles at ATAK's Kotlin level (2.2). Code in ATAK's process bundles nothing ATAK ships.
- [ATAK-NOTES.md](ATAK-NOTES.md) lists what ATAK and TAK.gov's Third-Party Pipeline do that a plugin has to work
  around.

## Prerequisites

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI and TPP use JDK 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0` (AGP 8.13's default). AGP installs a missing
  one from Google, as on TPP's build hosts; only Maven dependencies are hash-verified.
- The ATAK CIV SDK from TAK.gov for each ATAK line you build: `gradle/atak-lines.txt` names the reviewed release
  ([ATAK lines](#atak-lines)). It may not be redistributed, so it is never in this repo.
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

  To build every line from one checkout, replace `sdk.path` with one `sdk.path.<line>=<that line's SDK folder>` per
  line (`sdk.path.5.7=…`): takdev reads a plain `sdk.path` before anything else, so it would build every line against
  that SDK, and the build refuses that. The SDKs ship the same development key.

  A build uses one SDK folder for takdev and `main.jar`, and fails unless that folder holds an SDK of the line.
  `gradle/atak-lines.txt` names the reviewed release: another patch release of the line builds with a warning that
  names its hashes, so check that such an SDK is TAK.gov's. With no `sdk.path` set, a checkout in an SDK's `samples/`
  folder uses that SDK. A checkout inside another SDK or an ATAK source tree fails, because takdev would take that
  `main.jar`.

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev to devkit mode, whose
  dependencies are not in this repository's verification metadata, so the build fails; and the build refuses its
  `takdev.plugin`: takdev comes from the SDK folder.

## Commands

See [AGENTS.md](AGENTS.md#commands).

## Third-party code

ODMatrix builds on the Apache-2.0 matrix-rust-sdk and offers features similar to Element X's. Element Call is never
in the APK: the platform serves it, unmodified ([docs/licensing.md](docs/licensing.md)). The APK ships the third-party notices
([docs/third-party-notices.md](docs/third-party-notices.md)).

## Licence

ODMatrix is licensed under the Mozilla Public License 2.0 ([LICENSE](LICENSE)).

## ATAK lines

ODMatrix ships one APK per ATAK line (major.minor), every line from `main`: the newest lines TAK.gov
publishes. `gradle/atak-lines.txt` is the one list of them, oldest first, with each line's SDK release and the sha256
of its `main.jar` and takdev jar. The build reads its pins from there, CI bakes one TPP zip per line in the tag's list
(`push_to_main.yml`), and `checkAtakLines`, part of `check` and the sdk-free job, fails while a line lacks its trust
lines or its sweep record, or a retired line leaves either behind. TPP builds the line that `atakVersion` in
`gradle.properties` names, so each zip differs only by `atakVersion`. `main` names 5.8, the line a checkout builds
by default. Code that only one line needs goes in `app/src/atak<major.minor>/kotlin` (AGENTS.md, Gotchas).

When TAK.gov publishes a new line, add it in one pull request, with a minor version bump. Retiring the oldest line is a
separate decision and pull request.

Add a line, with its SDK zip unpacked:

1. A row in `gradle/atak-lines.txt`: the SDK release, `sha256sum <SDK>/main.jar`, the takdev version
   (`takdevVersion` in `unzip -p <SDK>/atak-gradle-takdev.jar META-INF/MANIFEST.MF`; the samples name only `3.+`) and
   `sha256sum <SDK>/atak-gradle-takdev.jar`.
2. Its trust lines in `gradle/verification-metadata.xml`, copied from the newest line's block with the line's
   numbers: `atak-connected-test` at the SDK release, the SDK's artifacts at the line's patch releases, and takdev
   when the version is new. `checkAtakLines` names what is missing.
3. Sweep its `main.jar` into `gradle/class-scan-rules.txt` (AGENTS.md, Gotchas), and record it in that file's header:
   `# Swept: ATAK <line>, main.jar <SDK release>, security review pending.` Replace "security review pending" with
   who reviewed it and when once someone has; until then the release is blocked (step 1 of [Release](#release)).
4. `kotlinStdlib` and every compileOnly version stay at or below what the oldest line ships (its SDK's
   `docs/dependencies.txt`).
5. `sdk.path.<line>` in `local.properties`, then `./gradlew -PatakVersion=<line>.0 writeClassSurface` and review the
   diff, and the full gate on every line.
6. A row in the support table below, the ATAK badge at the top of this README, and the line in the manual's and the
   plugin's own texts where they name lines.

Retire the oldest line:

1. Its row in `gradle/atak-lines.txt`, its trust lines (`checkAtakLines` names them), its sweep record, its row in the
   support table, and the ATAK badge at the top of this README.
2. `app/src/atak<line>/kotlin`, if any, goes too, and `atakVersion` in `gradle.properties` moves if it names that
   line.
3. The deny rules and `kotlinStdlib` may follow the new oldest line; the surface lock may shrink
   (`writeClassSurface`).

## Release

TPP fetches takdev and the SDK from artifacts.tak.gov, which is not publicly downloadable, so their hashes cannot be
recorded in advance. `gradle/verification-metadata.xml` trusts exactly those coordinates instead, takdev at its pinned
version and the SDK at the line's patch releases (`5.6.0.<n>`, as takdev picks the newest there), and the build takes
`com.atakmap` from the TAK repo only. Everything else stays hash-verified. A
new SDK release or takdev moves its trust lines with it; the `gradle-verification-strict` hook accepts no other trust.

1. Check that nothing in `gradle/class-scan-*.txt` says "security review pending", neither a heading nor a line's
   sweep record: each one blocks the release until it names who reviewed it and when.
2. Before the release PR merges, run `tpp-sbom-trust` and then `tpp-check` (python-atak-tpp-preflight 0.6.0 or
   later) on this checkout, in the preflight checkout:

   ```sh
   uv run tpp-sbom-trust <this checkout>
   uv run tpp-check <this checkout>
   ```

   After the build, TPP runs a second Gradle build for the SBOM and the dependency-check report, which looks up the
   CycloneDX launcher's classpath and every dependency's POM. `tpp-sbom-trust` adds the files that
   `gradle/verification-metadata.xml` does not yet list, each with its sha256, for every line in
   `gradle/atak-lines.txt`, and checks that the step then verifies (`ATAK <line>: TPP's SBOM step verifies`).
   Without it TPP still builds and signs the APK, but its SBOM and dependency-check steps fail. Commit the metadata
   change in the release PR; `tpp-check` must then find no missing trust lines.

3. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches one TPP submission per line, `OpenDefenceMatrix-<version>-atak<line>.zip`: `git archive` of the
   tag under one root folder, `OpenDefenceMatrix/`, with `atakVersion` set to the line, without the deny scanner's
   probes (`.gitattributes`), plus `POINT_OF_CONTACT.txt` (contact@opendefence.fi) and the user manual. Before
   uploading the zips, the `tpp-manual` action from python-atak-tpp-preflight builds the PDF from each zip's own
   `docs/user_manual/` with OpenDefence's template and adds it as `app/src/main/assets/usermanual.pdf`
   (`docs/user_manual/README.md`). The release also gets the newest line's PDF as
   `OpenDefenceMatrix-<version>-usermanual.pdf`, so its manual opens without a zip; the lines share their features. It
   also attaches `OpenDefenceMatrix-<version>-sbom.cdx.json`, a CycloneDX list of the libraries the APK ships
   (`app/gradle.lockfile`), and marks the release a pre-release: it has no signed APK yet. If the run warns that the
   version was already released, stop: the tag was not made by CI.
4. The named TAK.gov account holder downloads each zip from the `v<version>` release and submits it to the
   Third-Party Pipeline as it is. Before submitting, `tpp-check` (0.5.0 or later) on the checkout lists any POM trust
   line TPP would miss and the lines its Fortify scan reports as passwords.

   TPP builds each zip in devkit mode (AGENTS.md, Gotchas) and signs it. It names the APK after the root folder. It
   returns `app-civ-release-unsigned.apk`, signed despite its name by
   `CN=TAK Product Center ATAK Untrusted Plugin Release, OU=Product Center, O=TAK` (certificate SHA-256
   `f24a38057275fcecf67be975ab803d12f75dc23581bef69cba9eb03a15bb8c17`), with `app-civ-release.aab` and
   `civRelease-app-mapping.txt`.

5. `tpp-result` (0.5.0 or later) reads TPP's downloads: each line's build, the APK's signer, Fortify's findings and
   dependency-check's CVEs. Attach each line's APK to the same release as `OpenDefenceMatrix-<version>-atak<line>.apk`,
   then run the Signed build workflow for the tag. `tpp-upload` (python-atak-tpp-preflight) does both from TPP's
   downloads, naming each APK from its manifest. The workflow accepts only that name: a TAK.gov-style name such as
   `ATAK-Plugin-<Name>-<version>-<commit>-<line>-civ-release.apk` is refused, so keep that name everywhere. By hand:

   ```sh
   gh release upload v<version> OpenDefenceMatrix-<version>-atak*.apk
   gh workflow run signed_build.yml -f tag=v<version>
   ```

   It checks each APK against the tag and removes one that fails. Once every line's APK has passed, it
   publishes the release (python-atak-tpp-preflight's `docs/ci.md`, Signed build). Testers take the APKs from
   the latest release.

6. Optional, before submitting: on JDK 17, unpack a copy of each, add `local.properties` with that line's SDK as
   `sdk.path`, and build `./gradlew assembleCivRelease`. Check the APK: the exported components and permissions the
   manifest surface check allows (`apkanalyzer manifest print`), and only `lib/arm64-v8a`. A `kotlin` package is
   expected: `:matrix` bundles the stdlib for its own process, and ATAK's loader keeps its own copy in ATAK's process
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device. TPP's signed APKs load only in Play or TAK.gov ATAK, so test a release there.

## Vulnerabilities

`vulnerabilities.yml` runs python-atak-tpp-preflight's shared scan daily, on pull requests that change dependencies, and
by hand (that repository's `docs/ci.md`). A known vulnerability in what the APK ships, `app/gradle.lockfile`, fails the
run. Update the library, or accept the advisory in `osv-scanner.toml` with an end date and a reason; either way it is a
pull request, so a release.

The lockfile lists the JVM libraries only. The Rust crates compiled into `sdk-android`'s native library
(`libmatrix_sdk_ffi.so`, listed in [docs/third-party-notices.md](docs/third-party-notices.md)) are not in it, so OSV's
Maven data cannot see a vulnerability in one of them. Watch matrix-rust-sdk's security advisories (the
`matrix-org/matrix-rust-sdk` repository on GitHub), and move to the `sdk-android` release that fixes one.

## TPP preflight

Each pull request from a branch of this repository replays TPP's build of every ATAK line (`tpp_preflight.yml`), with
python-atak-tpp-preflight's action (that repository's `docs/ci.md`). The job reads the ATAK SDKs from the organisation's
internal packages, one per line, so everyone who can push a branch here can read the SDK, as can every member of the
organisation: write access and membership are only for people who may hold it. Dependabot's pull requests are skipped:
run the workflow by hand on that branch, after reading the change. A fork's pull request would run its own copy of the
workflow, so "Run workflows from fork pull requests" stays off (Settings, Actions, General). The check is not required.

## Support

| ATAK        | minSdk | Verified | By  |
| ----------- | ------ | -------- | --- |
| 5.6.0 (CIV) | 28     | Not yet  | –   |
| 5.7.0 (CIV) | 28     | Not yet  | –   |
| 5.8.0 (CIV) | 28     | Not yet  | –   |
| 5.9.0 (CIV) | 28     | Not yet  | –   |

Origin: template v1.6.0+261213 (2f5febc)

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version`. It also moves the
version badge at the top of this README. The Android versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3
gives `506010203`, ATAK 5.8 `508010203`), so moving to a newer ATAK always upgrades. Every line carries the same
version.

## Rulesets (set by hand in the repository settings)

- `main`: a PR with one approval and last-push approval, linear history, rebase merging only (turn off squash
  and merge commits in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.

<sub>Map in the screenshot © National Land Survey of Finland (MML), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).</sub>
