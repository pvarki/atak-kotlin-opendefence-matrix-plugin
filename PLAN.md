# OpenDefence Matrix plugin (ODMatrix): plan

Draft for owner review, 2026-10-14. Nothing is built. This repo gets the plugin template
(`atak-kotlin-opendefence-plugin-template`, `chore/bootstrap` c11c459) once the decisions in §7 are taken.
Platform facts are from `docker-rasenmaeher-integration` `origin/main` 26a7ebc and the submodule commits it pins,
unless marked otherwise.

## Start here

**The goal holds. The approach as asked needs four changes.** The goal: an ATAK user chats on the same Matrix
account as in Element X, every message shows where it came from, and map items travel through rooms. It is
buildable, and nobody has built it yet: we found no TAK↔Matrix bridge or plugin anywhere. Four parts of the
request do not hold as asked:

1. **Matrix cannot run in ATAK's process.** matrix-rust-sdk is UniFFI over JNA plus a native library, so it needs
   reflection and `System.loadLibrary`. The J1 deny scan refuses both, and rightly: the SDK parses untrusted remote
   input and would sit next to TAK keys and positions. It runs in the plugin APK's own process, behind a
   signer-checked binder. That is the template's documented exception, and the voice plugin's pattern.
2. **No Element X parity.** Element X is about 15 MB of Kotlin source, built by a dedicated team, and licensed
   AGPL-3.0 (copying any of it makes the plugin AGPL). ODMatrix is a second Matrix device of the same user. It
   does what only ATAK can: chat beside the map, location on messages, and map items through rooms. Everything
   else opens in Element X on the same phone, signed in to the same account.
3. **"Absolutely nothing" becomes one tap, plus one E2EE verification.** Zero taps is possible later, with platform
   work and a reviewed J1 change. The verification is the price of E2EE when the user also runs Element X.
4. **MAS is a prerequisite that compose `main` lacks.** Element X logs in only through MAS (or a password, which
   the platform turns off). MAS runs only in the k8s distribution today.

| # | Requirement | Verdict | What changes |
|---|---|---|---|
| R1 | Enrol, then "Auto import package" | Works as is | Nothing |
| R2 | The TAK update server ships ODMatrix | Works | The APK goes under `update/5.6.0/`, a `shouldLoad` pref is added, and Android still asks once to install |
| R3 | Automatic login with the client certificate | One tap in v1; zero taps later | §2 R3, decision B3 |
| R4 | Same Matrix user in ODMatrix and Element X, via MAS | Yes | One E2EE verification per new device; MAS must be deployed (P1) |
| R5 | All typical Element X features | No | A tactical subset, with a handoff to Element X (B2) |
| R6 | Location on every message | Yes | Opt-in per room, with OPSEC rules |
| R7 | Send and receive CoT through Matrix | Yes, for items a user chooses to share | Never position tracks; inbound CoT is filtered and stays local |

## 1. What the platform does today

- **One callsign is the identity everywhere.**
  - Keycloak signs users in with their X.509 certificate. It maps the CN to the `callsign` attribute and checks
    OCSP, failing closed (keycloak 14dfe28 `keycloak-config/02_flows.json`).
  - The Matrix ID is `@<callsign, lowercased>:<domain>` (matrixrmapi bddac6f `matrix_user_id()`), created at
    first login.
- **Each user has two certificates with the same CN.**
  - The Deploy App certificate sits in Android's credential store (KeyChain). Android asks for its password at
    enrolment, and the browser can present it.
  - The TAK certificate is a separate key in ATAK's private store, whose p12 password is the callsign
    (python-tak-rmapi 1d93fe5). The browser cannot see it.
- **Synapse** (synapse c173385):
  - Logs in through Synapse's own OIDC with Keycloak. Passwords and registration are off.
  - Federation is open by default.
  - Every room except the space is end-to-end encrypted, and history is visible to joined members only.
  - There is no `.well-known/matrix/client`, and no mTLS on the client API.
  - `mtls.matrix.<domain>` (matrixrmapi) verifies client certificates, with OCSP (nginx 8d3a457).
- **MAS** is already in the `main` branches of matrixrmapi (90dbf33) and synapse (d97b90c).
  - Superproject commit 2feba38 rolled those pins back: "the mains work only in the k8s distribution".
  - MAS's upstream provider is Keycloak. matrixrmapi already holds a MAS admin client and mints personal sessions
    for its bot.
- **Element X** logs in only with OAuth (MAS) or a password, never legacy `m.login.sso` (its
  `MatrixHomeServerDetails.kt`). The matrix.org client directory says otherwise, and the source wins.
- **Update server:** `docker-atak-server` `update/<ATAK version>/`, with a `product.infz` built by hand. No plugin
  ships there yet.
  - ATAK gets the URL from the TAK device profile (`Update-Server.pref.tpl`).
  - `TAK_defaults.pref` already carries `shouldLoad-<pkg>` lines.
- **No appservice, bridge or CoT↔Matrix relay exists.** The closest is BattleLog's work-in-progress ingest bot,
  which only reads.
- **The voice plugin plan** (markdown-opendefence-pm, branch `docs/voice-plan`) says "Matrix never runs on the
  device". It leaves N12 open: "Is Matrix acceptable only as a later server-side relay?" This plan asks to close
  N12 the other way (B1).

## 2. The requirements, one by one

### R1. Enrol, then auto-import: works as is

ODMatrix v1 reads nothing from the data package.

### R2. The update server ships ODMatrix: works

- Put the TPP-signed APK and a regenerated `product.infz` under `update/5.6.0/`. This is the voice plan's E2
  path.
- Add `shouldLoad-fi.opendefence.atak.matrix=true` to `TAK_defaults.pref`, so that ATAK loads the plugin after it
  is installed (S1 Q8).
- Android asks the user to confirm every install that ATAK starts. Only a device-owner MDM removes that prompt.
- One build per ATAK major.minor (template rule): a 5.6 APK only.
- **Size:** the SDK alone is about 26 MB per ABI (an estimate: the 104 MB AAR divided by its four ABIs). Ship
  arm64-v8a only (B6).

### R3. Automatic login: one tap in v1, zero later

| | How | The user | New on the platform | J1 change |
|---|---|---|---|---|
| **A** (v1) | OAuth 2.0 through MAS in the system browser. MAS sends the browser to Keycloak X.509, which takes the Deploy App certificate from KeyChain | Taps "Sign in". May have to pick the certificate, and may get a MAS "Continue" (S1 Q2 measures) | Nothing beyond MAS (P1, P3) | None |
| **B** (later) | `:app` reads the TAK certificate inside ATAK's process, as the voice plugin's `AtakIdentity` does. It calls a new mTLS route on matrixrmapi, which mints a MAS personal session for the CN, creating the MAS user and its Keycloak link if they are missing. The token crosses the binder once, into the Matrix process | Nothing | A route that mints credentials (P5) | Reading ATAK's certificate store: a reviewed relaxation, as voice did |
| **C** (rejected) | Hand the TAK key to the Matrix process, or put a Matrix token in the data package | – | – | The first moves the TAK key out of ATAK's process. The second rides a link that can be replayed for 300 s |

- **B gives an attacker nothing new.** Whoever holds the certificate can already log in through Keycloak in a
  browser.
- **B's cost is new code in two sensitive places**:
  - the certificate read in ATAK's process;
  - a route that mints sessions, using a MAS admin client that matrixrmapi already holds.
- **Personal sessions have no refresh token**, so the plugin mints a new one before expiry. It always sets
  `expires_in`, because a session without it never expires.
- **Recommendation:** A in v1, then B as an owner-gated slice (B3, S9).

### R4. The same Matrix user in ODMatrix and Element X: yes, plus one verification

- A Matrix user can have many devices. Each client gets its own MAS session and its own device.
- **E2EE is the catch.** Element X makes every new session verify. A client that excludes unverified devices
  sends them no room keys. So ODMatrix verifies, as follows:
  - **ODMatrix is the user's first device:** it sets up cross-signing itself, with zero taps.
  - **Element X came first:** one emoji comparison, or the recovery key, once per install.
- Avoiding this would mean the server holding users' recovery keys, which defeats E2EE. Accept it (B4).

### R5. Element X features: a tactical subset, then a handoff

- **In ODMatrix v1:**
  - the deployment's space rooms and direct messages;
  - a text timeline, sending, replies, mentions, read receipts;
  - an unread badge on the toolbar icon;
  - E2EE setup and verification;
  - R6 and R7.
- **"Open in Element"** opens the room in Element X through a `matrix.to` link. Element X handles the rest:
  - calls (Element Call is a WebView, which J1 refuses anyway);
  - media, polls, threads, settings and device management.
- **Why not parity:**
  - Element X's size, and its team behind it.
  - Its AGPL licence.
  - An ATAK pane cannot match it: plain Views and plain text in ATAK's process.
- **The alternative to price**, if parity matters more than being inside ATAK: fork Element X as a standalone
  AGPL app, with this plugin as its ATAK bridge. That fork tracks an upstream that releases about every two weeks,
  forever (B2).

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
  - Only in encrypted rooms whose joined members are all on our homeserver.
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
- **Never sent over Matrix:** position reports and SA tracks. TAK Server carries those, and every Matrix event is
  stored indefinitely.
- **Later and cheap:** Element X users who share live location (v26.05.1 and later) appear on the ATAK map.

## 3. Architecture

```
 ATAK process (ATAK's UID)                               Plugin process (plugin's UID, INTERNET)
 +-- :app [ATAK edge; J1 rules unchanged] ---------+    +-- :matrix [Android edge; own allow-list] -----+
 | MatrixPlugin       <- composition root A        |    | MatrixService      <- composition root B      |
 |   ChatPane  MapGlue (CoT in/out, own position)  |    |   CallerGate: ATAK's signer when it attaches, |
 |   ServiceClient (explicit component) -----------+----+-> its UID on every call                     |
 |      ^  rooms, timeline, send, CoT, verify  <---+----+-- matrix-rust-sdk (JNA, libmatrix_sdk_ffi)  |
 | :core [pure Kotlin]: CoT filter, location rules,|    |   crypto store in the plugin's data dir       |
 |   server-name derivation                        |    |   LoginActivity (OAuth redirect)              |
 +-------------------------------------------------+    +----------------------------------------------+
                                                              | HTTPS, system trust (Let's Encrypt)
                                                              v
                                    synapse.<domain>, MAS, and kc.<domain>:9443 (in the browser only)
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
- **Homeserver:**
  1. ATAK's connected TAK server `tak.<domain>` gives the server name `<domain>`.
  2. Then `.well-known/matrix/client` (P2) gives the homeserver.
  3. With several TAK servers, ask the user.

  Upgrade path: a pref in the data package, if the `tak.` naming convention ever changes.
- **UI:**
  - An ATAK pane built with Views.
  - Message bodies are shown as plain text only. J1 refuses `Html.fromHtml`, and `formatted_body` is ignored.
  - v1 decodes no media in ATAK's process.
- **What crosses the binder:**
  - room and timeline summaries, size-capped;
  - send requests;
  - CoT XML, capped;
  - the user's own position, only when R6 allows it;
  - the verification emojis and the login state;
  - in B only, the minted token, one way into the plugin.

  **Never:** TAK keys, Matrix tokens on their way out of the plugin, or E2EE keys.
- **Lifetime:** ATAK keeps the service bound while ATAK runs, so v1 has no push. The plugin process posts the
  notifications.
- **Dependencies (B6), exact versions with verification metadata:**
  - `org.matrix.rustcomponents:sdk-android`: Apache-2.0, a prebuilt native AAR from Maven Central.
  - JNA 5.18.1, kotlinx-coroutines-core, androidx.annotation.
  - kotlin-stdlib, bundled in `:matrix` only.

## 4. Security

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
| 2 | A position leaks to a federated server | R6's encrypted, same-homeserver-only rule |
| 3 | Another app binds the exported service to read chats or send as the user | CallerGate (signer and UID), as voice does |
| 4 | A parsing bug in the Rust SDK | The SDK runs in the plugin process. ATAK receives only capped plain data |
| 5 | A flood of events | Rate caps on the binder and on CoT import |

**Security delta:**
- a new exported service;
- a new process with INTERNET;
- the new dependencies (B6);
- positions leave the device into Matrix (opt-in);
- CoT enters ATAK from outside TAK Server.

## 5. Changes outside this repo

| # | Repo | Change | Needed by |
|---|---|---|---|
| P1 | docker-rasenmaeher-integration, synapse, matrixrmapi, docker-mas-server | MAS on every deployment ODMatrix targets. Today it is only in the k8s distribution | S1 |
| P2 | nginx | Serve `/.well-known/matrix/client` on `https://<domain>`, pointing at `synapse.<domain>`. It also lets Element X users type just the domain | S3 |
| P3 | MAS config | Force the upstream localpart to `preferred_username`, so that first login skips "Create account". Set the client policy for ODMatrix: dynamic registration or a static client | S3 |
| P4 | docker-atak-server, python-tak-rmapi | Add the APK and `product.infz` under `update/5.6.0/`. Add the `shouldLoad` line to `TAK_defaults.pref` | S8 |
| P5 | matrixrmapi | B only: an mTLS route that maps the CN to a MAS user (creating the user and its upstream link if missing) and returns a personal session with a device scope and an expiry | S9 |
| P6 | markdown-opendefence-pm | Close voice plan N12 and §2.6 with B1 | S0 |

**Seen on the way, outside this plan's scope:** python-tak-rmapi 1d93fe5 `api/tak_missionpackage.py`.
- The ephemeral link is decrypted with `.encryptor()`, so the GCM tag is never checked.
- The HMAC is compared with `!=`, not `hmac.compare_digest`.
- The link can be replayed for 300 s.

The HMAC still protects integrity. Worth a platform ticket.

## 6. Delivery

- **S0.** The owner takes B1–B8. P6.
- **S1. Spike** on branch `spike/matrix-process`: a 2-week timebox, never merged. Exit: the answers are written into
  this plan, followed by go or no-go.
  - Q1. ATAK 5.6 loads a plugin whose dex contains JNA and the SDK. The `:matrix` service, in its own process,
    loads `libmatrix_sdk_ffi.so` and syncs. The `:app` deny scan proves that nothing JNA-related reaches ATAK's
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
- **S2.** `chore/bootstrap`: import the template, rename it, add the modules, set the scan scope, add the
  dependencies.
- **S3.** `feat/login`: the service, CallerGate, login A, and homeserver discovery.
- **S4.** `feat/e2ee`: cross-signing setup, emoji verification, and recovery-key entry.
- **S5.** `feat/chat-pane`: rooms, timeline, sending, replies, the unread badge, and "Open in Element".
- **S6.** `feat/location`: R6.
- **S7.** `feat/cot`: R7.
- **S8.** `chore/release` 1.0.0: TPP, and the update server (P4).
- **S9.** `feat/zero-touch`, owner-gated (B3): P5 and the reviewed J1 relaxation.
- **Later:**
  - Element X live locations on the map.
  - "Message" on a TAK contact's radial menu (callsign to Matrix ID).
  - Images, decoded in the plugin process.
  - Push.

## 7. Decisions for the owner

| # | Decision | Recommendation | Blocks |
|---|---|---|---|
| B1 | Matrix runs on the device, in the plugin's own process. This closes voice N12 the other way | Yes | S1 |
| B2 | Scope: a tactical subset plus a handoff to Element X, not parity | Yes. Price an Element X fork only if parity outranks being inside ATAK | S2 |
| B3 | Login: A in v1, B (zero taps: P5 plus the TAK certificate read) as S9 | Yes | S9 |
| B4 | E2EE: accept the one-time verification. Does the first device also turn on key backup, which shows a recovery key once? | Accept; backup on, since a lost phone otherwise loses the history | S4 |
| B5 | Default for location on messages | On in the deployment's own rooms, off in direct messages, never in federated rooms | S6 |
| B6 | Dependencies: sdk-android, JNA, kotlinx-coroutines, androidx.annotation, and kotlin-stdlib in `:matrix` only. arm64-v8a only | Approve | S2 |
| B7 | Import CoT from senders on our homeserver only, with the type allow-list | Yes | S7 |
| B8 | Event namespace `fi.opendefence.*`, matching the template's package root | Yes | S6 |

## 8. Risks

- **TPP and the native SDK:** TPP may refuse or stall a plugin that ships a prebuilt native SDK; S1 Q6 finds out
  early. A prebuilt `.so` needs no NDK, which matters because TPP hosts have only NDK 25.1.
- **Security fixes are slow to reach users:** a fix in the Rust SDK reaches them only after a TPP round trip.
- **SDK churn:** `sdk-android` releases about weekly. We pin it and move deliberately.
- **Missed messages:** if Android kills the plugin process, messages are missed until ATAK binds it again (S1 Q4).
- **MAS blocks compose:** until P1, compose deployments block both ODMatrix and Element X.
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
