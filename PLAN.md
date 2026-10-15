# OpenDefence Matrix plugin (ODMatrix): plan

Draft for owner review, 2026-10-14. Nothing is built. This repo gets the plugin template
(`atak-kotlin-opendefence-plugin-template`, `chore/bootstrap` c11c459) once the decisions in §8 are taken.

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
2. **Element X features in tiers, written fresh.** Tiers 1 and 2 (§2 R5) cover everyday chat: text, reactions,
   media, voice messages, polls, threads, E2EE. Calls and room administration stay in Element X. Element X is a
   feature target only. ODMatrix builds on the Apache-2.0 Matrix SDK, and no Element X code, strings or assets
   are copied into it. So it contains no AGPL code and can be Apache-2.0, like the voice plugin (§3).
3. **"Absolutely nothing" becomes one tap, plus one E2EE verification.** Zero taps is possible later, with platform
   work and a reviewed J1 change. The verification is the price of E2EE when the user also runs Element X.

| # | Requirement | Verdict | What changes |
|---|---|---|---|
| R1 | Enrol, then "Auto import package" | Works as is | Nothing |
| R2 | The TAK update server ships ODMatrix | Works | The APK goes into the TAK image's `update/<ATAK version>/`. Android still asks once to install |
| R3 | Automatic login with the client certificate | One tap in v1; zero taps later | §2 R3, decision B3 |
| R4 | Same Matrix user in ODMatrix and Element X, via MAS | Yes | One E2EE verification per new device |
| R5 | Element X features | Partially: tiers 1 and 2 | Calls and administration go to Element X (B2, B10) |
| R6 | Location on every message | Yes | Opt-in per room, with OPSEC rules |
| R7 | Send and receive CoT through Matrix | Yes, for items a user chooses to share | Never position tracks; inbound CoT is filtered and stays local |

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

| | How | The user | New on the platform | J1 change |
|---|---|---|---|---|
| **A** (v1) | OAuth 2.0 through MAS in the system browser. MAS sends the browser to Keycloak X.509, which takes the Deploy App certificate from KeyChain | Taps "Sign in". May have to pick the certificate, and may get a MAS "Continue" (S1 Q2 measures) | Nothing; MAS is deployed. Maybe a config tweak (P2) | None |
| **B** (later) | `:app` reads the TAK certificate inside ATAK's process, as the voice plugin's `AtakIdentity` does. It calls a new route on `matrix.<domain>/api` (mTLS), which mints a MAS personal session for the CN, creating the MAS user and its Keycloak link if they are missing. The token crosses the binder once, into the Matrix process | Nothing | A route that mints credentials (P3) | Reading ATAK's certificate store: a reviewed relaxation, as voice did |
| **C** (rejected) | Hand the TAK key to the Matrix process, or put a Matrix token in the data package | – | – | The first moves the TAK key out of ATAK's process. The second rides a link that can be replayed for 300 s |

- **B gives an attacker nothing new.** Whoever holds the certificate can already log in through Keycloak in a
  browser.
- **B's cost is new code in two sensitive places**:
  - the certificate read in ATAK's process;
  - a route that mints sessions, using matrixrmapi's existing MAS admin client.
- **Personal sessions have no refresh token**, so the plugin mints a new one before expiry. It always sets
  `expires_in`, because a session without it never expires.
- **Recommendation:** A in v1, then B as an owner-gated slice (B3).

### R4. The same Matrix user in ODMatrix and Element X: yes, plus one verification

- A Matrix user can have many devices. Each client gets its own MAS session and its own device.
- **E2EE is the catch.** Element X makes every new session verify. A client that excludes unverified devices
  sends them no room keys. So ODMatrix verifies, as follows:
  - **ODMatrix is the user's first device:** it sets up cross-signing itself, with zero taps.
  - **Element X came first:** one emoji comparison, or the recovery key, once per install.
- Avoiding this would mean the server holding users' recovery keys, which defeats E2EE. Accept it (B4).

### R5. Element X features: in tiers, written fresh

Most of Element X's features live in matrix-rust-sdk's high-level services, not in Element X itself: the
timeline, the room list, sync, encryption, recovery, verification and notifications. Element X's own Kotlin is
mostly UI over them. So the tiers below are mostly UI work in our code.

| Tier | Where it runs | Features |
|---|---|---|
| 1 (v1) | ATAK pane | Room list (the space's rooms and direct messages) with unread counts and mentions. Timeline: text, replies, edits, deletions, reactions, read receipts, typing. Composer: text, reply, mention, react. Location chips (R6) and CoT cards (R7). "Open full chat" |
| 1 (v1) | Plugin activity | Sign-in, E2EE setup, emoji verification, recovery-key entry |
| 2 | Plugin activity | Images, files and video, both sending and viewing. Voice messages. Polls. Threads. Room details and members. Starting a direct message. Search. Notification settings. Session list. Key-backup setup |
| Handoff | Element X | Calls. Room creation and administration. Account management (MAS's web pages) |

- **Why two places:**
  - **The ATAK pane** keeps the tactical loop beside the map.
  - **The plugin's own activity** is a full-screen chat in the plugin process; Back returns to ATAK. Anything
    heavy runs there, and untrusted media is decoded away from ATAK's process. The activity is exported so that
    ATAK can open it. It accepts only a room ID, and never acts without a tap.
- **Toolkit:** Android Views in both places, with no Compose. That means fewer dependencies (J3) and one toolkit.
  Revisit Compose before tier 2 if Views slow us down.
- **Calls:** Element Call is an AGPL web app in a WebView. Bundling it would bring AGPL code into the APK. J1
  refuses WebViews in ATAK's process, and a WebView holding Matrix keys in the plugin process is a large
  surface. Native calls (MatrixRTC on the LiveKit Android
  SDK) are a separate project of their own (B10). Until then, "Call" opens the room in Element X.

### R6. Location on messages: yes, opt-in per room

- **The field:** every message ODMatrix sends carries
  `"fi.opendefence.location": {"geo_uri": "geo:<lat>,<lon>;u=<accuracy m>", "ts": <ms>}` inside the encrypted
  content. Element X ignores unknown keys (S1 Q5).
- **What people see:**
  - ODMatrix shows a chip under the message; tapping it pans the map.
  - Element X users see one trailing line in the body, `📍 <position in the sender's ATAK coordinate format> ·
    <age>`. It appears only after the sender has moved more than 100 m, or 10 minutes have passed, since their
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

| Part | Licence (checked 2026-10-15) | Use |
|---|---|---|
| matrix-rust-sdk, its FFI crate `matrix-sdk-ffi`, vodozemac | Apache-2.0 (matrix-org repos, `Cargo.toml`) | Use |
| `org.matrix.rustcomponents:sdk-android` (matrix-rust-components-kotlin) | Apache-2.0 (Maven POM and README) | Use |
| JNA | Apache-2.0 or LGPL-2.1, at our choice | Use, under Apache-2.0 |
| kotlinx-coroutines, androidx.annotation | Apache-2.0 | Use |
| Element X Android, including its `libraries/*` modules and its own SDK wrapper | AGPL-3.0 | Feature target only |
| Compound (`compound-android`, `compound-design-tokens`) | AGPL-3.0 | Do not use: no Element colours, icons or components |
| Element Call (`element-call-embedded`) | AGPL-3.0 | Do not bundle. Calls go to Element X (B10) |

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
- The native SDK bundles many Rust crates, mostly MIT or Apache-2.0. S2 generates their notices from
  matrix-rust-sdk's `Cargo.lock` at the pinned version.
- Every SDK bump re-checks those notices and the SDK's own licence. Released versions stay Apache-2.0, and a
  future relicence would show up at a bump.

**AGPL-3.0 stays possible** if the owner wants copyleft. It would then need an extra permission under AGPL §7, so
that it may run linked with ATAK. The reason is that ATAK-CIV and the TAK-SDK are under the TAK Software
License Agreement (SDK `license/LICENSE-atak-civ.txt`), not a GPL-compatible licence. It would also need DCO
sign-off on contributions. Apache-2.0 is simpler: there is no licence text of our own to word, and ODMatrix and
the voice plugin can share code (the binder, CallerGate) in both directions (B9).

## 4. Architecture

```
 ATAK process (ATAK's UID)                               Plugin process (plugin's UID, INTERNET)
 +-- :app [ATAK edge; J1 rules unchanged] ---------+    +-- :matrix [Android edge; own allow-list] -----+
 | MatrixPlugin       <- composition root A        |    | MatrixService      <- composition root B      |
 |   ChatPane (tier 1)                             |    |   CallerGate: ATAK's signer when it attaches, |
 |   MapGlue (CoT in/out, own position)            |    |   its UID on every call                       |
 |   ServiceClient (explicit component) -----------+----+-> matrix-rust-sdk (JNA, libmatrix_sdk_ffi)  |
 |      ^  rooms, timeline, send, CoT, state  <----+----+-- crypto store in the plugin's data dir       |
 | :core [pure Kotlin]: CoT filter, location rules,|    |   ChatActivity (tier 1 setup, tier 2),        |
 |   server-name derivation                        |    |   LoginActivity (OAuth redirect)              |
 +-------------------------------------------------+    +----------------------------------------------+
                                                              | HTTPS, system trust
                                                              v
                     synapse.<domain>, mas.<domain>, <domain>/.well-known, kc.<domain>:9443 (browser only)
```

- **Modules:**
  - `:core`: pure Kotlin, runs in ATAK's process.
  - `:app`: the ATAK edge.
  - `:matrix`: an Android library that runs in its own process.

  `:app` may use only `:matrix`'s AIDL package, enforced by a fence as in voice.
- **Scans:**
  - The deny scan and the surface lock cover `:core` and `:app`.
  - `:matrix` gets its own owner-approved allow-list (template AGENTS.md).
  - The ATAK-ships guard exempts `:matrix` only, so that it can bundle its own kotlin-stdlib, coroutines and JNA.
- **Homeserver discovery** needs no new platform work:
  1. ATAK's connected TAK server `tak.<domain>` gives the server name `<domain>`.
  2. Then `https://<domain>/.well-known/matrix/client` gives the homeserver.
  3. With several TAK servers, ask the user.
- **The pane** shows message bodies as plain text only. J1 refuses `Html.fromHtml`, and `formatted_body` is
  ignored there. It decodes no media.
- **What crosses the binder:**
  - room and timeline summaries, size-capped;
  - send and react requests;
  - CoT XML, capped;
  - the user's own position, only when R6 allows it;
  - the login and verification state;
  - in B only, the minted token, one way into the plugin.

  **Never:** TAK keys, Matrix tokens on their way out of the plugin, or E2EE keys.
- **Lifetime:** ATAK keeps the service bound while ATAK runs, so v1 has no push. The plugin process posts the
  notifications.
- **Dependencies (B6), exact versions with verification metadata:**
  - `org.matrix.rustcomponents:sdk-android`: Apache-2.0, a prebuilt native AAR from Maven Central.
  - JNA 5.18.1, kotlinx-coroutines-core, androidx.annotation.
  - kotlin-stdlib, bundled in `:matrix` only.

## 5. Security

| Jewel | What | Guard |
|---|---|---|
| J1 | ATAK's process: TAK keys, positions | The template's rules, unchanged. New flows: the user's own position goes out under the R6 rules; CoT comes in through the R7 filter, internal dispatch only. In B, a reviewed read of the TAK certificate |
| JM (new) | The Matrix session and E2EE keys | Kept in the plugin's data dir. The crypto store is encrypted with a key held in Android Keystore. Never sent across the binder. Logout wipes them. Revoking a user in Deploy App deactivates the account |
| J2 | Release and signing | Unchanged: TPP signs. CallerGate pins the production ATAK signers in release builds, and the SDK signer in debug builds only |
| J3 | Supply chain | The largest third-party binary in the stack: Element's prebuilt native SDK. Exact pin with sha256, an SBOM from TPP, and an update within days of an SDK security release |

Attack paths:

| # | Attack | Mitigation |
|---|---|---|
| 1 | A room member forges CoT to move a friendly marker or plant a fake one | UID rules, the type allow-list, sender attribution, internal dispatch only |
| 2 | A position leaks to another server | R6's encrypted, same-homeserver-only rule; federation is off |
| 3 | Another app binds the exported service to read chats or send as the user | CallerGate (signer and UID), as voice does |
| 4 | Another app opens the exported activity with crafted input | It accepts only a room ID and never acts without a tap |
| 5 | A parsing bug in the Rust SDK, or a hostile media file | Both are handled in the plugin process. ATAK receives only capped plain data |
| 6 | A flood of events | Rate caps on the binder and on CoT import, plus Synapse's own rate limit |

**Security delta:**
- an exported service and an exported activity;
- a new process with INTERNET;
- the new dependencies (B6);
- positions leave the device into Matrix (opt-in);
- CoT enters ATAK from outside TAK Server.

## 6. Changes outside this repo

| # | Repo | Change | Needed by |
|---|---|---|---|
| P1 | docker-atak-server, opendefence-platform `k8s/app-tak`, python-tak-rmapi | Add the APK and `product.infz` under `update/<baseline>/` and bump the image tag. Add the `shouldLoad` line to `TAK_defaults.pref` | S8 |
| P2 | docker-mas-server | Only if S1 Q2 shows extra screens: force the upstream localpart to `preferred_username` so that first login skips "Create account", and allow ODMatrix as a native client (dynamic registration or a static client) | S3 |
| P3 | matrixrmapi | B only: a route on `matrix.<domain>/api` (mTLS) that maps the CN to a MAS user, creating the user and its upstream link if missing, and returns a personal session with a device scope and an expiry | S10 |
| P4 | markdown-opendefence-pm | Close voice plan N12 and §2.6 with B1 | S0 |

**Seen on the way, outside this plan's scope:** the ephemeral auto-import link in python-tak-rmapi
`api/tak_missionpackage.py`, in both 1.14.3 (edf31cc, run by k8s) and 1d93fe5.
- It is decrypted with `.encryptor()`, so the GCM tag is never checked.
- The HMAC is compared with `!=`, not `hmac.compare_digest`.
- The link can be replayed for 300 s.

The HMAC still protects integrity. Worth a platform ticket.

## 7. Delivery

- **S0.** The owner takes B1–B11. P4.
- **S1. Spike** on branch `spike/matrix-process`: a 2-week timebox, never merged, against opendefence-platform's
  local overlay (kind). Exit: the answers are written into this plan, followed by go or no-go.
  - Q1. ATAK loads a plugin whose dex contains JNA and the SDK. The `:matrix` service, in its own process, loads
    `libmatrix_sdk_ffi.so` and syncs. The `:app` deny scan proves that nothing JNA-related reaches ATAK's
    process.
  - Q2. Login A on a fresh device: system browser, then MAS, then Keycloak X.509 with the KeyChain certificate,
    then back to the plugin. Count the taps. Does MAS show "Create account" or a consent screen?
  - Q3. E2EE in both orders, ODMatrix first and Element X first. Both decrypt `#<deployment>-general`. Count
    the taps.
  - Q4. Eight hours of sync with ATAK in the background: battery, data use, and whether the process survives.
  - Q5. Element X shows a text message carrying our extra key without artefacts, shows `m.location` plus our key as
    a pin, and hides unknown event types.
  - Q6. A TPP smoke submission of the spike APK builds and signs.
  - Q7. The arm64-only release APK size.
  - Q8. Does `shouldLoad-<pkg>` load a newly installed plugin without a tap?
  - Q9. Does the exported activity open from ATAK and return to the map cleanly?
- **S2.** `chore/bootstrap`:
  - import the template and rename it;
  - add the modules and set the scan scope;
  - add the dependencies;
  - add the LICENSE (Apache-2.0) and the third-party notices;
  - add the §3 "Element X is a feature target" rule to AGENTS.md.
- **S3.** `feat/login`: the service, CallerGate, login A, and homeserver discovery.
- **S4.** `feat/e2ee`: cross-signing setup, emoji verification, and recovery-key entry (activity).
- **S5.** `feat/chat-pane`: tier 1 in the pane.
- **S6.** `feat/location`: R6.
- **S7.** `feat/cot`: R7.
- **S8.** `chore/release` 1.0.0: TPP, and the update server (P1).
- **S9.** Tier 2, one slice per feature, in this order: `feat/media`, `feat/voice-messages`, `feat/threads`,
  `feat/polls`, `feat/room-details`, `feat/search`.
- **S10.** `feat/zero-touch`, owner-gated (B3): P3 and the reviewed J1 relaxation.
- **Later:**
  - Element X live locations on the map.
  - "Message" on a TAK contact's radial menu (callsign to Matrix ID).
  - Push.
  - Native calls (B10).

## 8. Decisions for the owner

| # | Decision | Recommendation | Blocks |
|---|---|---|---|
| B1 | Matrix runs on the device, in the plugin's own process. This closes voice N12 the other way | Yes | S1 |
| B2 | Scope: tiers 1 and 2 of Element X's features, written fresh; calls and administration go to Element X | Yes | S2 |
| B3 | Login: A in v1, B (zero taps: P3 plus the TAK certificate read) as S10 | Yes | S10 |
| B4 | E2EE: accept the one-time verification. Does the first device also turn on key backup, which shows a recovery key once? | Accept; backup on, since a lost phone otherwise loses the history | S4 |
| B5 | Default for location on messages | On in the deployment's own rooms, off in direct messages | S6 |
| B6 | Dependencies: sdk-android, JNA, kotlinx-coroutines, androidx.annotation, and kotlin-stdlib in `:matrix` only. arm64-v8a only. No Compose | Approve | S2 |
| B7 | Import CoT from senders on our homeserver only, with the type allow-list | Yes | S7 |
| B8 | Event namespace `fi.opendefence.*`, matching the template's package root | Yes | S6 |
| B9 | Licence: Apache-2.0. No AGPL code (Element X, Compound, Element Call). Element X is a feature target under the §3 rule | Yes | S2 |
| B10 | Calls: hand off to Element X, or build native MatrixRTC on LiveKit later | Hand off; reconsider after tier 2 | – |
| B11 | Which ATAK baselines are fielded (the update server offers 5.6, 5.7 and 5.8; the template targets 5.6) | One build per fielded baseline; tell us which | S2 |

## 9. Risks

- **TPP and the native SDK:** TPP may refuse or stall a plugin that ships a prebuilt native SDK; S1 Q6 finds out
  early. A prebuilt `.so` needs no NDK, which matters because TPP hosts have only NDK 25.1.
- **Security fixes are slow to reach users:** a fix in the Rust SDK reaches them only after a TPP round trip.
- **SDK churn:** `sdk-android` releases about weekly. We pin it and move deliberately.
- **Missed messages:** if Android kills the plugin process, messages are missed until ATAK binds it again (S1 Q4).
- **Tier 2 is a client in its own right:** estimate it after S1, from measured speed on tier 1.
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
