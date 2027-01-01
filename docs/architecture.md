# Architecture

ODMatrix is an ATAK plugin that gives an ATAK user Matrix chat beside the map, on the same Matrix account they use
in Element X. This page explains where each part runs and why, and what may cross between the parts. Features are
described in [features.md](features.md), security in [security.md](security.md), and the reasons behind each choice
in [decisions.md](decisions.md).

## The platform it runs against

ODMatrix is built for the OpenDefence platform, a Kubernetes distribution that runs TAK Server and a Matrix stack
side by side for one deployment (`<domain>` below). The parts ODMatrix relies on:

- **Synapse**, the Matrix homeserver, at `synapse.<domain>`. It delegates sign-in to MAS; passwords and registration
  are off. It may federate, and its default allows every server, so ODMatrix's rules for map items and positions name
  servers (B7, B21).
- **MAS** (Matrix Authentication Service), which signs users in through Keycloak with their X.509 client
  certificate. A user's Matrix ID is `@<callsign, lowercased>:<domain>`, created at first sign-in.
- **Discovery:** `https://<domain>/.well-known/matrix/client` names the homeserver and the LiveKit call backend;
  Synapse serves its own at `synapse.<domain>`.
- **matrixrmapi**, the platform's Matrix integration service, at `matrix.<domain>/api`. It makes each deployment's
  space and standard rooms (general, helpdesk, offtopic, admin), all end-to-end encrypted.
- **LiveKit and its token service** at `matrix-rtc.<domain>`, the backend for Matrix calls.
- **Element Call**, the web app for Matrix calls, which the platform serves (see [platform.md](platform.md), P14).
- **TAK Server** at `tak.<domain>`, to which ATAK connects with the user's TAK client certificate.

Each user has two certificates with the same callsign as CN: one from the Deploy App in Android's credential store,
which the browser can present, and one in ATAK's private store, which only ATAK can use.

## Processes

ODMatrix is one APK whose code runs in three processes.

```text
 ATAK's process (ATAK's UID)                            The plugin's processes (the plugin's UID)
 +-- :app, the ATAK edge ---------------------------+    +-- :matrix, the Matrix process -----------------+
 | MatrixPlugin (composition root in ATAK)          |    | MatrixService (composition root)              |
 |   the pane: every chat screen (Android views)    |    |   CallerGate: checks every caller             |
 |   map glue: map items in and out, own position   |    |   matrix-rust-sdk (JNA + native library)      |
 |   capture: voice recording, camera, pickers      |    |   encrypted stores in the plugin's data dir   |
 |   playback and notifications                     |    |   media: decrypt, decode, scale, re-encode    |
 |   MatrixLink: the binder client ----------------+----+-> LoginActivity (OAuth redirect only)          |
 |      ^ rooms, timeline, bitmaps, files, states <+----+-- CallService: one widget driver per call      |
 | :core (plain Kotlin): rules and parsers          |    +-----------------------^------------------------+
 +--------------------------------------------------+    +-- :call, the call screen ---------------------+
                                                         | CallActivity: Element Call in a WebView       |
                                                         +-----------------------------------------------+
                                                                | HTTPS to synapse., mas., <domain>,
                                                                v call., matrix-rtc. (LiveKit)
```

**The rule:** untrusted bytes are parsed only in the plugin's own processes. ATAK's process holds the user's TAK key,
their position and the map, so code there stays small and is checked by a deny scan and a surface lock (see
[security.md](security.md)). The user-facing pieces run in ATAK's process because they need ATAK's pane, map and
permissions.

| Piece                                                   | Process         | Why                                                                                      |
| ------------------------------------------------------- | --------------- | ---------------------------------------------------------------------------------------- |
| Every chat screen                                       | ATAK (the pane) | One place beside the map                                                                 |
| Network, sync, end-to-end encryption, the Matrix SDK    | `:matrix`       | The SDK needs reflection and native code, which the deny scan refuses in ATAK's process  |
| Decrypting received media, decoding images into bitmaps | `:matrix`       | A hostile image never reaches a codec in ATAK's process; ATAK receives raw pixels        |
| Outgoing photos and videos: re-encode or remux          | `:matrix`       | Drops file metadata, including GPS; data use                                             |
| Recording voice messages                                | ATAK            | Uses ATAK's microphone permission, only while the button is held                         |
| Playing voice messages and video                        | ATAK            | Android's sandboxed media processes parse the file; ATAK gets a read-only descriptor     |
| Camera, photo and file pickers                          | ATAK            | Uses ATAK's activity and permissions                                                     |
| Notifications for messages                              | ATAK            | ATAK's style and permission                                                              |
| Calls: Element Call, camera and microphone              | `:call`         | Web content is refused in ATAK's process, and kept out of the process that holds the SDK |
| Ringing for incoming calls                              | `:matrix`       | A full-screen ring needs the plugin's own notification permissions                       |

## Modules

| Module    | What                                                                               | Runs in                      |
| --------- | ---------------------------------------------------------------------------------- | ---------------------------- |
| `:core`   | Plain Kotlin: no Android or ATAK types. Rules, parsers and checks, with unit tests | ATAK's process and `:matrix` |
| `:app`    | The ATAK plugin. ATAK's `main.jar` is compile-only                                 | ATAK's process               |
| `:matrix` | An Android library: the Matrix SDK, the service, the call screen                   | `:matrix` and `:call`        |

Allowed directions: `:app` → `:core`, `:matrix` → `:core`, and `:app` → `:matrix`'s AIDL package only, over the
binder. ATAK's side never calls into `:matrix` directly.

## The binder between ATAK and the Matrix process

`:app` binds `MatrixService` with an explicit component. `CallerGate` admits only ATAK, checked by its signing
certificate when it binds and by its UID on every call. Release builds pin the production ATAK signers; debug builds
pin the ATAK SDK's development key.

**What crosses:**

- room, timeline and member summaries, size-capped (a room's summary says whether it is encrypted and which other
  server has people in it);
- bitmaps of at most 1280 px, as raw pixels;
- file descriptors for voice messages, videos and files;
- send, react, edit, delete and room-management requests;
- CoT XML of shared map items, capped at 16 KiB;
- a map item's photos, one `sharePhoto` call each, as file descriptors that the Matrix process re-encodes;
- a map link, with `sendLinked`: its uid, type, name and feed, which the Matrix process checks again (see
  [security/map-links.md](security/map-links.md));
- the user's own position, only when the rules for location on messages allow it;
- the servers whose members may see that position (B21), one setting from ATAK;
- for the open room, whether it may carry the position and why not, which the Matrix process checks again at every
  send;
- sign-in, verification and call states;
- with zero-touch sign-in only, a session token, one way, into the Matrix process;
- PendingIntents that open the plugin's own screens (security, calls).

**Never:** TAK keys, Matrix tokens on their way out of the Matrix process, or end-to-end encryption keys.

ATAK keeps the service bound while ATAK runs; there is no push service.

## Finding the homeserver

There is no server field for the deployment's server. ODMatrix derives everything from ATAK's connection:

1. ATAK is connected to `tak.<domain>`, so the Matrix server name is `<domain>`.
2. `https://<domain>/.well-known/matrix/client` gives the homeserver. For the browser sign-in only: where `<domain>`
   answers with no Matrix discovery, as the docker-compose deployment's Deploy App page does,
   `https://synapse.<domain>/.well-known/matrix/client` does. Any other failure at `<domain>` is final. Zero-touch
   sign-in needs no tap, so it asks `<domain>` only: under a shared zone (`tak.<shared>`) `synapse.<shared>` could
   belong to someone else, and the browser sign-in at least shows that host before the user picks a certificate. One
   exception: when zero-touch cannot sign in, a check with no tap asks `<domain>` and then `synapse.<domain>` whether
   they serve Matrix discovery, so the card can offer another server before the first tap (B20). It carries no
   credential and adopts nothing; under a shared zone it shows the device's model, in the User-Agent, and its address
   to whoever holds `synapse.<shared>`.
3. Where neither serves Matrix discovery, where no `tak.<domain>` is connected, or the user chose it in Settings, the
   user types another server, asked exactly as typed (B20).

## TLS

The Matrix process trusts only the ISRG roots (Let's Encrypt), which ship in the APK; the Android system store is
refused. It can also take one deployment CA, which a deployment not on Let's Encrypt would deliver in its data
package (`odmatrix_trust_ca`, [platform.md](platform.md) P7). ATAK's side does not read that preference, so such
deployments are not supported. ATAK's own trust store is never touched. See [decisions.md](decisions.md), B13.

## Storage

The Matrix session and the SDK's stores live in the Matrix process's private, no-backup directory. The session record
and the store key are sealed with a key held in Android Keystore. Sign-out wipes them and the call screen's page data
(its storage, cookies and cache), and so does ATAK's Clear Content, with the cache, before ATAK quits. Both end a call
in progress first, so Element Call can still send its leave, then end the call screen's process, which holds that data
open. A sign-in in the phone's browser leaves that browser's cookies, which the plugin cannot reach. Files the user
opens are decrypted into the Matrix process's private cache and handed to the chosen app through a provider that is not
exported, with a grant for that file alone.

## Calls

The call screen (`CallActivity`, process `:call`) shows Element Call, served by the platform, inside a page of its
own. It binds `CallService` in the Matrix process, which is not exported. Element Call's widget messages cross that
binder as JSON, and the Matrix process answers them with the SDK's widget driver. The call screen never holds the
Matrix token. See [security/calls.md](security/calls.md).

## Other plugins in the same ATAK

ODMatrix works with ODMain, the OpenDefence Main plugin, when it is installed, over ODMain's in-ATAK API
(`contract/IN-ATAK.md` in the `atak-kotlin-opendefence-mainplugin` repository): ATAK's local broadcasts inside ATAK's
process, with tokens that prove a message came from inside that process. See [features.md](features.md), ODMain.

## Dependencies

Exact versions with dependency verification ([decisions.md](decisions.md), B6):

- `org.matrix.rustcomponents:sdk-android`: matrix-rust-sdk's Kotlin bindings with its native library, Apache-2.0;
- JNA, kotlinx-coroutines-core, `org.jetbrains:annotations`;
- kotlin-stdlib, bundled in `:matrix` only: ATAK's process uses ATAK's own copy.

The release APK carries the native library for `arm64-v8a` only.
