# Decisions

The design decisions that shape ODMatrix, numbered B1 to B21; code comments cite them by number. Each says what was
decided, why, and what was not chosen. A change to any of them is a change to this file, reviewed like code.

## B1. Matrix runs on the device, in the plugin's own process

ODMatrix is a full Matrix client on the handset, not a bridge on the server. matrix-rust-sdk is UniFFI over JNA with a
native library, so it needs reflection and native loading, which the deny scan refuses in ATAK's process, and rightly:
the SDK parses untrusted remote input, and would sit next to the TAK key and positions. So the SDK runs in the plugin
APK's own process behind a signer-checked binder ([architecture.md](architecture.md)).

**Not chosen:** a server-side bridge, which would hold every user's messages and keys on the server and break
end-to-end encryption.

## B2. Scope

Everyday tactical chat beside the map, on the same account as Element X: rooms, direct messages, text, reactions,
threads, voice messages, images, files, end-to-end encryption, calls, and making and running rooms in the deployment's
space. It also covers polls, video, live locations and map overlays ([features.md](features.md)).

**Stays in Element X:** spaces themselves, rooms outside the deployment's space, and account, device and security
settings beyond ODMatrix's own.

## B3. Sign-in

Zero-touch sign-in with the TAK certificate where the platform supports it
([security/zero-touch-sign-in.md](security/zero-touch-sign-in.md)), and the browser sign-in through MAS and Keycloak
(one or two taps) everywhere else. The browser sign-in is also the fallback when zero-touch sign-in fails.

**Not chosen:** handing the TAK key to the Matrix process, which would move the key out of ATAK's process; or a Matrix
token in the data package, whose link can be replayed.

## B4. One verification per new device

A user's first device sets up cross-signing by itself and shows the recovery key once. A later device needs one
verification: the recovery key, or an emoji comparison with another device.

**Not chosen:** the server holding users' recovery keys to skip verification, which defeats end-to-end encryption.

## B5. Location on messages is on by default

Location goes with every message in every room where the location rules allow it, direct messages included, and the
user switches it per room ([features.md](features.md), Location on messages). B21 says which rooms allow it.

## B6. Dependencies

`org.matrix.rustcomponents:sdk-android`, JNA, kotlinx-coroutines-core and `org.jetbrains:annotations`, with
kotlin-stdlib bundled in `:matrix` only. Exact versions, with dependency verification. Native code for `arm64-v8a`
only, which ATAK handsets use; armv7 devices are left out to keep the APK small (the SDK is about 26 MB per ABI). No
Jetpack Compose. Every new runtime dependency is a decision of its own.

## B7. Map items and live locations only from the user's own homeserver

CoT and live locations are taken only from senders on the user's own homeserver, the one in their Matrix ID (the
deployment's, or the server chosen under B20), with a type allow-list.
The platform's Synapse may federate (its default allows every server), and this rule holds either way.

## B8. Event namespace

ODMatrix's own event content uses the `fi.opendefence.*` namespace (`fi.opendefence.location`,
`fi.opendefence.cot`). Element X ignores keys it does not know.

## B9. No AGPL code

ODMatrix contains no AGPL code. Element X, Compound and Element Call are AGPL-3.0: ODMatrix offers features similar
to Element X's, and the platform serves Element Call, which is never bundled ([licensing.md](licensing.md)). ODMatrix's own licence
is the Mozilla Public License 2.0 ([LICENSE](../LICENSE)).

## B10. Calls in ODMatrix

Calls are made in ODMatrix itself, not handed off to Element X. The engine is B17.

## B11. Every ATAK line, from one source tree

ODMatrix is built for the ATAK lines in `gradle/atak-lines.txt`: 5.6 (the line Google Play ships) and the newer lines
listed there, every line from `main`. `atakVersion` picks the line. Code uses the API every line shares; code that only
one line needs goes in `app/src/atak<major.minor>/kotlin`. Each line is its own build and TPP submission, made from the
same release tag (README, Release).

**Not chosen:** a branch per line, which needs a merge and a tag per line for every release.

## B12. How the plugin's process gets its own rules

One APK. The deny scan covers every class reachable from ATAK's entry point (`plugin.xml`) and stays a hard stop
there. `:matrix`, which runs in the plugin's own process, gets its own allow-list, and the guard that keeps libraries
ATAK ships out of the APK exempts only the exact coordinates `:matrix` bundles. Changes to either need review.

## B13. TLS trust for Matrix traffic

The Matrix process pins the ISRG roots, which ship in the APK, and never uses the Android system store. A deployment
not on Let's Encrypt would deliver its CA as a preference in the data package ([platform.md](platform.md), P7). ATAK's
side would read that public preference and hand it to the Matrix process without touching ATAK's trust store. That
reading is not built.

**Why:** the SDK's default verifier needs native platform glue that is not published on Maven Central, and pinning is
stricter anyway.

## B14. Who has power in a room a user makes

The creator alone. Copying the space's admins into each new room would leave a demoted admin with power in those rooms
that nobody could take back.

The request names no user. Up to room version 11 the server's default `users` map already holds the creator at 100. In
version 12 the creator has the top level from the creation itself, and an entry for them is refused. Version 12 creators
are in no map, so the pane reads their level as unlimited.

Known limit: in version 12 the pane's events map sets `m.room.tombstone` to 100, below Synapse's default of 150. An
admin of a room the pane made can therefore upgrade it and become creator of the new room.

## B15. One class in ATAK's process may use ATAK's key-carrying socket factory

`TakKeySockets` makes the zero-touch sign-in's HTTPS call to `matrix.<domain>` of a connected TAK server through
ATAK's own socket factory, so the plugin never holds the key or its password. It is the only exception to the deny
scan in ATAK's process, listed in `gradle/class-scan-exceptions-app.txt`
([security/zero-touch-sign-in.md](security/zero-touch-sign-in.md)).

**Not chosen:** making the browser sign-in tap-free with a device-owner MDM, which only some fleets have.

## B16. The platform's client-session route

matrixrmapi mints a MAS session for the verified certificate's callsign: the Matrix client API on one device, for 7
days, renewable and revocable, never Synapse admin ([platform.md](platform.md), P3).

## B17. The call engine: Element Call, served by the platform

The same call app Element X uses, so calls work with Element X users from the start. The platform serves it unmodified
([platform.md](platform.md), P14); ODMatrix shows it in its own `:call` process, with one scan exception for its web
view, and the Matrix process answers it through the SDK's widget driver ([security/calls.md](security/calls.md)).

**Not chosen:** a native LiveKit client, which means new dependencies and ODMatrix's own MatrixRTC and key exchange to
keep in step with Element Call; or handing calls to Element X.

## B18. No androidx.webkit

The call screen hosts Element Call in an iframe of its own page, which needs only the framework's WebView APIs, so
androidx.webkit is not a dependency.

## B19. Received map files: overlays only

KML, KMZ and GPX, checked in the Matrix process, confirmed per file, and imported through ATAK's own overlay importers
([features.md](features.md), Map overlays).

**Not chosen:** data packages unpacked and filtered, because ATAK's importer would also take settings, certificates
and apps from them; or nothing at all on the map.

## B20. Another Matrix server

The user may sign in to another Matrix server instead of the deployment's: offered by itself where the deployment has
no Matrix (no `tak.<domain>` connection, or no Matrix discovery at `<domain>` or `synapse.<domain>`), otherwise from
Settings after a sign-out. The server is the one typed, with no fallback; the sign-in is the same browser OAuth, with
the same trust (B13) and never zero-touch. The rules that keep to the user's own homeserver, the one in their Matrix
ID (B7, B21), then keep to that server: its users count as the user's own. ATAK's contacts still map to the
deployment's server name. A session on another server offers no calls. To offer another server before any tap,
ODMatrix checks, with no tap, whether the deployment serves Matrix discovery at `<domain>` or `synapse.<domain>`
(docs/architecture.md, Finding the homeserver). There is no deployment space there: rooms come only from invitations,
and direct chats work as everywhere.

**Not chosen:** password sign-in, which would pass a password through ODMatrix; or the Android system store for other
servers, which B13 refuses.

## B21. Servers that see the user's position

The user's position goes only into end-to-end encrypted rooms. A setting, "Servers that see your position", lists the
servers whose members may see it. The default is `*`, every server, and the user's own homeserver, the one in their
Matrix ID (B20), always counts. Members who are joined or invited count. Those who left, were banned or only knock do
not. The rule is checked while a room is open and again at every send, and a refusal says its reason: not encrypted, a
named server that is not on the list, or still checking.

**Why every server by default:** federated rooms with allied deployments are normal use, and encryption already keeps
the position from the servers that carry the room but have no member in it. The risk the user accepts with `*` is that
the admin of any server with a member in the room can add a device to that member's account. That device receives the
room keys, and so the positions. Narrowing the list in Settings keeps positions to the named servers.

**Not chosen:** the user's own server only by default, which refused positions in every federated room, and no rule
beyond encryption, which leaves no way to narrow it.

Incoming map items and live locations stay own-server only (B7).
