# Security

What ODMatrix protects, how an attacker could come at it, and what stops them. Two features have write-ups of their
own: [calls](security/calls.md) and [zero-touch sign-in](security/zero-touch-sign-in.md).

## What is protected

| Asset | What                                            | Guard                                                                                                                                                                                                                                                                                                                                                                                                                            |
| ----- | ----------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| J1    | ATAK's process: the TAK key, positions, the map | The deny scan and the surface locks over every class ATAK's process loads ([AGENTS.md](../AGENTS.md)). Positions leave only under the location rules; map items enter only through the CoT filter, to ATAK's internal dispatcher; media arrives as raw pixels and read-only descriptors                                                                                                                                          |
| JM    | The Matrix session and end-to-end keys          | In the Matrix process only, in its private, no-backup storage, sealed with a key in Android Keystore. Never sent across the binder. Sign-out and ATAK's Clear Content wipe them. The call screen never holds the token                                                                                                                                                                                                           |
| J2    | Release and signing                             | Release builds are unsigned; TAK.gov's Third-Party Pipeline builds and signs them from a tagged source archive. A release stays a pre-release until `signed_build.yml` has checked each line's APK against TPP's pinned certificate, the package, the version and the line ([README](../README.md#release)). `CallerGate` pins the production ATAK signers in release builds, and the SDK's development key in debug builds only |
| J3    | The supply chain                                | Wrapper sha256, strict dependency verification, exact versions. `app/gradle.lockfile` locks what the APK ships and a daily osv-scanner run checks it; the Rust crates in `libmatrix_sdk_ffi.so` are outside that scan, so matrix-rust-sdk's advisories are watched ([README](../README.md#vulnerabilities)). The largest third-party binary is the prebuilt native Matrix SDK: pinned, with its licences checked at every update |

## Attack paths

| #   | Attack                                                                   | Mitigation                                                                                                                                                                                                                                                                                      |
| --- | ------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | A room member forges CoT to move a friendly marker or plant a fake one   | The UID rules, the type and detail allow-lists, sender attribution, and internal dispatch only; nothing lands on the map without the user's tap                                                                                                                                                 |
| 2   | A position leaks to another server, or through a photo's metadata        | Location only in encrypted rooms, to every server by default or to the servers the user lists in Settings (B21). Rechecked at each send, edits and retries included. Photos are re-encoded and videos remuxed without metadata however picked. A photo that cannot be re-encoded is refused     |
| 3   | Another app binds the exported service to read chats or send as the user | `CallerGate` admits only ATAK, by signer and UID, on every call                                                                                                                                                                                                                                 |
| 4   | Another app sends a crafted redirect to the OAuth activity               | The SDK checks the OAuth state and PKCE values; the activity takes nothing else                                                                                                                                                                                                                 |
| 5   | A hostile media file, or a parsing bug in the Rust SDK                   | Both are handled in the plugin's process. ATAK receives raw pixels, descriptors for Android's sandboxed media processes, and capped plain data                                                                                                                                                  |
| 6   | Covert recording                                                         | Voice recording runs only while the button is held in the pane, under Android's microphone indicator; calls only after the user's tap, under the camera and microphone indicators                                                                                                               |
| 7   | A flood of events                                                        | Caps on what crosses the binder, on CoT import and on live-location updates, plus Synapse's own rate limit                                                                                                                                                                                      |
| 8   | The platform's Element Call host serves hostile script                   | Element Call gets only its own capabilities, in one room, for this device, and never the token; camera and microphone only while the call screen is open; no navigation away, no file or content access; the page runs in WebView's sandboxed renderer ([security/calls.md](security/calls.md)) |
| 9   | A call joins, or turns the camera on, without the user                   | Only the user's tap starts, answers or joins a call; a ring never answers itself                                                                                                                                                                                                                |

## What ODMatrix adds to the handset

Compared with ATAK without the plugin:

- an exported, signer-gated service, and an exported OAuth redirect activity;
- two processes of the plugin's own with network access: `:matrix` and the call screen's `:call`;
- the dependencies in [decisions.md](decisions.md), B6;
- use of ATAK's microphone and camera for voice messages, photos and videos;
- positions leaving the device into Matrix, under the location rules;
- CoT entering ATAK from outside TAK Server, on the user's tap;
- a web engine in `:call`, loading Element Call from the platform;
- the plugin's own permissions for calls: camera, microphone, notifications, a full-screen ring, and a foreground
  service while a call runs;
- with zero-touch sign-in, one HTTPS call from ATAK's process with the TAK key, through ATAK's own socket factory.

## Rules that hold everywhere

- Never log keys, credentials, tokens, positions or message content. Security events go to the AUDIT log level.
- Bodies are plain text; HTML is never rendered.
- Every message from another plugin over ATAK's bus is checked before use; any app on the device can send one.
- A map link is a pointer: a uid, a type, a name and a feed, checked at both ends, with no position and no CoT
  ([security/map-links.md](security/map-links.md)).
- Debug builds carry the ATAK SDK's public development key and belong on test handsets only.

## Reporting

Report security issues privately to the maintainers, never in a public issue.
