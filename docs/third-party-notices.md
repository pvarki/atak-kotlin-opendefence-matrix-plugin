# Third-party notices

`app/src/main/assets/third-party-notices.txt` ships in the APK and opens from Settings (Open-source licences). It
meets Apache-2.0 §4 and the notice terms of the bundled components ([licensing.md](licensing.md)). Regenerate it at every SDK bump.

## What it covers

- **The JVM libraries in the release APK**: the `civReleaseRuntimeClasspath` of `:app`. Today `sdk-android`, JNA
  (used under Apache-2.0), `kotlin-stdlib`, `kotlinx-coroutines-core` and `org.jetbrains:annotations`.
- **The Rust crates linked into `libmatrix_sdk_ffi.so`**: the dependency tree of `matrix-sdk-ffi` at the
  matrix-rust-sdk commit the `sdk-android` release names, for `aarch64-linux-android`, with the features
  matrix-rust-sdk's `xtask kotlin` builds with (`sentry,experimental-x509-identity-verification` plus the
  defaults). Normal edges only: build and dev dependencies, and proc macros with their own dependencies, run at
  compile time and are not in the library.

Generated 2026-10-16 for `sdk-android` 26.09.28, built from matrix-rust-sdk `2a3db80e99fe322b9849325a182dc8a634fb20d4`:
405 crates. No GPL, LGPL or AGPL. 17 crates are MPL-2.0 (eyeball, imbl, readlock, uniffi and others), used
unmodified; the notices say where their source is.

## How it is made

1. Find the SDK commit: the GitHub release `sdk-v<version>` of matrix-org/matrix-rust-components-kotlin links it.
2. Fetch matrix-rust-sdk at that commit, and list the shipped crates with a Rust toolchain (`cargo tree` reads
   manifests only; it runs no build scripts):

   ```sh
   cargo tree --locked -p matrix-sdk-ffi --target aarch64-linux-android \
     --features sentry,experimental-x509-identity-verification -e normal,no-proc-macro \
     --prefix none --format '{p}|{l}' | sed 's/ (\*)$//' | sort -u > tree.txt
   cargo metadata --format-version 1 --locked --filter-platform aarch64-linux-android \
     --features matrix-sdk-ffi/sentry,matrix-sdk-ffi/experimental-x509-identity-verification > metadata.json
   ```

3. For each crate, take its own licence, copyright and NOTICE files (`LICENSE*`, `COPYING*`, `COPYRIGHT*`,
   `NOTICE*`, `UNLICENSE*`) from the downloaded source. The SDK's own crates take the repository's `LICENSE`. A
   crate that ships none takes its repository's files; failing that, the SPDX standard text of its licence, with the
   authors its `Cargo.toml` names as the copyright holders.
4. Write the file:
   - Section 1: the JVM libraries.
   - Section 2: every crate, its version and licence, and the MPL-2.0 crates' source.
   - Section 3: the MIT permission notice once, after each component's copyright notice; the Apache License 2.0 once,
     after the components and copyright notices whose files carry it; every other licence text and NOTICE file
     verbatim, deduplicated.

The generator is a short script outside this repo (the repo is Kotlin only); the steps above are its whole method.
Check the result against the previous file: a new licence kind, a new MPL or copyleft crate, or a crate with no
licence text needs a look before release.
