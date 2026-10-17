# Calls: security write-up

PLAN.md S13; decision B17 (the engine and its relaxations). Written 2026-10-16.

**Status:** built and committed locally on ODMatrix `main`; nothing is pushed or deployed. Tested on the emulator
against whole-quail, with Element Call 0.26.1 served from the developer's machine, because no deployment serves it
yet (P14). It waits for the owner's security review of this write-up, and for P14.

## What it does

1. The room header's Call button, or Join while a room has a call, asks the Matrix process for the call screen. ATAK
   sends the PendingIntent it gets back, as it does for the security screen.
2. The call screen, `CallActivity`, starts in a third process, `:call`. It binds `CallService` in the Matrix process,
   which the manifest does not export, and asks it to open the call.
3. The Matrix process builds Element Call's page address with the SDK (`newVirtualElementCallWidget`,
   `generateWebviewUrl`) and starts the SDK's widget driver for that room. The page lives at
   `https://call.<domain>/room`.
4. The call screen loads a small page of its own, with origin `https://odmatrix.invalid`, holding Element Call in an
   iframe. Element Call talks to its host through the widget API, as it would inside Element Web. The page relays
   Element Call's messages over the binder to the widget driver, and the driver's messages back.
5. Element Call asks for capabilities. The driver grants what it asks for, but only as far as
   `getElementCallRequiredPermissions` allows for this user and device. Element Call then joins the room's MatrixRTC
   session and the platform's LiveKit, with per-participant end-to-end encryption.
6. A foreground service keeps the call going behind the map, and its notification offers Return and Hang up. Back and
   Home shrink the call to picture-in-picture, and closing the small window ends the call.
7. When someone calls in a direct message, the Matrix process rings. It shows a call notification with Answer and
   Decline, and on a locked phone the ring screen. Decline sends `m.rtc.decline`. Only Answer joins.

## Where the code is

ODMatrix `main`, all local:

| Commit    | What                                                                                      |
| --------- | ----------------------------------------------------------------------------------------- |
| `79616a0` | `CallWidgets`, `CallService`: the widget driver and its capability grant, with tests      |
| `2575ed4` | `CallActivity`: the call screen, its page and relay; the scan exception                   |
| `1517d48` | `CallForeground`: the foreground service, picture-in-picture, Hang up                     |
| `22d4936` | The Call button and the call screen's PendingIntent (API 21)                              |
| `cfafbf6` | `CallRing` in `:core`: when a call rings, with tests                                      |
| `68bfc7d` | The call mark in Chats and the Join bar (API 22)                                          |
| `4922d59` | `Ringer`, `RingActivity`, `RingReceiver`: the ring, Answer and Decline                    |
| `880203a` | Without Element Call on the deployment, the call screen says so and closes                |
| `46f8b10` | Call notices in the room's timeline                                                       |
| `c71cb16` | `CallAlertsActivity`: notifications and the full-screen ring, offered before a first call |

## The relaxations

Each is something ODMatrix could not do before.

1. **A web engine runs in the plugin's APK.**
   - **Where:** `CallActivity` in the `:call` process. Never in ATAK's process (J1), and never in the Matrix process,
     which holds the session.
   - **The scan:** `gradle/class-scan-exceptions-matrix.txt` lets exactly `CallActivity`, `CallActivity$Page` and
     `CallActivity$Chrome` use `android/webkit/`, and the scan refuses web content anywhere else. The advisory
     `kotlin-forbidden-apis` hook excludes the same one file.
   - **Script:** it runs JavaScript, because Element Call is a script. Lint's `SetJavaScriptEnabled` is suppressed
     there alone.
2. **What the page may load.** The page is built locally and never navigates. The iframe is sandboxed: no top
   navigation, no pop-ups. File and content access, mixed content and new windows are off. Navigation away from Element
   Call's origin is refused, and the camera and microphone go to that origin alone. Safe Browsing (lookups to Google)
   and WebView metrics are off.
3. **A JavaScript interface, `odmatrixCall.postMessage`.** It takes a widget API message as a string and hands it to
   the widget driver; it does nothing else. WebView gives it to every frame. Element Call's is the only other frame,
   and it may send those messages anyway.
4. **New permissions:**
   - the microphone and camera, asked for at the first call (the camera for video only);
   - notifications, for the ongoing call and the ring: asked at the first call, or earlier from Chats (offered once)
     or Settings, through `CallAlertsActivity`, which is not exported;
   - a foreground service of the microphone and camera types;
   - full-screen intents, for the ring on a locked phone.

   `checkCivReleaseManifestSurface` now names each of these and refuses any other.

5. **On the lock screen.** The ring screen shows the caller's name, with Answer and Decline. A call answered there
   shows over the lock screen, as a phone call does. Nothing else of ODMatrix is reachable without unlocking.
6. **The platform serves Element Call at `call.<domain>` (P14).** This is a new web surface. It serves static files
   only: unmodified Element Call, pinned by digest.
7. **Debug builds only:**
   - cleartext to `localhost`;
   - an Element Call address from `local.properties`, which the build refuses unless it is `http://localhost:<port>`.

   This is for testing before P14 runs on a deployment. Release builds know only `https://call.<domain>`.

## What Element Call can do

It holds no Matrix token: the access token never leaves the Matrix process. Through the widget driver it gets, for
the one room it was opened for, only what the SDK lists as Element Call's needs:

- reading and sending the room's call membership state (MatrixRTC);
- reading and sending the call's encryption keys;
- sending the call notice that rings, and delayed events, so that a dropped device leaves the call;
- an OpenID token, which proves the user's identity to the platform's LiveKit token service and nothing else;
- the deployment's LiveKit address.

It cannot read or send messages, change the room, act in another room, or reach the user's keys. `CallWidgetsTest`
checks that a page asking for more gets only that list.

## Threat analysis

- **`call.<domain>` serves hostile script** (a compromised platform web server, or its supply chain).
  - It gets the capabilities above, in the room the user opened, while the call screen is open.
  - It gets the camera and microphone while the call screen is open, which Android's indicators and the ongoing-call
    notification show.
  - It can listen in on that call and spoof the user's part in it. It cannot read chats, send messages, or reach
    another room.
  - _Limit:_ the platform serving Element Call is now as trusted for calls as Synapse is for messages.
- **A hostile room member** sends crafted call events. Element Call parses them in the sandboxed renderer. The
  Matrix process parses the call notice (the SDK) and only reads its sender, time and state to ring.
- **A sandbox escape in WebView's renderer** lands in `:call`. `:call` runs under the plugin's UID, as the Matrix
  process does, so from there it could read the Matrix store.
  - _Limit:_ the separate process isolates memory and crashes, not files.
  - The renderer sandbox is the barrier, and it depends on the handset's WebView being kept up to date.
- **Another app on the handset.** None of `CallActivity`, `CallService`, `CallForeground`, `RingActivity` or
  `RingReceiver` is exported. `CallService` also checks that every caller is the plugin's own UID. Every PendingIntent
  is immutable.
- **A call without the user.** Only the user's tap starts, answers or joins a call: Call, Join, Answer. A ring never
  answers by itself, and the ring screen answers only on its Answer button.
- **An attacker on the network.**
  - Element Call, its LiveKit and the token service use TLS checked against Android's system store.
  - _Limit:_ that is not the Matrix process's pinned roots (B13). A deployment not on Let's Encrypt (P7) would need
    its CA trusted by the system, and is untested.
  - Media is end-to-end encrypted per participant, so the SFU sees none of it.
- **Someone holding the locked phone.** They can see who is calling, and answer or decline, as with any phone. They
  can see the call they answered and its room's name, but nothing else.

## Guards, and where each is enforced

| Guard                                   | Enforced by                                                       | Checked by                        |
| --------------------------------------- | ----------------------------------------------------------------- | --------------------------------- |
| Web content only in the call screen     | Deny scan + `class-scan-exceptions-matrix.txt` (fails if unused)  | `scanClasses`; the scan report    |
| Not in ATAK's process                   | The call screen runs in `:call`; J1's rules unchanged             | `scanClasses` of `:app`           |
| Only Element Call's needs, in one room  | `CallGrant` over `getElementCallRequiredPermissions`              | `CallWidgetsTest`                 |
| No token in the call screen             | The widget driver runs in the Matrix process; messages only cross | Code review; `CallService`'s AIDL |
| Only the plugin reaches its call parts  | Not exported; `CallService`'s UID check; immutable PendingIntents | `checkCivReleaseManifestSurface`  |
| Only these permissions                  | The manifest surface lock names each                              | `checkCivReleaseManifestSurface`  |
| Rings only for a live, unanswered call  | `CallRing`                                                        | `CallRingTest`                    |
| A ring never answers                    | `RingActivity` and the notification join only on Answer           | Emulator test                     |
| Element Call cannot navigate the screen | Sandboxed iframe; `shouldOverrideUrlLoading`                      | Code review                       |

## Tested, and not yet

**Done (emulator, against whole-quail, with Element X on the same emulator as ODMXEMU2):**

- A direct-message video call from ODMatrix. Element X saw it and joined.
- A voice call from Element X, joined from ODMatrix's Join bar.
- A room call through Element Call's lobby, joined by Element X.
- Per-participant keys were exchanged each time.
- Ringing, as a call notification, and as the ring screen on a sleeping, locked phone.
- Decline: Element X showed "Call declined".
- Answer from the ring screen; the call showed over the lock screen.
- The call kept going in picture-in-picture behind the map. Without the foreground service Android froze `:call`
  within a minute and the call dropped.
- Hang up from the notification, from Element Call, and by closing the small window.

**Not yet:**

- An Earpiece/Speaker switch: on the A35 (Q19) WebView played calls on the loudspeaker with no way to change it.
  Bluetooth is untested.
- A call with three or more people needs a third test account or a second device.
- Element Call served by a deployment (P14).
- A deployment not on Let's Encrypt.
- **Android 14 and later** may withhold full-screen intents from this plugin. Without the user's grant (Special app
  access), the ring is a call notification with sound, and the phone does not wake to the ring screen. ODMatrix's
  Settings says so and opens that page.
- If a deployment stops serving Element Call after a call worked, WebView's cached copy can still open and wait at
  "Loading". Hang up ends it.

## Preconditions before production

1. P14 deployed, with its security headers. Built locally (platform `feat/element-call`). Its CSP allows Element
   Call's two inline scripts by hash and `'wasm-unsafe-eval'`, connects only to the deployment's Matrix and LiveKit
   hosts, and admits only the call screen's page as a frame ancestor. The same headers were tried against ODMatrix on
   the emulator: without the hashes Element Call falls back to its guest page; with them a room call ran with no
   refusal. Each Element Call bump needs the hashes recomputed.
2. The owner's review of this write-up (B17).
3. Q19 on a handset.
4. An Element Call bump in the platform, in step with ODMatrix's SDK, at each security release of either.

## How to take it back

- **Without a release:** on a deployment without P14, the call screen says calls are not available yet and closes.
  Nothing else changes.
- **In code:** remove the call files, the AIDL, the manifest entries, `class-scan-exceptions-matrix.txt` and the
  hook's exclusion, and the permissions from the surface lock. The scan then refuses any leftover web view.
