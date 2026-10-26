# Licensing

ODMatrix is Apache-2.0 and contains no AGPL code ([decisions.md](decisions.md), B9). Apache-2.0 has no copyleft:
running inside ATAK needs no exception, and nothing spreads to ATAK, other plugins or the platform.

## What it is built from

| Part                                                                           | Licence                               | Use                                                  |
| ------------------------------------------------------------------------------ | ------------------------------------- | ---------------------------------------------------- |
| matrix-rust-sdk, its FFI crate `matrix-sdk-ffi`, vodozemac                     | Apache-2.0                            | Used                                                 |
| `org.matrix.rustcomponents:sdk-android` (matrix-rust-components-kotlin)        | Apache-2.0                            | Used                                                 |
| JNA                                                                            | Apache-2.0 or LGPL-2.1, at our choice | Used, under Apache-2.0                               |
| kotlinx-coroutines, kotlin-stdlib, `org.jetbrains:annotations`                 | Apache-2.0                            | Used                                                 |
| Element X Android, including its `libraries/*` modules and its own SDK wrapper | AGPL-3.0                              | A feature target only, never a source                |
| Compound (`compound-android`, `compound-design-tokens`)                        | AGPL-3.0                              | Not used: no Element colours, icons or components    |
| Element Call                                                                   | AGPL-3.0                              | Never in the APK: the platform serves it, unmodified |

"The SDK" in this repository means matrix-rust-sdk and its Kotlin bindings, never anything from the
element-x-android repository.

## Element X is a feature target, never a source

Copyright covers code and assets, not ideas.

- **Allowed:** which features exist and how they behave; user flows; which Matrix events and MSCs a feature uses;
  which SDK service backs a feature; the Matrix specification; matrix-rust-sdk's own docs, examples and tests, which
  are Apache-2.0.
- **Forbidden:** copying Element X source, translating it with renamed identifiers, or closely paraphrasing it; its
  strings and translations; its icons, illustrations and Compound tokens; its screens reproduced pixel for pixel; the
  Element name and logo, apart from naming Element X in plain text.
- **Working rule:** watch Element X running; read its source only to learn which SDK call backs a feature; close that
  file, and write ODMatrix's code from the SDK's own docs. Never paste.
- **Agents follow the same rule.** Never put Element X source into an agent's context while it writes code, and never
  prompt "do it like Element X does". Models have seen Element X's code and can reproduce it, so review flags any
  block that looks lifted.

## Notices

The APK ships the third-party notices, and Settings shows them (Open-source licences). How they are made, and when to
regenerate them: [third-party-notices.md](third-party-notices.md). Every SDK update re-checks those notices and the
SDK's own licence.

## Why not AGPL-3.0

ATAK-CIV and its SDK are under the TAK Software License Agreement, not a GPL-compatible licence. An AGPL ODMatrix would
need an extra permission under AGPL §7 to run linked with ATAK, its own licence text, and DCO sign-off on
contributions. Apache-2.0 needs none of that, and lets ODMatrix share code with the other OpenDefence plugins in both
directions.
