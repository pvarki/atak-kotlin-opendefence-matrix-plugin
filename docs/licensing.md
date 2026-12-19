# Licensing

What ODMatrix is built from, and the licences of that code that it honours ([decisions.md](decisions.md), B9). ODMatrix itself is licensed under the Mozilla Public License 2.0
([LICENSE](../LICENSE)).

## What it is built from

| Part                                                                           | Licence                | Use                                                  |
| ------------------------------------------------------------------------------ | ---------------------- | ---------------------------------------------------- |
| matrix-rust-sdk, its FFI crate `matrix-sdk-ffi`, vodozemac                     | Apache-2.0             | Used                                                 |
| `org.matrix.rustcomponents:sdk-android` (matrix-rust-components-kotlin)        | Apache-2.0             | Used                                                 |
| JNA                                                                            | Apache-2.0 or LGPL-2.1 | Used, under Apache-2.0                               |
| kotlinx-coroutines, kotlin-stdlib, `org.jetbrains:annotations`                 | Apache-2.0             | Used                                                 |
| Element X Android, including its `libraries/*` modules and its own SDK wrapper | AGPL-3.0               | Not used: ODMatrix offers similar features           |
| Compound (`compound-android`, `compound-design-tokens`)                        | AGPL-3.0               | Not used: no Element colours, icons or components    |
| Element Call                                                                   | AGPL-3.0               | Never in the APK: the platform serves it, unmodified |

"The SDK" in this repository means matrix-rust-sdk and its Kotlin bindings.

## Element X

ODMatrix aims at features similar to Element X's, so that the two clients work together on one account and in one
room ([features.md](features.md)). It builds them on the SDK, from the SDK's own docs, examples and tests and the
Matrix specification.

## Notices

The APK ships the third-party notices, and Settings shows them (Open-source licences). How they are made, and when to
regenerate them: [third-party-notices.md](third-party-notices.md). Every SDK update re-checks those notices and the
SDK's own licence.
