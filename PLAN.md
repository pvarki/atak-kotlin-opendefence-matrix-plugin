# OpenDefence Matrix plugin (ODMatrix): plan

Plan of record. The owner took the decisions on 2026-10-15 and 2026-10-16 (§9). S11 rooms and S12 zero-touch
login are built; next S13 calls, then the S10 release. The repo is made from `atak-kotlin-opendefence-plugin-template`
(`chore/bootstrap` c11c459).
**Good UX is the top priority** (§4).

**Target platform:** `opendefence-platform`, the k8s distribution (`main` 9e17e94); docker compose is not a target.
Where the k8s repo only pins an image, the source was read at the commit the compose superproject pins
(`docker-rasenmaeher-integration` 26a7ebc). S1 confirms those points against a running cluster.

## Start here

**The goal holds. The approach needs three changes.** The goal: an ATAK user chats on the same Matrix account as
in Element X, with a good part of Element X's features. Every message shows where it came from, and map items
travel through rooms. It is buildable, and nobody has built it: we found no TAK↔Matrix bridge or plugin. The
k8s platform already has what it needs: MAS, `.well-known` discovery and a LiveKit call backend. The spike can
start now.

1. **Matrix cannot run in ATAK's process.** matrix-rust-sdk is UniFFI over JNA plus a native library, so it needs
   reflection and `System.loadLibrary`. The J1 deny scan refuses both, and rightly: the SDK parses untrusted remote
   input, and it would sit next to TAK keys and positions. It runs in the plugin APK's own process, behind a
   signer-checked binder. That is the template's documented exception, and the voice plugin's pattern.
2. **Element X features on a roadmap, written fresh.** 1.0 covers everyday tactical chat (§2 R5): the rooms the
   user already has, direct messages, text, reactions, voice messages, images, files and E2EE. Calls, voice and
   video, one-to-one and group, come in S13 (B17). Rooms in the deployment's space are made and run in ODMatrix too (S11); spaces stay in Element X.
   Element X is a feature target only. ODMatrix builds on the Apache-2.0 Matrix SDK, and no Element X code, strings
   or assets are copied into it. So it contains no AGPL code and can be Apache-2.0, like the voice plugin (§3).
3. **"Absolutely nothing" becomes one tap, plus one E2EE verification.** Zero taps comes in S12, with platform
   work (P3) and a reviewed J1 change (B15). The verification is the price of E2EE when the user also runs Element X.

| #   | Requirement                                         | Verdict                                | What changes                                                                                                                |
| --- | --------------------------------------------------- | -------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| R1  | Enrol, then "Auto import package"                   | Works as is                            | Nothing                                                                                                                     |
| R2  | The TAK update server ships ODMatrix                | Works                                  | The APK goes into the TAK image's `update/<ATAK version>/`. Android still asks once to install                              |
| R3  | Automatic login with the client certificate         | One tap now; zero taps in S12          | §2 R3, decision B3                                                                                                          |
| R4  | Same Matrix user in ODMatrix and Element X, via MAS | Yes                                    | One E2EE verification per new device                                                                                        |
| R5  | Element X features                                  | Yes, on a roadmap                      | 1.0 must-haves include voice messages, images, files and calls (S13). Rooms of the deployment's space in ODMatrix (B2, S11) |
| R6  | Location on every message                           | Yes                                    | Opt-in per room, with OPSEC rules                                                                                           |
| R7  | Send and receive CoT through Matrix                 | Yes, for items a user chooses to share | Never position tracks; inbound CoT is filtered and stays local                                                              |

## 1. What the platform does today

**Matrix, in `k8s/app-matrix`:**

- **Images:** synapse-server 1.2.0-260708, mas-server 1.0.0-260708, matrix-integration (matrixrmapi) 1.3.1-260803,
  livekit-server v1.13.3, lk-jwt-service 0.5.0.
- **Synapse** delegates login to MAS (`matrix_authentication_service.enabled`). Passwords and registration are
  off, and users cannot set their own display name. Federation is off (`SYNAPSE_FEDERATION=off` in both
  overlays). Messages are rate-limited to 0.5 per second with a burst of 30.
- **MAS** registers itself in Keycloak at first boot (`mas-entrypoint.sh`), so Keycloak is its upstream provider.
  The MAS config template lives inside the docker-mas-server image, which we have not read.
- **Discovery:** `https://<domain>/.well-known/matrix/client` points at `https://synapse.<domain>` and advertises
  the LiveKit focus at `matrix-rtc.<domain>`. So Element X calls work on this platform.
- **matrixrmapi's API** is at `matrix.<domain>/api`, behind the `mtls-chain-with-legacy` middleware.

**Identity:**

- **One callsign is the identity everywhere** (read at the compose pins).
  - Keycloak signs users in with their X.509 certificate. It maps the CN to `callsign` and checks OCSP, failing
    closed.
  - The Matrix ID is `@<callsign, lowercased>:<domain>`, created at first login.
  - Rooms: a deployment space plus general, helpdesk, offtopic and admin rooms. Every room except the space is
    end-to-end encrypted.
- **Each user has two certificates with the same CN:**
  - The Deploy App certificate sits in Android's credential store (KeyChain), where the browser can present it.
  - The TAK certificate is a separate key in ATAK's private store, whose p12 password is the callsign. The
    browser cannot see it.

**Element X** logs in only with OAuth (MAS) or a password, never legacy SSO (its `MatrixHomeServerDetails.kt`).
On this platform that means MAS.

**TAK** (`k8s/app-tak`): tak-server 5.8.69 and tak-integration (takrmapi) 1.14.3.

- The TAK image copies docker-atak-server's `update/` into its web content and serves it on 8443.
- `update/` holds three ATAK baselines: 5.6.0, 5.7.0 and 5.8.0. No plugin ships there yet.
- `TAK_defaults.pref` already carries `shouldLoad-<pkg>` lines.

**Nothing bridges the two yet.** There is no appservice, bridge or CoT↔Matrix relay.

**Open question in the voice plan:** the voice plugin plan (markdown-opendefence-pm, branch `docs/voice-plan`)
says "Matrix never runs on the device", and leaves N12 open. This plan asks to close N12 the other way (B1).

## 2. The requirements, one by one

### R1. Enrol, then auto-import: works as is

ODMatrix v1 reads nothing from the data package.

### R2. The update server ships ODMatrix: works

- Add the TPP-signed APK and a regenerated `product.infz` to docker-atak-server `update/<baseline>/`. Then bump the
  tak-server image tag in `k8s/app-tak` (P1).
- Add `shouldLoad-fi.opendefence.atak.matrix=true` to `TAK_defaults.pref`, so that ATAK loads the plugin after it
  is installed (S1 Q8).
- Android asks the user to confirm every install that ATAK starts. Only a device-owner MDM removes that prompt.
- **One build per ATAK major.minor** (template rule). The template targets 5.6, but the update server also offers
  5.7 and 5.8. Which baselines are fielded decides how many builds we keep (B11).
- **Size:** the SDK alone is about 26 MB per ABI (an estimate: the 104 MB AAR divided by its four ABIs). Ship
  arm64-v8a only (B6).

### R3. Automatic login: one tap in v1, zero later

|                  | How                                                                                                                                                                                                                                                                                                                                                                                                      | The user                                                                                        | New on the platform                                 | J1 change                                                                                                              |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- | --------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| **A** (v1)       | OAuth 2.0 through MAS in the system browser. MAS sends the browser to Keycloak X.509, which takes the Deploy App certificate from KeyChain                                                                                                                                                                                                                                                               | Taps "Sign in". May have to pick the certificate, and may get a MAS "Continue" (S1 Q2 measures) | Nothing; MAS is deployed. Maybe a config tweak (P2) | None                                                                                                                   |
| **B** (S12)      | `:app` makes one mTLS call with the TAK certificate through ATAK's own socket factory (`CertificateManager.getSockFactory`), so it never holds the key or its password. It calls a new route on `matrix.<domain>/api` (mTLS), which mints a MAS personal session for the CN, creating the MAS user and its Keycloak link if they are missing. The token crosses the binder once, into the Matrix process | Nothing                                                                                         | A route that mints credentials (P3)                 | ATAK's client key, through its socket factory: a reviewed relaxation, the first here (voice has no deny scan to relax) |
| **C** (rejected) | Hand the TAK key to the Matrix process, or put a Matrix token in the data package                                                                                                                                                                                                                                                                                                                        | –                                                                                               | –                                                   | The first moves the TAK key out of ATAK's process. The second rides a link that can be replayed for 300 s              |

- **B gives an attacker nothing new.** Whoever holds the certificate can already log in through Keycloak in a
  browser: both certificates chain to the same CA and carry the callsign as CN, and Keycloak trusts that CA.
- **B's cost is new code in two sensitive places**:
  - one HTTPS call with the user's TAK key in ATAK's process;
  - a route that mints sessions, using matrixrmapi's existing MAS admin client.
- **Personal sessions have no refresh token**, so the plugin mints a new one before expiry. It always sets
  `expires_in`, because a session without it never expires.
- **Now:** A ships; B is S12 (owner, 2026-10-16), behind B15, B16 and P3.

### R4. The same Matrix user in ODMatrix and Element X: yes, plus one verification

- A Matrix user can have many devices. Each client gets its own MAS session and its own device.
- **E2EE is the catch.** Element X makes every new session verify. A client that excludes unverified devices
  sends them no room keys. So ODMatrix verifies, as follows:
  - **ODMatrix is the user's first device:** it sets up cross-signing itself, with zero taps.
  - **Element X came first:** one emoji comparison, or the recovery key, once per install.
- Avoiding this would mean the server holding users' recovery keys, which defeats E2EE. Accept it (B4).

### R5. Element X features: a roadmap, written fresh

Most of Element X's features live in matrix-rust-sdk's high-level services, not in Element X itself: the
timeline, the room list, sync, encryption, recovery, verification, media and notifications. Element X's own Kotlin
is mostly UI over them. So the roadmap is mostly UI work in our code.

**ODMatrix makes and runs rooms in the deployment's space** (owner, 2026-10-16; S11). It shows the rooms the user is
in, joins rooms the space offers, opens direct messages, makes rooms in the space, and runs the rooms the user has the
power for: name, topic, members and roles. Spaces, and rooms outside the deployment's space, stay in Element X.

| Release        | Features                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| -------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **1.0** (must) | **Rooms:** the user's rooms and the space's joinable rooms, with unread counts and mentions, and search; making and running rooms in the deployment's space (S11). **Zero-touch login** (S12). **Threads.** **Direct messages:** start one from the people directory, or from a TAK contact on the map, matching the callsign to the Matrix ID. **Messages:** text, replies, edits, deletions, reactions, mentions, read receipts, typing. **Voice messages**, **images** and **files**, both sending and receiving. **R6:** location chips. **R7:** CoT cards. **E2EE:** setup, verification, recovery key. **Notices:** an unread badge and ATAK notifications. **Calls** (S13): voice and video, one-to-one and group, through Element Call served by the platform (B17) |
| 1.x            | Polls (S15, done). Playing received video (S16, done). Element X users' live locations on the map (S14, done). Received KML, KMZ and GPX as ATAK overlays, after confirmation (S17, done; data packages stay out, B19).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| 2.x            | Recording and sending video (S18, done)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| In Element X   | Spaces, and rooms outside the deployment's space. Account, device and security settings beyond ODMatrix's own                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |

- **Calls** (B17, S13): Element Call is the AGPL web app that Element X embeds for MatrixRTC calls on LiveKit. ODMatrix
  never bundles it: the platform serves it unmodified at `call.<domain>` (P14), and ODMatrix opens it in its own
  `:call` process. The SDK's widget driver, in the Matrix process, answers it, so the call screen never holds the
  Matrix token. J1 is unchanged: no web content in ATAK's process.
- **Direct message from the map:** a TAK contact's callsign is lowercased to `@<callsign>:<domain>`. ODMatrix
  checks that the profile exists before opening the DM. Callsigns that users have edited in ATAK fall back to a
  directory search.

### R6. Location on messages: yes, opt-in per room

- **The field:** every message ODMatrix sends carries
  `"fi.opendefence.location": {"geo_uri": "geo:<lat>,<lon>;u=<accuracy m>", "ts": <ms>}` inside the encrypted
  content. Element X ignores unknown keys (S1 Q5).
- **What people see:**
  - ODMatrix shows a chip under the message, in the reader's coordinate format. Tapping it goes there on the map as
    ATAK's own links do, to one marker named for the sender and time.
  - Element X users see one trailing line in the body, `📍 <position in the sender's ATAK coordinate format>`. It
    appears only after the sender has moved more than 100 m, or 10 minutes have passed, since their
    last visible line in that room. That way it informs without becoming noise.
- **OPSEC rules (positions are J1):**
  - Off whenever ATAK hides the user's location. GeoChat sends `CotPoint.ZERO` in that case, and ODMatrix does the
    same.
  - Only in encrypted rooms whose joined members are all on our homeserver. Federation is off today; this rule
    keeps working if it is ever turned on.
  - On or off per room, with the default set by B5.
  - Every member device stores the history indefinitely. Retention is a platform setting.

### R7. CoT through Matrix: yes for shared items, never for tracks

- **Out:** the user shares a map item to a room, from the radial menu or the pane. ODMatrix sends
  `m.room.message` with `msgtype: m.location` (the item's geo URI, and its name and type as the body), plus
  `fi.opendefence.cot` holding the CoT XML, capped at 16 KiB. Element X shows a map pin; ODMatrix places the full
  item on the map.
- **In:** CoT from rooms the user is in is filtered in `:core`. All of these must pass:
  - **Type:** on an allow-list (points, drawings, routes). Tasking, file transfer, chat, mission and package
    types are refused.
  - **UID:** refused if it names the user's own marker, a TAK contact, or an item that did not come from the same
    Matrix sender.
  - **Sender:** on our homeserver only (B7).
  - **Size and rate:** capped.
  - **Attribution:** the sender's Matrix ID goes into the item.
- **Inbound CoT goes to ATAK's internal dispatcher only.** It is never sent on to TAK Server, so Matrix cannot be
  used to launder CoT into the TAK network. Forwarding is a deliberate user action.
- **Never sent over Matrix:** position reports and SA tracks. TAK Server carries those, and Synapse's rate limit
  (0.5 messages per second) would refuse them anyway.
- **Later and cheap:** Element X users who share live location (v26.05.1 and later) appear on the ATAK map.

## 3. Licence: Apache-2.0, with no AGPL code

**ODMatrix uses only the Apache-2.0 Matrix SDK and treats Element X as a feature target.** Nothing in it is
AGPL, so it can be Apache-2.0, like the voice plugin. Apache-2.0 has no copyleft. Running inside ATAK needs no
exception, and nothing spreads to ATAK, other plugins or the platform.

| Part                                                                           | Licence (checked 2026-10-15)                | Use                                                 |
| ------------------------------------------------------------------------------ | ------------------------------------------- | --------------------------------------------------- |
| matrix-rust-sdk, its FFI crate `matrix-sdk-ffi`, vodozemac                     | Apache-2.0 (matrix-org repos, `Cargo.toml`) | Use                                                 |
| `org.matrix.rustcomponents:sdk-android` (matrix-rust-components-kotlin)        | Apache-2.0 (Maven POM and README)           | Use                                                 |
| JNA                                                                            | Apache-2.0 or LGPL-2.1, at our choice       | Use, under Apache-2.0                               |
| kotlinx-coroutines, androidx.annotation                                        | Apache-2.0                                  | Use                                                 |
| Element X Android, including its `libraries/*` modules and its own SDK wrapper | AGPL-3.0                                    | Feature target only                                 |
| Compound (`compound-android`, `compound-design-tokens`)                        | AGPL-3.0                                    | Do not use: no Element colours, icons or components |
| Element Call (`element-call-embedded`)                                         | AGPL-3.0                                    | Never in the APK: the platform serves it (P14, B17) |

"The SDK" means matrix-rust-sdk and its Kotlin bindings. It never means anything from the element-x-android
repository.

**Element X as a feature target.** Copyright covers code and assets, not ideas. This is the rule for AGENTS.md,
next to the template's existing "do not copy" list.

- **Allowed:**
  - which features exist and how they behave;
  - user flows ("what happens when");
  - which Matrix events and MSCs a feature uses;
  - which SDK service backs a feature (an SDK API name is a fact about the SDK);
  - the Matrix spec;
  - matrix-rust-sdk's own docs, examples and tests, which are Apache-2.0.
- **Forbidden:**
  - copying Element X source, translating it with renamed identifiers, or closely paraphrasing it;
  - its strings and translations;
  - its icons, illustrations and Compound tokens;
  - its screens reproduced pixel for pixel;
  - the Element name and logo, apart from the label "Open in Element X".
- **Working rule ("clean room light"):**
  1. Watch Element X running.
  2. Read its source only to learn which SDK call backs a feature.
  3. Close that file, and write our code from the SDK's own docs.

  Never paste. A strict clean room, where one person reads and writes a spec and another implements it, is only
  worth it if a dispute ever looks likely.

- **Agents follow the same rule.** Never put Element X source into an agent's context while it writes code, and
  never prompt "do it like Element X does". Models have seen Element X's AGPL code and can reproduce it, so review
  flags any block that looks lifted.

**Duties under Apache-2.0:**

- Ship our licence and the third-party notices (Apache-2.0 §4).
- The native SDK bundles many Rust crates, mostly MIT or Apache-2.0. Their notices are generated from
  matrix-rust-sdk at the pinned version (docs/third-party-notices.md). **Done 2026-10-16** for 26.09.28: 405 crates,
  no GPL, LGPL or AGPL; 17 MPL-2.0 crates, used unmodified, with their source named. The APK ships the file, and
  Settings shows it (Open-source licences).
- Every SDK bump re-checks those notices and the SDK's own licence. Released versions stay Apache-2.0, and a
  future relicence would show up at a bump.

**AGPL-3.0 stays possible** if the owner wants copyleft. It would then need an extra permission under AGPL §7, so
that it may run linked with ATAK. The reason is that ATAK-CIV and the TAK-SDK are under the TAK Software
License Agreement (SDK `license/LICENSE-atak-civ.txt`), not a GPL-compatible licence. It would also need DCO
sign-off on contributions. Apache-2.0 is simpler: there is no licence text of our own to word, and ODMatrix and
the voice plugin can share code (the binder, CallerGate) in both directions (B9).

## 4. UX: the top priority

Each principle is a review check, and every UI pull request says how it meets them.

1. **Nothing to set up.** The first open shows one "Sign in" button and then lands in the deployment's general
   room. There are no onboarding pages, no server field and no required settings.
2. **One place, beside the map.** All chat lives in one ATAK pane at side width, and maximises for images and
   files. The user leaves ATAK only to sign in (the browser) and for the Element X handoffs.
3. **Map and chat link both ways:**
   - a location chip pans the map;
   - a map item offers "Send to…";
   - a TAK contact offers "Message";
   - a received CoT card shows "On map".
4. **Familiar.** Bubbles, swipe-to-reply, long-press actions, hold-to-record with slide-to-cancel, and the
   attachment button behave as in Element X and other chat apps, so nobody needs training. ATAK's theme,
   callsigns and coordinate format are used throughout.
5. **Built for the field:**
   - one-handed use with gloves: touch targets of at least 48 dp;
   - sunlight: ATAK's dark theme and high contrast;
   - bad links: a sent message appears at once, queues while offline, and shows sending, failed and one-tap
     retry. The timeline stays readable offline.
6. **Easy on data:**
   - images are scaled down before sending, with "Send original" as an option;
   - received media downloads on tap, or automatically on Wi-Fi;
   - voice messages are Opus.
7. **Quiet, but nothing missed.** The toolbar icon carries an unread badge. ATAK notifies for direct messages and
   mentions by default; Settings offers all messages, or nothing, for this device only (UX-6). Tapping a notification
   opens the room.
8. **E2EE without nagging.** Verification is a banner, not a wall. A message waiting for keys says so in plain
   words, with no cryptography jargon.
9. **No new permission prompts.** ODMatrix uses the microphone, camera, photo and notification permissions that
   ATAK already holds (granted on the test handset).
10. **Fast:**
    - the pane opens from cache in under 300 ms;
    - a message appears in under 1 s on a good link;
    - a voice message starts recording in under 200 ms of the press.

**Checkpoints:**

- **U1, before S5:** wireframes of every pane state in `docs/ux.md`, reviewed by the owner. The states are sign-in,
  rooms, room, composer (voice and attach), image and file view, the verification banner, and offline. **Done
  2026-10-15:** UX-2 to UX-5 approved; UX-1 changed to the display names MAS gives people; UX-6 became a Settings
  choice (`docs/ux.md`).
- **U2, after S7:** a hallway test with 3–5 operators on the handset. Each operator:
  - sends a text, a photo and a voice message;
  - opens a direct message from a map contact;
  - shares a marker.

  Count the taps and the time, and fix what hurts before 1.0.

- **U3, before release:** a field test.

## 5. Architecture

```
 ATAK process (ATAK's UID)                              Plugin processes (the plugin's UID)
 +-- :app [ATAK edge; J1 rules unchanged] ---------+    +-- :matrix [Android edge; own allow-list] -----+
 | MatrixPlugin       <- composition root A        |    | MatrixService      <- composition root B      |
 |   ChatPane: every screen (Views)                |    |   CallerGate: ATAK's signer when it attaches, |
 |   MapGlue: CoT in and out, own position         |    |   its UID on every call                       |
 |   Capture: hold-to-record, camera, picker       |    |   matrix-rust-sdk (JNA, libmatrix_sdk_ffi)    |
 |   Playback, notifications (ATAK's permissions)  |    |   crypto store in the plugin's data dir       |
 |   ServiceClient (explicit component) -----------+----+-> Media: decrypt, decode, scale, re-encode    |
 |      ^  rooms, timeline, bitmaps, files, state <+----+-- LoginActivity (OAuth redirect only)         |
 | :core [pure Kotlin]: CoT filter, location rules,|    | CallService: one widget driver per call       |
 |   server-name derivation                        |    +----------------------^------------------------+
 +-------------------------------------------------+    +-- :call [own process, same APK] --------------+
                                                        | CallActivity: Element Call in a WebView,      |
                                                        |   from call.<domain>; camera and microphone   |
                                                        +-----------------------------------------------+
                                                              | HTTPS: synapse., mas., <domain>/.well-known,
                                                              v call., matrix-rtc. (LiveKit); kc.:9443 (browser)
```

**What runs where.** The rule: untrusted bytes are parsed only in the plugin process, while the user-facing pieces
use ATAK's existing permissions.

| Piece                                                               | Process                                     | Why                                                                                         |
| ------------------------------------------------------------------- | ------------------------------------------- | ------------------------------------------------------------------------------------------- |
| Every chat screen                                                   | ATAK (the pane)                             | One place, beside the map (UX 2)                                                            |
| Network, sync, E2EE, the SDK                                        | Plugin                                      | The J1 deny scan, and keys kept away from ATAK                                              |
| Decrypting received media; decoding images into size-capped bitmaps | Plugin                                      | A hostile image never reaches a codec in ATAK's process. ATAK receives raw pixels           |
| Outgoing images: scale down and re-encode                           | Plugin                                      | Data use, and re-encoding drops EXIF data, including GPS. Location goes out only through R6 |
| Recording voice messages (`MediaRecorder`, Ogg/Opus)                | ATAK                                        | Only while the button is held. Uses ATAK's microphone permission, so no new prompt          |
| Playing voice messages                                              | ATAK (`MediaPlayer` from a file descriptor) | Parsing happens in Android's sandboxed media processes, not in ATAK                         |
| Camera and picking photos or files                                  | ATAK                                        | Uses ATAK's permissions and its activity (S1 Q11)                                           |
| Notifications                                                       | ATAK                                        | ATAK's style, and ATAK's permission                                                         |
| Calls: Element Call, camera and microphone (S13)                    | Plugin, its own `:call` process             | J1 refuses web content in ATAK; the web engine stays out of the SDK's process               |
| Ringing for a call (S13)                                            | Plugin (`:matrix`)                          | A full-screen ring needs the plugin's own notification permissions                          |

- **Modules:**
  - `:core`: pure Kotlin, runs in ATAK's process.
  - `:app`: the ATAK edge.
  - `:matrix`: an Android library that runs in its own process. Its call screen runs in a third process, `:call`
    (S13).

  `:app` may use only `:matrix`'s AIDL package, enforced by a fence as in voice.

- **Scans:**
  - The deny scan and the surface lock cover `:core` and `:app`.
  - `:matrix` gets its own owner-approved allow-list (template AGENTS.md).
  - `:matrix`'s own classes pass the deny scan too. Only the call screen's classes may use `android/webkit/`, listed
    in `gradle/class-scan-exceptions-matrix.txt` (B17).
  - The ATAK-ships guard exempts `:matrix` only, so that it can bundle its own kotlin-stdlib, coroutines and JNA.
- **Homeserver discovery** needs no new platform work:
  1. ATAK's connected TAK server `tak.<domain>` gives the server name `<domain>`.
  2. Then `https://<domain>/.well-known/matrix/client` gives the homeserver.
  3. With several TAK servers, ask the user.
- **The pane** shows message bodies as plain text, with mentions and links styled by our own code. J1 refuses
  `Html.fromHtml`, and `formatted_body` is ignored.
- **What crosses the binder:**
  - room and timeline summaries, size-capped;
  - bitmaps of at most 1280 px, as raw pixels;
  - file descriptors for voice messages and files;
  - send, react, edit and delete requests;
  - CoT XML, capped;
  - the user's own position, only when R6 allows it;
  - the login and verification state;
  - in S12 only, the minted token, one way into the plugin;
  - in S13, whether a room has a call, and a PendingIntent that opens the call screen.

  **Never:** TAK keys, Matrix tokens on their way out of the plugin, or E2EE keys.

- **Calls** (S13): the call screen binds a service of the Matrix process that is not exported, so only the plugin's
  own UID reaches it. Element Call's widget messages cross that binder as JSON; the token never does.
- **Lifetime:** ATAK keeps the service bound while ATAK runs, so v1 has no push.
- **Dependencies (B6), exact versions with verification metadata:**
  - `org.matrix.rustcomponents:sdk-android`: Apache-2.0, a prebuilt native AAR from Maven Central.
  - JNA 5.18.1, kotlinx-coroutines-core, androidx.annotation.
  - kotlin-stdlib, bundled in `:matrix` only.
  - S13 adds none: the call screen uses the system WebView and the framework's own APIs (S13a Q15).

## 6. Security

| Jewel    | What                                | Guard                                                                                                                                                                                                                                                                    |
| -------- | ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| J1       | ATAK's process: TAK keys, positions | The template's rules, unchanged. New flows: the user's own position goes out under the R6 rules; CoT comes in through the R7 filter, internal dispatch only; raw bitmaps and file descriptors from the plugin. In S12, one reviewed mTLS call with ATAK's socket factory |
| JM (new) | The Matrix session and E2EE keys    | Kept in the plugin's data dir. The crypto store is encrypted with a key held in Android Keystore. Never sent across the binder. Logout wipes them. Revoking a user in Deploy App deactivates the account. The call screen never holds the token (S13)                    |
| J2       | Release and signing                 | Unchanged: TPP signs. CallerGate pins the production ATAK signers in release builds, and the SDK signer in debug builds only                                                                                                                                             |
| J3       | Supply chain                        | The largest third-party binary in the stack: Element's prebuilt native SDK. Exact pin with sha256, an SBOM from TPP, and an update within days of an SDK security release                                                                                                |

Attack paths:

| #   | Attack                                                                    | Mitigation                                                                                                                                                                                                                                                                                                                                                                                                                |
| --- | ------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | A room member forges CoT to move a friendly marker or plant a fake one    | UID rules, the type allow-list, sender attribution, internal dispatch only                                                                                                                                                                                                                                                                                                                                                |
| 2   | A position leaks to another server, or through a photo's EXIF data        | R6's encrypted, same-homeserver-only rule; federation is off; outgoing images are re-encoded                                                                                                                                                                                                                                                                                                                              |
| 3   | Another app binds the exported service to read chats or send as the user  | CallerGate (signer and UID), as voice does                                                                                                                                                                                                                                                                                                                                                                                |
| 4   | Another app sends a crafted redirect to the OAuth activity                | The SDK checks the OAuth state and PKCE values; the activity takes nothing else                                                                                                                                                                                                                                                                                                                                           |
| 5   | A hostile media file, or a parsing bug in the Rust SDK                    | Both are handled in the plugin process. ATAK receives raw pixels, audio for the system's sandboxed media processes, and capped plain data                                                                                                                                                                                                                                                                                 |
| 6   | Covert recording                                                          | Recording runs only while the record button is held in the pane, and Android's microphone indicator shows it                                                                                                                                                                                                                                                                                                              |
| 7   | A flood of events                                                         | Rate caps on the binder and on CoT import, plus Synapse's own rate limit                                                                                                                                                                                                                                                                                                                                                  |
| 8   | `call.<domain>` serves hostile script (a compromised platform web server) | The widget driver grants only Element Call's capabilities, in that room, for this device; no token. The camera and microphone work only while the call screen is open, under Android's indicators. Navigation stays on that origin; no file or content access. The page runs in WebView's sandboxed renderer. Limit: `:call` shares the plugin's UID, so a renderer that escapes its sandbox reaches the Matrix store too |
| 9   | A call joins, or turns the camera on, without the user                    | Only the user's tap starts, answers or joins a call. A ring never answers itself                                                                                                                                                                                                                                                                                                                                          |

**Crown-jewel check** (`pvarki-crown-jewels`, 2026-10-16; the report stays out of this repo): ODMatrix's own
guards held (the binder gate, sealed storage, logs, rendering). Fixed after it, with the owner's agreement: CoT details
on an allow-list (a shared card could make a fake TAK contact), new rooms for their creator alone and the deployment
space found by its maker (B14), opened files kept out of shared storage, no message text in notifications, and the
sign-in redirect and link hardened. The platform findings are P8, P10 to P13, and the template's P9; issue drafts wait
offline.

**Security delta:**

- an exported service, and an exported OAuth redirect activity;
- a new process with INTERNET;
- the new dependencies (B6);
- ATAK's microphone and camera are used for voice messages and photos;
- positions leave the device into Matrix (opt-in);
- CoT enters ATAK from outside TAK Server;
- S13: a web engine in a third process, loading Element Call from the platform; the plugin's own camera,
  microphone, full-screen ring and foreground-service permissions.

## 7. Changes outside this repo

| #   | Repo                                                                     | Change                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | Needed by                                                                                                                                                        |
| --- | ------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| P1  | docker-atak-server, opendefence-platform `k8s/app-tak`, python-tak-rmapi | Add the APK and `product.infz` under `update/<baseline>/` and bump the image tag. Add the `shouldLoad` line to `TAK_defaults.pref`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | S10                                                                                                                                                              |
| P2  | docker-mas-server                                                        | S1 Q2 showed both screens: force the upstream localpart to `preferred_username` so that first login skips "Create account", and allow ODMatrix as a native client (dynamic registration or a static client). For S12: link a user P3 made to its Keycloak account at its first browser sign-in (MAS's `on_conflict`; Q14)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | S3, S12                                                                                                                                                          |
| P3  | python-matrix-rmapi                                                      | `POST /api/v1/clients/session` behind `mtls-strict` and `callsign-validity`. It takes the CN from the verified client certificate, re-checking the forwarded leaf as mumblermapi's `/voice/token` does, and refuses product and service CNs. It finds or creates the MAS user `<callsign, lowercased>` and mints a personal session for it: scope `urn:matrix:client:api:*` plus the device the client names, never `urn:synapse:admin:*` (so not `create_bot_token`), expiring per B16. Rate-limited; logs the callsign and device, never the token                                                                                                                                                                                                                                                                                                                                                                                                                                    | S12: built locally, `feat/client-session`                                                                                                                        |
| P4  | markdown-opendefence-pm                                                  | Close voice plan N12 and §2.6 with B1 (decided 2026-10-15)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | Now                                                                                                                                                              |
| P5  | opendefence-platform `k8s/app-matrix` (Synapse, MAS)                     | Optional: enable MSC4108 QR login (whole-quail reports `org.matrix.msc4108: false`), so that Element X on another device can sign ODMatrix in and verify it with one scan                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | 1.x                                                                                                                                                              |
| P6  | opendefence-platform keycloak config                                     | Turn off the X.509 authenticator's confirmation page (`x509-cert-auth.confirmation-page-disallowed`) for the browser flow, so a certificate sign-in needs no extra "Continue"                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           | S3                                                                                                                                                               |
| P7  | python-tak-rmapi                                                         | For deployments not on Let's Encrypt: add the deployment CA, as PEM, to the data package's `TAK_defaults.pref` under `odmatrix_trust_ca` (B13)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | S3                                                                                                                                                               |
| P8  | python-tak-rmapi                                                         | Before S12, since a stolen TAK p12 will then reach Matrix too. (a) The `client-zip` and `ephemeral` routes build the package for whatever user the body names, behind `MTLSHeader` only, and `tak.<host>/api` reaches them with any user's certificate (read 2026-10-16, python-tak-rmapi 0c6d049): anyone enrolled who knows a user's UUID and callsign gets that user's p12. Both also go unchecked into file paths. Require `comes_from_rm`, and validate both. The ephemeral URL, a bearer link, is logged at info. (b) The ephemeral link: check the GCM tag (`decryptor`), compare the HMAC with `hmac.compare_digest`, and allow one use                                                                                                                                                                                                                                                                                                                                         | S12                                                                                                                                                              |
| P9  | atak-kotlin-opendefence-plugin-template                                  | Deny, as class rules, the ATAK APIs that carry the user's TAK key: `CertificateManager$ExtendedSSLSocketFactory`, `TakHttpClient`, `IHttpClientBuilder`, `UriFactory.open`. A method rule on `getSockFactory` alone is bypassable. Add a per-class exception to the scanner, so S12's relaxation (B15) opens one reviewed class, not all of `:app`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | S12 Built locally: template `feat/scan-exceptions`, ODMatrix `main`                                                                                              |
| P10 | python-matrix-rmapi, opendefence-platform `k8s/app-matrix`               | Accept calls only from Traefik and rasenmaeher: a Linkerd policy on the API port, `MTLS_REQUIRE_L5D`, and libpvarki 2.4 or later, as mumblermapi does. Today any pod in the cluster can claim another identity (crown jewels, 2026-10-16)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | Now; S12 Built locally: platform `feat/matrix-client-session`, matrixrmapi `a36446e`                                                                             |
| P11 | opendefence-platform `k8s/app-matrix`                                    | Split `matrix-secrets`: Synapse gets only its own secret, not MAS's admin credential                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    | Now                                                                                                                                                              |
| P12 | opendefence-platform (logging), python-tak-rmapi                         | Keep bearer links and user ids out of logs (takrmapi and Traefik access logs); authentication and a network policy on Loki; Grafana behind mTLS                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | Now; S12                                                                                                                                                         |
| P13 | python-matrix-rmapi                                                      | Members can relink or blank any room in the deployment's space (`m.space.child` at 0): add user rooms through the bot instead, and sweep the space's rooms on demotion                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | 1.x                                                                                                                                                              |
| P14 | opendefence-platform `k8s/element-call`                                  | Serve Element Call's web app, unmodified (AGPL-3.0), pinned by digest. The platform already runs Element Call's backend at `matrix-rtc.<domain>` (LiveKit and lk-jwt-service); Element X embeds the web app, ODMatrix cannot (B9). Static files and a `config.json` naming the homeserver and LiveKit; a CSP that allows its two inline scripts by hash and `'wasm-unsafe-eval'`, connects only to the deployment's Matrix and LiveKit hosts, and admits only the call screen's page as a frame ancestor. **Open: the host.** `call.<domain>` (as built) needs a DNS record on every deployment, which is provisioned outside the platform repo; until it exists the public certificate cannot be re-issued (a Certificate of its own would keep `public-tls` out of that failure path, but the platform's AGENTS.md wants one public Certificate). The root of `matrix-rtc.<domain>`, beside `/livekit/*`, needs no DNS or certificate change; ODMatrix's default address would follow | **Roadmap** (owner, 2026-10-17): not deployed. Built locally on platform `feat/element-call` (`5a3a3a1`, `f0bf5e0`), never pushed; `task kustomize:build` passes |

**Seen on the way, outside this plan's scope:**

- The ephemeral auto-import link (python-tak-rmapi `api/tak_missionpackage.py`, 1.14.3 and 1d93fe5) is decrypted with
  `.encryptor()`, so the GCM tag is never checked; the HMAC is compared with `!=`; the link can be replayed for 300 s.
  The HMAC still protects integrity. S12 makes it P8.
- In the deployment's space, `m.space.child` is at power level 0 so that users can add rooms (matrixrmapi
  `startup.py`). The same level lets any member remove the standard rooms from the space; matrixrmapi links them again
  when it restarts. Worth a platform ticket.

## 8. Delivery

**Test handset:** a Samsung Galaxy A35 (SM-A356B) running Android 16 on arm64, with ATAK 5.6.0.18 (the SDK
developer build) and Element X 26.09.4. The template and voice plugins are also installed. Debug builds go on test
handsets only (template rule).

- **S1. Spike** on branch `spike/matrix-process`: a 2-week timebox, never merged, on the test handset against a
  platform deployment the handset is enrolled in. Exit: the answers are written into this plan, followed by go or
  no-go.
  - Q1. ATAK loads a plugin whose dex contains JNA and the SDK. The `:matrix` service, in its own process, loads
    `libmatrix_sdk_ffi.so` and syncs. The `:app` deny scan proves that nothing JNA-related reaches ATAK's
    process.
  - Q2. Login A on the handset: system browser, then MAS, then Keycloak X.509 with the KeyChain certificate, then
    back to the plugin. Count the taps. Does MAS show "Create account" or a consent screen?
  - Q3. E2EE in both orders, ODMatrix first and Element X first. Both decrypt `#<deployment>-general`. Count
    the taps.
  - Q4. Eight hours of sync with ATAK in the background: battery, data use, and whether the process survives.
  - Q5. Element X shows a text message carrying our extra key without artefacts, shows `m.location` plus our key as
    a pin, and hides unknown event types.
  - Q6. A TPP smoke submission of the spike APK builds and signs.
  - Q7. The arm64-only release APK size.
  - Q8. Does `shouldLoad-<pkg>` load a newly installed plugin without a tap?
  - Q9. A raw bitmap of 1280 px crosses the binder within one frame, without errors from transactions that are too
    large. If not, use shared memory. **Yes** (S6).
  - Q10. Hold-to-record with `MediaRecorder` (Ogg/Opus) from the pane, using ATAK's permission, and Element X plays
    the voice message. **Yes** (S7).
  - Q11. Camera and photo or file picking from the pane: through ATAK's activity-result hook, or ATAK's own file
    browser. **The hook** (S6).
- **S1 results so far** (2026-10-15, branch `spike/matrix-process`, on the `odmatrix` emulator: API 34 arm64, developer
  ATAK 5.6.0.18, against whole-quail):
  - **Q1, yes.** ATAK loads the plugin with JNA and the SDK in its dex. The service runs as its own process,
    `fi.opendefence.atak.matrix:matrix`, under the plugin's UID (ATAK's is different). It loads the native SDK and
    discovers `https://synapse.whole-quail.solution.dev.pvarki.fi/`, with OAuth (MAS) and native sliding sync. In
    ATAK's process, `kotlin.Unit` comes from ATAK's own class loader, so the stdlib bundled for the Matrix process is
    shadowed there. The same build loaded on the A35 handset.
  - **The deny scan, as expected, refuses the APK:** 107 of 7,373 dexed classes hold forbidden references, all of them
    reflection and invokedynamic. They come from kotlin-stdlib (60), JNA (28), coroutines (17) and the SDK (1), plus
    the spike's own class-loader log line in `MatrixPlugin`, which shows the scan still catches plugin code (B12).
  - **The ATAK-ships guard** needs the exact coordinates the Matrix process bundles: kotlin-stdlib (and its `-common`,
    `-jdk7` and `-jdk8` parts), `org.jetbrains:annotations`, and kotlinx-coroutines with its BOM. androidx.annotation is
    excluded, which keeps AndroidX out of the APK (B6, B12).
  - **TLS:** the SDK's default TLS verifier, rustls-platform-verifier, fails with "Expect rustls-platform-verifier to be
    initialized". It needs a JNI init (`org.matrix.rustsdk.Android.init`) and a Kotlin part
    (`org.rustls.platformverifier`) that is not on Maven Central. Pinning ISRG Root X1 with
    `disableBuiltInRootCertificates()` and `addRootCertificates()` avoids it and works (B13).
  - **Q7:** 25.1 MB for the arm64 R8 release build (28.3 MB debug), with the native libraries unstripped (no NDK
    on the build host). A locally signed release build loads in ATAK on the emulator.
  - **Q8, in part:** a newly installed plugin gets ATAK's one-tap "Load plugin?" prompt. Whether `shouldLoad-<pkg>`
    skips it is still open.
  - **Q2, yes, in 5 taps on first sign-in** (emulator user `ODMXEMU1`, enrolled through the Deploy App UI with
    an `addcode` first-admin code, certificate in KeyChain). The taps:
    1. tap the pane;
    2. pick the certificate in Chrome (`kc.<domain>:9443`);
    3. "Continue" on Keycloak's X.509 confirmation;
    4. "Create Account" in MAS, first time only: `@odmxemu1:<domain>` is enforced from the callsign;
    5. "Continue" on MAS's consent.

    MAS accepted dynamic registration with `client_uri` `https://opendefence.fi/` and redirect
    `fi.opendefence.atak.matrix:/callback`. The redirect lands in `LoginActivity` in the Matrix process, which
    finishes the login, starts sync and brings ATAK back. Rooms appear at once: 98-General, the whole-quail space,
    99-Helpdesk and 97-Offtopic. With P2 and P6, the taps drop to 2: the pane, and the certificate.

  - **Login options found in the SDK:** browser OAuth (`urlForOauth`, then `loginWithOauthCallback`), and MSC4108 QR
    login (`newLoginWithQrCodeHandler().generate()`). With QR login, Element X on another device scans ODMatrix's code,
    which signs in and verifies E2EE in one step. It cannot work on a single phone, and it needs P5.
  - **Emulator gotcha:** ATAK crashes with "No config chosen" on every emulator GPU mode until an empty
    `/sdcard/atak/opengl.broken` exists, which `mdmtest` already had. Grant all-files access with
    `appops set --uid com.atakmap.app.civ MANAGE_EXTERNAL_STORAGE allow`.
- **S2.** `chore/bootstrap`, **done** (2026-10-15):
  - the template imported and renamed;
  - the §3 rule in AGENTS.md; the LICENSE file is held back for now (owner, 2026-10-16);
  - the deny scan judging only what ATAK's process reaches, with `scanReach` proving it (B12);
  - the `:matrix` module, its exact-coordinate exception, keep rules, own deny scan and surface lock, and
    `TrustAnchors` (B13);
  - fresh verification metadata, with the new SDK and JNA hashes checked against Maven Central's sha1.
- **U1.** Wireframes (§4).
- **S3.** `feat/login`: the service, CallerGate, login A, and homeserver discovery. **Done on the emulator**
  (2026-10-15):
  - **R1:** the Deploy App's "Auto import package" connected ATAK to `tak.<domain>:8089`.
  - **Sign-in:** ODMatrix derived the server from that connection and signed in. A second sign-in takes 2 taps
    ("Sign in", then MAS's "Continue"), because MAS remembers the browser session.
  - **Restore:** after the Matrix process was killed, ATAK rebound it and the session came back from the sealed
    record with no sign-in.
  - **What is on disk:** `session.sealed` and `store-key.sealed` hold no plaintext. The SDK's SQLite stores encrypt
    their values: no room names or key material are readable. Only the SDK's lock names, which contain the Matrix
    ID, are plain, and they sit in the plugin's private, no-backup directory.
  - **Token refresh:** MAS's access token expired after 5 minutes; the SDK refreshed it, and the session delegate
    resealed the new session (`session.sealed` rewritten at 11:11:53, 5 minutes after sign-in).
  - **minSdk is 28**, for CallerGate's `hasSigningCertificate`. Release builds refuse every caller until the production
    ATAK signer is pinned.
- **S4.** `feat/e2ee`: cross-signing setup, emoji verification, and recovery-key entry. **Done on the emulator** (2026-10-15), with
  Element X 26.09.4 on the same emulator and the same account:
  - **First device:** ODMatrix set up the user's identity itself (`autoEnableCrossSigning`). The pane then showed one
    line, "Save a recovery key", and the security screen created and showed it once.
  - **Element X came second** and asked to confirm its identity. ODMatrix's pane showed "Another of your devices asks to
    verify". Accept, the same seven emojis on both apps, "They match" on both: Element X said "Device verified" and
    ODMatrix "This device is verified".
  - **Bug found and fixed:** both sides started the emoji exchange, and Element X failed the verification. Now only the
    requester starts it.
  - **The security screen** runs in the Matrix process, is not exported, and is opened only through a PendingIntent.
    FLAG_SECURE blanks it in screenshots and in recent apps. ATAK sees only states, never a key.
  - **SDK logs:** the SDK's defaults are verbose (OAuth at TRACE) and cannot be lowered. S5 found that they print
    access and refresh tokens to logcat, so no build starts SDK logging now, and the deny scan refuses `initPlatform`.
  - **ODMatrix second:** after sign-out and sign-in, as a new device, the pane showed "Verify this device".
    - "Use my recovery key" unlocked it and restored the key backup.
    - "Verify with another device" made Element X show "Verification requested" from "OpenDefence Matrix". Both apps
      showed the same seven emojis, and both reported verified.
  - **Element X quirk:** a request that arrives while Element X is still on its first-run screens is never shown; asking
    again works. ODMatrix's screen offers Cancel, so the user can ask again.
  - **Polish for S5:** Element X names the device "OpenDefence Matrix on Unknown device". MAS derives the device part
    from the User-Agent, so send one with the handset model.
- **S5.** `feat/chat-pane`: rooms, direct messages (including from a map contact), and every message action. Also
  the unread badge and notifications. **Mostly done on the emulator** (2026-10-15). A second account, ODMXEMU2, was
  enrolled through Deploy App and signed in to Element X on the same emulator, to send from the other side:
  - **Chats:** the user's rooms and direct messages, newest first, with the latest message, unread counts and mentions
    (badge in amber). Mentions read as "@ODMXEMU1 whole-quail", not as a link. People show by their MAS display name
    (UX-1).
  - **Joining:** rooms of the user's space that they may join show under "More rooms in whole-quail" with Join. Tested
    with a room "ODMatrix join test" that ODMXEMU2 created in the whole-quail space; it is still there.
  - **Direct messages:** New message searches the server's user directory and opens the existing direct chat, or
    makes an encrypted one. An invite from Element X shows as "Invites you"; opening it joins.
  - **A room:** text, replies with a quote, edits ("edited"), deletion with a second tap to confirm, four quick
    reactions, copy, typing, "Read by" on the newest own message, day dividers, and older messages on scroll. Send
    works from the keyboard's Send key too. Element X shows ODMatrix's read receipts.
  - **Settings:** account, the UX-6 notification choice, message security, sign out.
  - **Notifications** name the chat and how much is new, never the message: ATAK shows them on a locked screen.
    They go through ATAK's NotificationUtil, follow the UX-6 choice, open the chat when tapped, clear
    when the chat is read anywhere, and stay quiet for the chat open in the pane. The unread count shows on the
    toolbar icon (NavButtonManager).
  - **Offline:** with the network off, Chats shows "Offline. Messages send when you reconnect." A message written
    then shows "Sending…" and goes by itself when the network returns: the sync service runs in offline mode, and on
    reconnecting the plugin turns the SDK's send queues back on, as the SDK asks. Tested with airplane mode.
  - **Tapping a message** opens its options: reply, react, copy, edit and delete as fits, Retry for one the server
    refused ("Not sent. Tap to retry"), Show on map, and Info: who sent it, when, whether it was edited, the
    sender's trust in words, and who has read it and when. Redrawn after owner review as the wireframe's card over
    the room: the message named at the top, round reaction chips with a close chip, one action a row (scrolling in a
    short pane), Delete last in red, and the rest of the room dimmed with the message ringed.
  - **Swipe to reply** (2026-10-16; §4, 4): a message dragged right follows the finger, and let go past 72 dp it
    becomes the reply target, as the card's Reply does. Scrolling, taps and long presses are unchanged.
  - **Search** (UX-7, owner, 2026-10-15): Channels filters the chat list and the joinable rooms by name; People asks
    the server's directory; Contents asks the SDK's search index, which the Matrix process keeps encrypted with the
    store key. The index covers messages decrypted since it began; the SDK's history backfill is off, to save data.
  - **The pane** takes 65% of the screen upright (owner, 2026-10-15). On its side (ATAK's Orientation tool, as ATAK
    forces portrait by default), ATAK puts it beside the map at half the width; the room, the card and search work
    there too.
  - **Positions (R6)** came forward from S8 (owner, 2026-10-15). A pin by the composer turns them on or off per
    room, and shows when R6 does not allow one. Tested: a chip under a sent message, the tap going to the map, no
    chip with the pin off, and Element X showing the `📍` line. An edit keeps both the chip and the line.
  - **Not yet:** the User-Agent check (sent from now on; MAS shows it on the next sign-in).
  - **From the map:** a TAK contact's radial menu has a Message button, which opens the direct chat with
    `@<callsign>:<server>` in the pane. A contact who has never signed in to Matrix gets a short notice and no room.
    Tested with two local test contacts sent to the emulator's own ATAK as CoT. The button goes in through ATAK's
    `MapMenuReceiver.registerMapMenuHandler`, unregistered on stop: ATAK keeps a handler across a plugin reload
    unless it is removed.
    - **The earlier crashes were ours.** In Kotlin, `apply { widgetIcon = icon }` bound `icon` to the button's own
      (null) legacy icon, not the plugin's. With the owner's approval, ATAK 5.6's menu code was read locally to find
      it (nothing of it is in this repo). A radial button also takes its size, place and weight from its menu file,
      so ours copies a neighbour's, or it draws on top of another button.
  - **Matrix instead of GeoChat** (owner, 2026-10-15). While signed in, each other TAK contact whose callsign names
    a Matrix account gets a Matrix contact connector that outranks GeoChat's, so tapping them in ATAK's contacts
    opens their direct chat in the pane. A default the user picks for a contact in ATAK still wins, and a contact
    with no Matrix account opens GeoChat as before. The connectors come off on sign-out. The earlier connector
    crashes did not recur. Tested with ODMXEMU2 and NOACCOUNT1.
  - **The toolbar:** the plugin's button takes GeoChat's place in every toolbar loadout while the plugin runs. Only
    in memory: the saved loadouts keep GeoChat, so it is back when the plugin stops or is removed (seen on a reload).
  - **Dev loop:** reinstalling the APK makes ATAK ask "Load plugin"; OK reloads it in place. A force-stop instead makes
    ATAK skip plugins on the next start, so quit ATAK through its own Quit.
- **S6.** `feat/images-files`: send and receive images and files. **Done on the emulator** (2026-10-15):
  - **Attach:** "+" by the composer offers Camera, Photo and File, as drawn (docs/ux.md, Attach). They run from
    ATAK's activity through AndroidX's activity-result registry, which ATAK's activity has and `main.jar` exposes: the
    system photo picker, the document picker and the camera app, with no new permission prompt (S1 Q11). A camera
    photo goes through ATAK's file provider into `atak/odmatrix/` and is deleted once sent or dropped. A pick waits
    above the composer, and the composer's text goes with it as its caption.
  - **Photos go out re-encoded** in the Matrix process. `ImageDecoder` reads the size first and refuses more than 50
    megapixels, turns the photo upright, and scales it to 1600 px on the long side; it goes as JPEG (PNG when
    transparent) with a 320 px thumbnail. Holding Send sends the original size, up to 4096 px, still re-encoded, so no
    photo ever carries its file's metadata. Tested with a 3000×1687 JPEG carrying GPS: Element X received 1600×900,
    182 KB, with no Exif block. A file picked as a file goes as it is.
  - **Positions (R6)** go with photos and files too, through the SDK's extra content; the Element X line goes in the
    caption.
  - **Received photos** show as thumbnails in the room, Element X's encrypted ones included. A tap opens the photo
    at full height (UX-2) with sender, room, time, Reply and caption; drag, double tap to fit, and pinch to zoom
    (pinch cannot be sent through adb; U2 tries it on the handset). ATAK gets only raw pixels, at most 1280 px: Q9,
    yes, through `Bitmap`'s own parcel, with no binder errors.
  - **Received files** open on tap: the Matrix process decrypts the file into its own private cache, and the app the
    user picks reads it through a provider that is not exported, with a grant for that file alone (since the
    crown-jewel check; before, a copy stayed in `atak/odmatrix/`). Never offered to ATAK itself, whose importer comes
    in 1.x behind a confirmation (§2 R5). Camera photos wait in `atak/odmatrix/` until sent or dropped; the folder has
    `.nomedia` and is swept at start.
  - **Lint** refuses `android.media.ExifInterface` (known bugs), and AndroidX's would be a new dependency;
    `ImageDecoder` (API 28, the Matrix process's minSdk) applies the orientation itself.
  - **Replies** (2026-10-16): a photo or a file sent while replying answers that message, in a room or a thread, as
    text does; the bar above the composer shows both. Element X shows them as replies.
  - **Not yet:** downloads "automatically on Wi-Fi" (§4, 6): thumbnails always load, full photos and files on tap;
    the server's upload limit, which a fixed 100 MB cap stands in for.
- **S7.** `feat/voice-messages`: recording and playback. **Done on the emulator** (2026-10-15):
  - **Recording (UX-4):** the send button is the microphone while there is nothing to send. Pressing it starts
    recording at once, with ATAK's microphone permission (no prompt; Android's indicator shows); the field shows a red
    dot, the time and "slide left to cancel". Letting go sends; sliding 100 dp left drops it; a tap under 0.7 s says
    how to record. `MediaRecorder` writes Ogg/Opus (AAC on Android 9, which has no Opus encoder) to ATAK's private
    cache, deleted once its descriptor is handed over. Loudness is sampled every 100 ms for Element X's waveform.
  - **Sending:** the Matrix process sends it as a voice message (`AttachmentKind.Voice`) with its length, waveform and
    R6 position (no text line: a voice message has no caption). Element X plays it as a voice message.
  - **Playback:** a play button, a progress line and the length; one message plays at a time. The Matrix process
    decrypts and hands over a descriptor; `MediaPlayer` parses it in Android's media service. Element X's voice
    messages play too. Lengths show as Element X shows them.
  - **Q10, yes.**
  - **Replies** (2026-10-16): a voice message recorded while replying answers that message; Element X shows it so.
  - **Not yet:** a drawn waveform in ODMatrix's own rows.
- **S7b.** `feat/threads`: threads (owner, 2026-10-15, after voice messages): a message's thread opens from it, and
  the room shows a thread's reply count. Brought forward from 1.x (§2 R5). **Done on the emulator** (2026-10-15):
  - The room hides what is said in threads (the SDK's live timeline with threaded events hidden); a thread's first
    message shows "N replies in thread", which opens it.
  - "Reply in thread" in a message's card opens its thread in the same pane: "Thread · room" in the title, the first
    message and the replies, and a "Reply in thread" field. Back returns to the room.
  - Text, photos, files and voice messages sent there go into the thread (`m.thread`, answering the newest message as
    Element X does, or the one being replied to). Element X shows them as a thread.
  - **Not yet:** a list of the room's threads (the SDK's thread list service); thread notifications apart from the
    room's.
- **U2.** The hallway test (§4).
- **S8.** `feat/location`: R6, done in S5.
- **S9.** `feat/cot`: R7. **Done on the emulator** (2026-10-15):
  - **Out:** a map item's radial menu has "Send to Matrix" (points, routes, drawings; never the user's own marker, a
    TAK contact, or a machine-placed marker). The user picks a chat; ATAK's `CotEventFactory` makes the CoT, and the
    Matrix process sends an `m.location` pin at the item's position with the CoT beside it (`fi.opendefence.cot`, at
    most 16 KiB). Element X shows a map pin; ODMatrix a "Map item" card.
  - **In:** a card's "On map" puts the item on the map on the user's tap (the cautious reading of R7: nothing lands on
    the map unasked). ATAK's own CoT parser reads it (no XML parser of ours; no document types or entities pass), and
    `CotRules` in `:core` decides: the type allow-list, no tracks, our homeserver only (B7), the UID never the user's
    own marker, a TAK contact, or an item another source placed, and 20 a minute per sender. It then goes to ATAK's
    internal dispatcher only, never to TAK Server, with "Shared by <name> (<Matrix id>) over Matrix" at the head of
    its remarks. The user's own shares show "Show on map".
  - **Tested:** sharing to a chat; Element X's pin; refusal of a UID another source placed; and, with a throwaway
    local build that treated an own share as someone else's (not committed), the import itself with its remarks.
    Element X's Forward drops the CoT, so the import from a second account waits for a second ODMatrix (U2).
  - **Not yet:** the sender's ownership of an item is kept in memory only, so after ATAK restarts only a fresh UID can
    come in; Element X users' live locations on the map (1.x).
- **S11.** `feat/rooms`: make rooms in the deployment's space and run them (owner, 2026-10-16). **Done**:
  - **What the platform allows** (matrixrmapi 1.3.1, read 2026-10-16):
    - The space (`#<deployment>-space`) is invite-only, and any member may add a room to it: `m.space.child` is at
      power level 0 there.
    - In the standard rooms (general, helpdesk, offtopic), anyone in the space may join. Renaming, the topic, invites,
      removals and bans need level 50: Deploy App admins have 100 there, matrixrmapi's bot 200, everyone else 0. The
      admin room is invite-only.
    - The user who makes a room has 100 in it, and nobody else has any power there unless given it.
    - Synapse does not encrypt a new room unless the client asks.
  - **New room:** New message's list starts with "New room": a name, an optional topic, Create. The room:
    - is encrypted, as the standard rooms are (R6 needs it);
    - lets anyone in the space join, and so shows under "More rooms in <space>" for the rest;
    - shows members the history from when they joined, as the standard rooms do;
    - has its creator as its only admin (B14, changed after the crown-jewel check); call events stay at 0, as
      matrixrmapi sets them, so Element X calls work;
    - goes into the deployment's space, the one the platform's bot made, as its child, with the space as its parent.
      "More rooms" lists only that space's rooms.
  - **Room info:** tapping the room's title, or its info button, opens the name, the topic, and the members with
    their roles. It offers what the user may do there, read from the room's power levels:
    - rename the room and set its topic;
    - invite people (the People search);
    - remove a member, or ban one, which also stops them joining again; both confirm with a second tap, as Delete
      does;
    - make a member a moderator (50) or an admin (100), or take it back, up to the user's own level;
    - remove the room from the space, for its admins only;
    - leave it; a room left can be joined again from "More rooms".

    The server enforces the levels; the pane only hides what it would refuse.

  - **Not in S11:** making or changing spaces, invite-only rooms, room pictures. Matrix cannot delete a room: its
    admins remove it from the space and leave.
  - **Done on the emulator** (2026-10-16), as ODMXEMU1, a Deploy App admin, with ODMXEMU2 in Element X:
    - "New room in whole-quail" made "S11 Patrol B": encrypted, open to the space, in it. Element X lists it in
      whole-quail as open to space members. The SDK's space helper reads both rooms' state from its cache, which a
      room made a moment ago lacks, so ODMatrix sends `m.space.child` and `m.space.parent` itself, as matrixrmapi does.
    - Room info: rename (the room's title follows), topic, invite (ODMXEMU2 accepted in Element X), remove from the
      space, and leave. In 98-General an admin sees every action; in a room where the user has no power, only Leave.
    - ATAK's pane does not resize for the keyboard, so Create sits in the header and every screen change closes the
      keyboard.
    - History shows from when a member joined, as in the standard rooms: an invitee does not see what was said before
      they joined.
    - Roles, remove and ban, once new rooms stopped copying the space's admins: ODMXEMU2 made moderator, removed,
      invited again and banned; the server then refused to invite them.
    - **For review:** an admin may also remove a standard room from the space (confirmed first); matrixrmapi links it
      again when it restarts.
- **S12.** `feat/auto-login`: zero-touch login (R3 B; owner, 2026-10-16). **Built locally** (2026-10-16), with its
  security write-up in docs/security/zero-touch-sign-in.md: A+ (the browser sign-in starts by itself) is in use now; B
  (no tap) waits for the owner's review (B15, B16), the platform fixes (P8, P10) and a P3 release, and falls back to
  A+ until then. The plan as written:
  - **The trigger:** ATAK connects to `tak.<domain>`, which is what the Deploy App's "Auto import package" leads to
    (R1). If ODMatrix is not signed in, it signs in with no tap. The same check runs when the plugin starts with ATAK
    already connected. Nothing is read from the package itself.
  - **How:**
    1. The Matrix process makes a device ID, or keeps the one it has, and gives it to ATAK's side.
    2. `:app` calls P3 at `https://matrix.<domain>/api/v1/clients/session` over mTLS with the TAK certificate. It uses
       ATAK's own socket factory for the connected server (`CertificateManager.getSockFactory`), so the plugin never
       holds the key or its password. The host is derived from the connected server, never from input.
    3. P3 answers with a MAS personal session for the certificate's CN: the user, the device, an access token, its
       expiry.
    4. The token crosses the binder once, into the Matrix process. It restores the session (`restoreSession`, with no
       refresh token) and seals it as today.
    5. Before the expiry, or when the server refuses the token, the Matrix process asks ATAK's side for a new one,
       for the same device.
  - **E2EE is unchanged:** a first device sets up cross-signing with no tap; after Element X, one verification (B4).
  - **The "Sign in" button (A) stays** for when P3 is missing or refuses: the compose stack (it has no MAS), a TAK
    certificate issued before the platform recorded serials (2026-07-16; `callsign-validity` refuses it), or no TAK
    connection.
  - **What an attacker gains:** nothing new from the certificate (§2 R3). What is new: a route that mints sessions,
    and ATAK-process code that makes one HTTPS call with the user's TAK key. Both stay narrow: one host, one route, a
    session for the client API and one device, never Synapse admin.
  - **S12a, a spike first**, on the emulator against whole-quail, with P3 on an unpushed matrixrmapi branch:
    - Q12. Does MAS accept a new personal session for the same device, so the E2EE device survives a renewal?
    - Q13. The factory from `getSockFactory` is not a `javax.net.ssl.SSLSocketFactory`: does a wrapper work with
      `HttpsURLConnection` against `matrix.<domain>`, using the overload that keeps the hostname check and ATAK's
      public CAs (`false`)? **Yes** (2026-10-16): `TakKeySockets` gave mutual TLS through Traefik's mtls-strict to the
      deployed matrixrmapi, which answered 404 as it has no P3 yet; ODMatrix then fell back to the browser.
    - Q14. When a user P3 made later signs in to Element X through Keycloak, does MAS link them to the same account
      (P2)?
- **S13.** `feat/calls`: voice and video calls, one-to-one and group (owner, 2026-10-16; B17). **Built locally**
  (2026-10-16), `79616a0` to `880203a` on `main`, with its security write-up in docs/security/calls.md. It waits for
  the owner's review (B17) and P14, which is on the roadmap (owner, 2026-10-17); until P14 runs, the call screen says calls are not available and closes. The
  plan, as built:
  - **The engine:** Element Call, served by the platform at `call.<domain>` (P14), is the same app Element X embeds,
    so calls work with Element X users from the start. The Matrix process builds the call with the SDK's widget API
    (`newVirtualElementCallWidget`, `generateWebviewUrl`, `makeWidgetDriver`) and grants it only
    `getElementCallRequiredPermissions` for that room and device. Rooms are encrypted, so calls use per-participant
    keys.
  - **The call screen:** `CallActivity` in a third process, `:call`. It is not exported, and opens through a
    PendingIntent the Matrix process hands ATAK's side, as `SecurityActivity` does. It shows the page full screen and
    asks for the camera and microphone at the first call. Home or Back shrinks it to picture-in-picture over the
    map. An ongoing-call notification (a foreground service for the microphone, and the camera in video) brings it
    back or hangs up.
  - **The page:** the call screen's own page (`https://odmatrix.invalid`, a name that never resolves) holds Element
    Call from `https://call.<domain>/room` in a sandboxed iframe, as a Matrix client hosts any widget, and relays its
    widget messages to the Matrix process. Navigation elsewhere is refused, file and content access are off, media
    permission requests from any other origin are refused, and Safe Browsing (lookups to Google) and WebView metrics
    are off.
  - **Ringing:** a direct-message call rings the other person (Element Call's `m.rtc.notification`). The Matrix
    process sees it in the room list (`CallRing` in `:core`) and shows a call notification with Answer and Decline
    (`declineCall`), and on a locked phone the ring screen. Group calls notify only, and their rooms show Join.
  - **The pane (UX-10):** a Call button in the room header; Voice or Video in a direct message; Join while a room has
    a call (`hasActiveRoomCall`, `activeRoomCallParticipants`); a call mark in Chats.
  - **Permissions:** `CAMERA`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `POST_NOTIFICATIONS`,
    `USE_FULL_SCREEN_INTENT`, `FOREGROUND_SERVICE` with `_MICROPHONE` and `_CAMERA`; `BLUETOOTH_CONNECT` only if Q19
    needs it.
  - **Before P14 runs on a deployment:** debug builds may load the upstream release from the developer's machine
    over `adb reverse` (`http://localhost`, a secure context), set in `local.properties`. Release builds know only
    `https://call.<domain>`.
  - **The write-up** docs/security/calls.md comes with the build, for the owner's review.
  - **S13a, a spike first**, on the emulator against whole-quail, with Element X as the other side:
    - Q15. Does a bridge of the framework's own APIs carry the widget API from the page's first message? **Not when
      loaded as the page itself**: a listener injected once the page has loaded misses Element Call's first messages.
      **Yes** with Element Call in an iframe of the call screen's own page, which listens before it loads. B18 is not
      needed.
    - Q16. A direct-message call and a group call with Element X, end-to-end encrypted, with audio and video both
      ways. **Yes, with two people:** ODMatrix's video call joined by Element X; Element X's voice call joined from
      ODMatrix's Join bar; a room call through Element Call's lobby. Per-participant keys each time. Three or more:
      not yet, for want of a third test account.
    - Q17. Does the Matrix process see an incoming ring while ATAK runs, soon enough to ring? Does Element X see a
      decline? **Yes, and yes** ("Call declined"). On Android 14 and later the ring screen on a locked phone needs the
      user's grant of full-screen notifications; without it the ring is a call notification with sound.
    - Q18. Does the call carry on in picture-in-picture while the user works the map? **Yes, with a foreground
      service.** Without one, Android froze `:call` within a minute and the call dropped.
    - Q19. Earpiece, speaker and Bluetooth: does WebView's own audio route do, or does ODMatrix need Element Call's
      `controlledAudioDevices` and its own switch? **Answered on the A35** (Android 16, 2026-10-17: Ben3 called the
      emulator, call volume 1/15): Android went into communication mode and WebView played the call on the
      **loudspeaker**, with no way to change it: WebView has no `setSinkId`, so Element Call offers no output choice.
      Fine for a hands-free, radio-like call; holding the phone to the ear needs ODMatrix's own Earpiece/Speaker switch
      (`AudioManager.setCommunicationDevice` in `:call`), a follow-up. Bluetooth was not tested: the A35 has no paired
      device. On the way: the A35's ring, Answer, notification grant and end of call all worked.
  - **Follow-ups, done** (2026-10-17): call notices in the room's timeline (`46f8b10`); calls that cannot ring are
    offered Allow once in Chats and always in Settings, with the full-screen grant on Android 14 (`c71cb16`).
- **S14.** `feat/live-locations`: Element X users' live locations on ATAK's map (§2 R5, 1.x; R7's "later and
  cheap"). **Done on the emulator** (2026-10-17; `c42956a`, `9203760`, `dc01e5d`): ODMXEMU2 shared a live location
  from Element X in a test room; ODMatrix showed it as a marker labelled with their name, not among ATAK's contacts,
  and removed it when the share stopped. The plan, as built:
  - **In:** MSC3489 live location shares in the rooms the user is in, through the SDK's per-room
    `liveLocationsObserver`. One marker per person: their newest location across rooms.
  - **Rules, in `:core`, as R7's for inbound CoT:**
    - the sender is on our homeserver (B7), and is not the user;
    - the share is live: started, not past its timeout, and its last location at most 10 minutes old;
    - the location is a valid geo URI;
    - a person who is already a TAK contact is left out, since TAK Server tracks them;
    - at most 100 markers, and one update per person every 5 seconds across the binder.
  - **The marker:**
    - its UID is derived from the Matrix ID under an `odmatrix-live.` prefix, so it can never name a TAK contact or the
      user's own marker;
    - a friendly ground point with no contact detail, so ATAK neither lists it as a contact nor offers GeoChat;
    - labelled with the display name, with remarks naming the Matrix ID;
    - stale at the share's end or 10 minutes after its last location, and removed when the share stops, the room is
      left or the user signs out.
  - **Internal dispatch only,** as R7: never sent to TAK Server.
  - **Out (the user's own live location to Element X users)** is not in this slice: TAK Server already carries it to
    TAK users, and R6 covers messages.
- **S15.** `feat/polls`: polls, as Element X makes them (§2 R5, 1.x). **Done on the emulator** (2026-10-17;
  `64c71e6`, `0ec05c7`, `110af8d`): ODMatrix read and voted in a poll Element X made, Element X counted the vote, and
  ODMatrix showed the final result once Element X ended it; ODMatrix made and ended a poll of its own. The plan, as
  built:
  - **Read:** a poll is a message (MSC3381 through the SDK's `MsgLikeKind.Poll`). The pane shows the question, each
    answer with its votes as a bar and a count, the user's own choice marked, and the total. An undisclosed poll shows
    no counts until it ends, as Element X does. An ended poll shows its final result.
  - **Vote:** tapping an answer votes (`sendPollResponse`); tapping another changes the vote, and a poll that allows
    several choices toggles them up to its limit. An ended poll takes no votes.
  - **Make:** Attach offers Poll: a question, two to twenty answers, and whether results show before the end
    (`createPoll`, one choice each, as Element X makes them).
  - **End:** its maker ends a poll from its message actions (`endPoll`), confirmed first.
  - **Limits:** the question and each answer at most 340 characters, as Element X; untrusted text, shown plain.
  - **Location (R6):** a poll carries no position; the R6 rules are for messages.
- **S16.** `feat/video`: playing received video (§2 R5, 1.x). **Done on the emulator** (2026-10-17; `34c41b8`,
  `98cc793`): a video ODMXEMU2 sent from Element X showed its thumbnail, length and caption, and played at full
  height with sound at media usage; closing stopped it. The plan, as built:
  - **In the room:** a video message shows the thumbnail its sender attached, decoded in the Matrix process like a
    photo's, with its length; never a frame of the video itself.
  - **Playing:** a tap fetches the video on demand (as files are) and plays it in the pane at full height, as photos
    show (UX-2): who sent it, where and when, Reply, play and pause, and a seek bar.
  - **Where it is parsed:** the Matrix process decrypts it into its cache and hands ATAK a read-only descriptor, as for
    voice messages (§5). Android's sandboxed media processes parse and decode it; ATAK's process only shows the frames
    on a surface. Nothing new reaches J1.
  - **Sound:** the media stream at the phone's media volume; it stops when the screen closes or the pane hides.
  - **Recording and sending video** stays 2.x.
- **S17.** `feat/overlays`: opening received KML, KMZ and GPX in ATAK (§2 R5, 1.x; B19: overlays only). **Done on
  the emulator** (2026-10-17; `5548680`, `ff11ca3`, `5940dc5`, `a1c743d`): a KML ODMXEMU2 sent from Element X was
  confirmed and drawn on the map with its places and route; a KML with a network link was refused, offering another app
  only. ATAK 5.6 deprecated the old overlay importers (`Import*Sort`, removed in 5.8): ODMatrix uses their replacements,
  `ImportKMLResolver`, `ImportGPXResolver` and `ImportKMZResolver`, wired by `ImportExportMapComponent.initImportResolver`
  as ATAK wires its own. The plan, as built:
  - **Which files:** a file message named `.kml`, `.kmz` or `.gpx`. Data packages stay out of ATAK: ATAK's generic
    importer also takes preferences (TAK server connections), certificates, APKs and update-server product lists,
    and a data package can carry any of them.
  - **Checked in the Matrix process, in `:core`** (`Overlays`), before ATAK sees a byte:
    - at most 10 MB; a KMZ at most 100 entries and 20 MB unpacked;
    - a KML or GPX file whose root is `kml` or `gpx`, with no DOCTYPE or entity declarations;
    - a KML with no network links, and no `href`, `styleUrl`, `targetHref` or `schemaUrl` that names a scheme, an
      absolute path or `..`: ATAK fetches nothing because of it;
    - a KMZ holding only KML and PNG, JPEG or GIF images under safe names, with at least one KML, each KML held to
      the rules above. It is repacked from what was checked, so ATAK reads exactly that.
  - **Confirmed by the user per file:** what it is, from whom, how many places, and that it becomes an overlay on this
    map only. A refused file says why, and can still open in another app (S6).
  - **Imported through ATAK's own overlay resolvers only** (`ImportKMLResolver`, `ImportKMZResolver`, `ImportGPXResolver`), never
    the generic importer or a watched folder. Nothing is sent on to TAK Server.
  - **The deny scan** gains ATAK's importers of settings, certificates, apps and packages, and the mission package
    API, so no ODMatrix class can reach them.
  - **What stays:** ATAK's own parsers read the overlay in ATAK's process (J1). ODMatrix adds a delivery path for
    ATAK's existing parsers; it does not parse anything new there.
- **S18.** `feat/send-video`: recording and sending video (§2 R5, 2.x). **Done on the emulator** (2026-10-17;
  `ac3a37f`, `a006180`, `96d7969`): a video carrying a location and a title in its metadata, sent from Gallery, reached
  Element X without either (checked with ffprobe), playing with sound. The plan, as built:
  - **Attach:** Video records with the camera app into ATAK's folder (as Camera does for photos, deleted once sent or
    dropped); Gallery, which was Photo, picks photos and videos.
  - **No location leaves in the file:** phone videos carry where they were recorded in their metadata. The Matrix
    process remuxes the picked video (`MediaExtractor` to `MediaMuxer`): one video track and at most one audio track
    are copied into a new MP4 or WebM, and every piece of metadata is dropped. Nothing is re-encoded. A video that
    cannot be remuxed is refused, never sent as it is. Location goes out only through R6, as for photos.
  - **The thumbnail:** a frame of the remuxed video, decoded in the Matrix process, scaled to the thumbnail edge.
  - **Limits:** the server's upload limit and ODMatrix's 100 MB, whichever is smaller. A file or video that is too
    large, or a video that cannot be remuxed, now says so in the room; until now an attachment over the limit was
    dropped without a word.
- **S19.** `feat/odmain-send-to`: Send to Matrix behind ODMain's Send to… (owner, 2026-10-18: "We want odmatrix send
  to selection menu appear just as it appears now, but be behind odmain's send to"). ODMatrix becomes a provider of
  ODMain's in-ATAK API, version 1 (ODMain's `contract/IN-ATAK.md`), agreed with ODMain's agent. Nothing crosses to
  the Matrix process: it all runs in ATAK's process, over AtakBroadcast. **Built; ODMatrix's half tested on the
  emulator** (2026-10-18; `3efaf22`, `ff54b4b`, `39c3014`, `01b7122`, `b7abd15`, `5d62800`; checked against ODMain's
  contract `4bd84cd`): with no ODMain to answer its PING, the radial button stayed and opened the room picker; a tap
  250 ms after it opened did nothing, and one after 1.5 s sent to the test room. Joint test with ODMain's `feat/radial-sendto` (contract `e6f0613`) on the emulator, 2026-10-18:
  a point, a drawing and a route went through Send to… › To Element to the test room. Routes had never sent: ATAK
  gives a route's CoT the point 0,0, so a route now goes at its centre (`e162c81`). An imported overlay's features
  (`u-d-feature`, with a `spatialdb::` uid of 73 characters) are not in Send to…, and keep ODMatrix's button.
  - **ODMain present:** ODMatrix PINGs it at start and at sign-in, with a fresh token as `id`, and takes ODMain's
    `nonce` only from the reply to its latest PING. A DISCOVER is only a cue to PING again. While ODMain answers,
    ODMatrix adds no radial button of its own to an item Send to… lists: a uid ODMain can carry, and a point, drawing,
    range and bearing line or route. Every other item it shares keeps the button.
  - **The offer, while signed in:** topic `element`, "Chat…" (fi "Keskustelu…"; "To Element" until the owner's
    rename, 2026-10-22, `4c80196`; ODMain shows "Chat… · ODMatrix"), `where=send` (a row in ODMain's
    Send to…), `any=1` (points, drawings and routes), and a new `key` at each start. Sign-out and stop WITHDRAW it.
  - **A hand-off** with ODMatrix's own provider and key: ODMatrix finds the live item by uid and re-checks its own
    rule (never the user's own marker, a TAK contact or a track). It replies `refused` when the rule fails, or else
    opens the same room picker as today, which replies `open`, then `sent` or `cancel`. A second hand-off closes
    the open picker (`cancel`) and opens a new one. The picker takes no tap for its first 500 ms, so the second tap
    of a double tap never picks a room.
  - **ODMain absent** (no reply within 500 ms): the radial button stays as it is today.
  - **Validated in `:core`** (`OdMain`, with tests): tokens, PING replies and hand-offs. Only the listed extras are
    read, with `getStringExtra`, and tokens are never logged.
- **S20.** `feat/thumb-bar`: Chat on ODMain's thumb bar (owner, 2026-10-21, through ODMain's agent: a bottom bar of
  icons with text under them, Friendly, Observations, Inbox, Chat). ODMain's contract section "The thumb bar"
  (`4c19225`), additive to version 1, with the same transport and trust as S19. **Done on the emulator** (2026-10-22;
  `d3c2f88`, `b4dd782`; with ODMain `146cebb`): Chat showed on the bar with ODMatrix's toolbar picture and the unread
  count; a message from Element X in the test room took the badge from 1 to 2, and reading it in ODMatrix back to 1;
  a tap opened the pane; a stopped ODMatrix took Chat off the bar, and loading it again brought it back. Sign-out
  runs the same withdrawal and was not tried, so as not to make ODMXEMU1 a new Matrix device.
  - **The button:** while signed in, ODMatrix offers "Chat" (fi "Keskustelu") with its own toolbar item's identifier
    as the icon: ODMain draws the picture ATAK already holds, and takes no image or resource from ODMatrix. Offered on
    each DISCOVER and after each reply to its PING, at once; withdrawn at sign-out and stop. The toolbar item stays.
  - **The badge:** the unread count the toolbar icon shows, at most 99, sent after each offer when it is not 0 and on
    each change, at most once a second. A count is all that leaves ODMatrix: no room, sender or text.
  - **A tap** with ODMatrix's own provider and key opens the chat list in the pane. It carries nothing of the map.
- **S21.** `feat/chats-header`: more room for the rooms (owner, 2026-10-25). **Done on the emulator** (2026-10-25;
  `a7487d1`, `dcde9cf`): in portrait and landscape, the header's Chat and Call opened New message and Call someone;
  Call someone's pick opened the direct chat with Voice or Video (cancelled); the chats sorted by name; Recent on the
  Channels search reordered them and was remembered; in landscape the pill pointed to the unread chat below, and its
  tap scrolled there, after which the pill pointed up.
  - **The header:** the full-width New message bar at the bottom goes. The header gets a Chat button, which opens
    New message as before (a new room, or a direct chat with someone), and beside it a Call button: pick a person,
    and their direct chat opens and offers Voice or Video, as its own Call button does. Without Element Call on the
    deployment (P14), the call screen says so and closes, as today.
  - **The order:** chats by name, alphabetically, as the user's language sorts them, by default. The Channels search
    offers the order, A–Z or Recent (the server's order, by latest activity), remembered on this device. The rooms
    the space offers to join stay by name.
  - **Unread out of view:** while a chat with unread messages or an invite is scrolled out of view, a pill at the top
    or bottom edge of the list says so; a tap scrolls to the nearest one.
  - **In `:core`** (`ChatOrder`, with tests): the order by name and where the nearest unread chat out of view lies.
- **S10.** `chore/release` 1.0.0, after S11, S12 and S13: U3, TPP, the update server (P1), and the third-party notices,
  generated from matrix-rust-sdk's `Cargo.lock` at the pinned version (Apache-2.0 §4). The notices are done (§3).
- **Then 1.x and 2.x**, one slice per feature (§2 R5).

## 9. Decisions

B1, B2 and B11 to B13 were answered by the owner on 2026-10-15. B3 to B10 were accepted as recommended with the
owner's "Go!" the same day. On 2026-10-16 the owner changed B2 and B3, and B14 after the crown-jewel check. B15 and
B16 go ahead (owner, 2026-10-16). The same day the owner brought calls into 1.0 (B2, B10) and chose their engine
(B17), which waits for review of docs/security/calls.md; B18 was not needed.

| #   | Decision                                                                                                                                                                                            | Taken                                                                                                                                                                                                                                                                                                                                                          | Blocks |
| --- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------ |
| B1  | Matrix runs on the device, in the plugin's own process. This closes voice N12 the other way                                                                                                         | Yes (owner)                                                                                                                                                                                                                                                                                                                                                    | S1     |
| B2  | Scope: the §2 R5 roadmap. 1.0 must include voice messages, images, files and calls. Rooms of the deployment's space are made and run in ODMatrix                                                    | **Changed** (owner, 2026-10-16): room management was Element X's; calls were 2.x                                                                                                                                                                                                                                                                               | S11    |
| B3  | Login: A now; B (zero taps: P3 and one mTLS call with ATAK's socket factory) before 1.0                                                                                                             | **Changed** (owner, 2026-10-16): B was 1.x                                                                                                                                                                                                                                                                                                                     | S12    |
| B4  | E2EE: accept the one-time verification. The first device turns on key backup and shows the recovery key once                                                                                        | Yes                                                                                                                                                                                                                                                                                                                                                            | S4     |
| B5  | Location on messages: on in every room R6 allows, direct messages included (owner, 2026-10-15)                                                                                                      | Yes                                                                                                                                                                                                                                                                                                                                                            | S8     |
| B6  | Dependencies: sdk-android, JNA, kotlinx-coroutines, androidx.annotation, and kotlin-stdlib in `:matrix` only. arm64-v8a only. No Compose                                                            | Yes                                                                                                                                                                                                                                                                                                                                                            | S2     |
| B7  | Import CoT from senders on our homeserver only, with the type allow-list                                                                                                                            | Yes                                                                                                                                                                                                                                                                                                                                                            | S9     |
| B8  | Event namespace `fi.opendefence.*`                                                                                                                                                                  | Yes                                                                                                                                                                                                                                                                                                                                                            | S8     |
| B9  | Licence: Apache-2.0, with no AGPL code. Element X is a feature target under the §3 rule                                                                                                             | Yes                                                                                                                                                                                                                                                                                                                                                            | S2     |
| B10 | Calls: hand off to Element X until 2.x, then MatrixRTC on LiveKit                                                                                                                                   | **Changed** (owner, 2026-10-16): calls in ODMatrix in S13, through Element Call (B17)                                                                                                                                                                                                                                                                          | S13    |
| B11 | Which ATAK baselines to build for                                                                                                                                                                   | **5.6 only** (owner, 2026-10-15)                                                                                                                                                                                                                                                                                                                               | S10    |
| B12 | How the plugin process gets its own allow-list                                                                                                                                                      | **One APK** (owner, 2026-10-15). The deny scan covers every class reachable from the ATAK entry point (`plugin.xml`), and stays a hard stop there. `:matrix` gets its own owner-approved allow-list, and the ATAK-ships guard exempts its exact coordinates only. The scanner change gets a security review in S2                                              | S2     |
| B13 | TLS trust for Matrix traffic                                                                                                                                                                        | **Pinned ISRG roots plus the platform CA** (owner, 2026-10-15). The ISRG Root X1 and X2 ship in the APK. A deployment that is not on Let's Encrypt delivers its CA as a PEM preference in the data package (P7). ATAK's side reads that public preference and hands it to the Matrix process, without touching ATAK's trust store (J1)                         | S3     |
| B14 | Who has power in a room a user makes                                                                                                                                                                | **The creator alone** (owner, 2026-10-16, after the crown-jewel check). Copying the space's admins left a demoted admin with power nobody could take back                                                                                                                                                                                                      | S11    |
| B15 | S12's J1 relaxation: one class in ATAK's process (`TakKeySockets`) uses ATAK's key-carrying socket factory for HTTPS to `matrix.<domain>` of a connected TAK server; the plugin never holds the key | **Going ahead with B** (owner, 2026-10-16), over A+ made zero-touch by an MDM (odmdmkit: silent installs, Chrome's automatic certificate choice). docs/security/zero-touch-sign-in.md is the write-up; its production preconditions stand                                                                                                                      | S12    |
| B16 | P3 in python-matrix-rmapi: client sessions for the verified certificate's callsign, client API on one device, 7 days, renewed by MAS's regenerate, revocable; behind issue 01's fix                 | **Going ahead** (owner, 2026-10-16), with B15. Built locally on `feat/client-session` (a worktree at `../python-matrix-rmapi`), never pushed                                                                                                                                                                                                                   | S12    |
| B17 | The call engine                                                                                                                                                                                     | **Element Call, served by the platform** (owner, 2026-10-16; P14), in ODMatrix's own `:call` process, with one scan exception for its web view. Not chosen: native LiveKit (new dependencies, and our own MatrixRTC and E2EE key exchange to keep in step with Element Call), or Element X hand-off. Built; docs/security/calls.md is the write-up, for review | S13    |
| B18 | androidx.webkit for the call screen's message bridge                                                                                                                                                | **Not needed** (S13a Q15): Element Call in an iframe of the call screen's own page needs only the framework's APIs                                                                                                                                                                                                                                             | S13    |
| B19 | Received map files in ATAK                                                                                                                                                                          | **Overlays only** (owner, 2026-10-17): KML, KMZ and GPX, checked in the Matrix process, confirmed per file, imported through ATAK's own overlay importers. Not chosen: data packages unpacked and filtered, or nothing in ATAK                                                                                                                                 | S17    |

## 10. Risks

- **TPP and the native SDK:** TPP may refuse or stall a plugin that ships a prebuilt native SDK; S1 Q6 finds out
  early. A prebuilt `.so` needs no NDK, which matters because TPP hosts have only NDK 25.1.
- **Security fixes are slow to reach users:** a fix in the Rust SDK reaches them only after a TPP round trip.
- **SDK churn:** `sdk-android` releases about weekly. We pin it and move deliberately.
- **Missed messages:** if Android kills the plugin process, messages are missed until ATAK binds it again (S1 Q4).
- **1.0 is a real client:** media and voice put it well beyond a text chat. Estimate it after S1, from measured
  speed.
- **ATAK hooks:** activity results and pickers from a pane (S1 Q11) work through AndroidX's result registry on
  ATAK's activity (S6). A hook the SDK does not cover is the owner's call; reading ATAK locally to understand one is
  allowed, copying it never.
- **Several ATAK baselines** mean several builds and TPP submissions (B11).
- **Callsign changes:** a new callsign means a new Matrix account (matrixrmapi's `/updated` does nothing).
- **Older handsets:** shipping arm64 only excludes armv7 devices.

## Sources

- matrix-rust-sdk and its Kotlin bindings (Apache-2.0, JNA): https://github.com/matrix-org/matrix-rust-sdk ,
  https://github.com/matrix-org/matrix-rust-components-kotlin ,
  https://repo1.maven.org/maven2/org/matrix/rustcomponents/sdk-android/
- Element X licence and features: https://element.io/blog/sustainable-licensing-at-element-with-agpl ,
  https://github.com/element-hq/element-meta/issues/1915 , https://github.com/element-hq/element-x-android/releases
- MAS grants, the admin API and personal sessions:
  https://element-hq.github.io/matrix-authentication-service/topics/authorization.html ,
  https://element-hq.github.io/matrix-authentication-service/topics/admin-api.html
- Matrix OAuth 2.0 (spec v1.15 and later): https://spec.matrix.org/latest/client-server-api/
- Live location, MSC3489: https://github.com/matrix-org/matrix-spec-proposals/pull/3489
- Embedded browsers are not allowed for OAuth (RFC 8252): https://datatracker.ietf.org/doc/html/rfc8252
- Licences: https://repo1.maven.org/maven2/org/matrix/rustcomponents/sdk-android/26.09.28/sdk-android-26.09.28.pom ,
  https://github.com/matrix-org/matrix-rust-components-kotlin#license ,
  https://github.com/element-hq/element-x-android/blob/develop/LICENSE
- Why AGPL would need an ATAK exception: https://www.gnu.org/licenses/gpl-faq.html#GPLPluginsInNF
