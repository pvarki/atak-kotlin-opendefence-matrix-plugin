# Zero-touch sign-in: security write-up

How ODMatrix signs a user in with no tap, using their TAK certificate, what that adds, and what guards it. The
decisions are [B15](../decisions.md#b15-one-class-in-ataks-process-may-use-ataks-key-carrying-socket-factory) (the
relaxation in ATAK's process) and [B16](../decisions.md#b16-the-platforms-client-session-route) (the platform route,
[platform.md](../platform.md) P3).

**Status:** built in ODMatrix. The platform route (P3) is built but not released. Until a deployment offers it,
ODMatrix's request finds no route (HTTP 404) and the browser sign-in runs instead, so this code changes nothing on a
platform without P3. This write-up awaits security review.

## What it does

When ATAK connects to a deployment's TAK server, as the Deploy App's "Auto import package" leaves it, and ODMatrix is
signed out:

1. ODMatrix's ATAK side makes one HTTPS call to `https://matrix.<domain>/api/v1/clients/session`. It presents the
   user's TAK client certificate through ATAK's own socket factory and sends the device ID the Matrix process asked
   for.
2. matrixrmapi checks that the request came through the platform's edge and verifies the client certificate against
   the platform CA. It takes the callsign from the certificate's CN, finds or creates that MAS user, and mints a MAS
   personal session for the Matrix client API on that one device. It never grants Synapse admin, and the session
   expires after 7 days.
3. The token goes one way, over the binder, into the Matrix process. That process checks the session again, restores
   it, and syncs. A first device sets up cross-signing by itself, as with the browser sign-in.
4. Halfway through the session's life, the Matrix process asks ATAK's side to renew it. matrixrmapi regenerates the
   same session, so the device and its keys stay. At sign-out, ATAK's side asks matrixrmapi to revoke the session.

If any step fails (a platform without P3, no TAK certificate, no connection, a refusal), the browser sign-in starts
instead, once per deployment.

## Where the code is

| Code                                                     | What                                                                        |
| -------------------------------------------------------- | --------------------------------------------------------------------------- |
| `TakKeySockets`, `ZeroTouch`, `ZeroTouchSignIn` (`:app`) | The HTTPS call through ATAK's socket factory, and when to make it           |
| `ClientSessions`, `AutoSignIn` (`:core`)                 | The checks on the route's answer, and when to try which sign-in, with tests |
| `Matrix`, `SessionRecord` (`:matrix`)                    | Adopting, renewing and sealing the session                                  |
| `gradle/class-scan-exceptions-app.txt`                   | The one exception to the deny scan in ATAK's process                        |
| `gradle/class-scan-rules.txt`                            | The class rules that keep every other ATAK route to the key out of reach    |
| python-matrix-rmapi                                      | The route (P3), outside this repository                                     |

## The relaxations

Each is something the system could not do without zero-touch sign-in.

1. **One class in ATAK's process uses ATAK's key-carrying socket factory (J1).**
   - **Where:** `gradle/class-scan-exceptions-app.txt` lets exactly `fi/opendefence/atak/matrix/TakKeySockets` call
     `CertificateManager.getSockFactory` and hold a `CertificateManager$ExtendedSSLSocketFactory`. No other class may;
     the scan refuses it anywhere else, and fails if the exception goes unused.
   - **What the class can do:** layer TLS on a socket, presenting the TAK client key that ATAK's factory selects for
     the connected TAK server.
   - **What it cannot do:** see the key or its password, which stay inside ATAK's factory.
   - **How it is built:** a fresh factory, never ATAK's shared cached one, with strict hostname checks. It trusts
     ATAK's CAs plus ATAK's public-CA set, never the Android system store.
   - **What review sees:** the surface lock shows every external class and method the code uses: the factory,
     sockets, one `HttpsURLConnection`, and JSON.
2. **ATAK's process makes network calls of its own.** Otherwise only the plugin's processes talk to the network. ATAK's
   process makes one HTTPS POST per sign-in, renewal or sign-out.
   - **Host:** always `matrix.<domain>` for the deployment of a _connected_ TAK server.
   - **Path:** fixed.
   - **Answer:** bounded to 16 KiB and checked field by field before use.
3. **A Matrix token passes through ATAK's process.** It moves one way, from matrixrmapi to the Matrix process; it is
   never logged and never stored in ATAK's process.
4. **The platform gets a route that mints Matrix sessions (P3).** It sits in front of matrixrmapi's MAS admin
   credential, which can already mint any session, so it must only be reachable through the platform's edge (P10).
5. **Build-time change:** ODMatrix compiles against Android's legacy Apache HTTP library, which ATAK itself loads at
   runtime, because ATAK's factory extends it. This is compile-only; nothing is bundled.

## Why this design

|       | How                                                                | Verdict                                                                                                                     |
| ----- | ------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------- |
| A+    | Start the browser sign-in by itself                                | Built, and kept as the fallback: one tap, the certificate prompt                                                            |
| **B** | **TAK certificate, from ATAK's process, through ATAK's factory**   | **This.** No tap; nothing new for an attacker who holds the certificate; the key stays in ATAK                              |
| C     | A token in the import package                                      | Refused: the package link can be replayed and is logged                                                                     |
| D     | Deploy App certificate from Android's store, in the Matrix process | Refused: the process that parses everything room members send could then use the user's platform identity, admin for admins |

## Threat analysis

For each attacker: what they start with, and what this design gives them.

- **A stolen TAK certificate and key.** They get a Matrix session for that user. They could already sign in through
  Keycloak, which trusts the same CA and maps the same CN, so this is nothing new. Protecting the TAK certificate's
  distribution is therefore a precondition (P8).
- **Another app on the handset.** It cannot reach `TakKeySockets`, which runs in ATAK's process. Nothing exported
  starts a zero-touch sign-in, and session adoption passes `CallerGate` like every binder call.
- **A room member with hostile content, or a compromised Matrix process.**
  - Such an attacker already holds the Matrix session, and gains nothing new: the TAK key stays in ATAK's process.
  - They can ask ATAK's side to renew. ATAK then returns a token for the same user and device, which they already
    have.
  - They can name a server in that request, but ATAK's side calls only a server whose TAK connection is live
    (`ZeroTouchSignIn.takFor`), so the TAK certificate never goes to a host they choose. _Limit:_ with two deployments
    connected at once, they could get a session on the other deployment, for the same person.
- **An attacker on the network.**
  - The TLS check is strict on hostnames and uses ATAK's CA list.
  - Defeating it needs a certificate for `matrix.<domain>` mis-issued by one of ATAK's public CAs, plus a network
    position. Even then, client authentication does not hand over the key; the attacker sees the device ID and could
    answer with a session of their own making.
  - The Matrix process pins the ISRG roots, so such a session would still only reach the real homeserver.
  - _Limit:_ `TakKeySockets` cannot pin as the Matrix process does, because ATAK's factory has its own trust.
- **A compromised workload in the cluster.** P10 admits only the edge and rasenmaeher to matrixrmapi, and refuses any
  caller without a mesh identity. P3 also requires the edge's identity, and verifies the forwarded certificate itself
  against the platform CA bundle.
- **A legitimate user calling P3 directly.**
  - P3 takes the callsign only from the verified certificate.
  - It refuses service accounts: the platform's bot, and rasenmaeher's identity.
  - It allows the client API scope on one strictly checked device, never Synapse admin; a device ID with a scope
    smuggled in is refused.
  - It renews or revokes only the caller's own session on the caller's own device.
  - It allows 12 sessions per callsign per hour.
- **Revocation.**
  - Revoking a person in Deploy App makes the edge refuse their certificate (OCSP and the platform's validity check),
    so no renewal.
  - The platform deactivates the MAS user, which ends their sessions.
  - A session left behind expires within 7 days.

## Guards, and where each is enforced

| Guard                                           | Enforced by                                                                  | Checked by                                |
| ----------------------------------------------- | ---------------------------------------------------------------------------- | ----------------------------------------- |
| Only `TakKeySockets` touches ATAK's key factory | Deny scan + `class-scan-exceptions-app.txt` (fails if unused)                | `scanProbes` (both ways), the scan report |
| No other ATAK route to the key                  | Class rules: socket factory, HTTP clients, REST framework, `UriFactory.open` | `gradle/class-scan-rules.txt`             |
| Calls go only to the connected deployment       | `ZeroTouchSignIn.takFor`, `ServerName`                                       | Emulator test                             |
| The answer is what it claims                    | `ClientSessions.check` in ATAK's process and again in the Matrix process     | `ClientSessionsTest`                      |
| Only through the platform's edge                | P10, and P3's own check of the edge's identity                               | matrixrmapi's tests                       |
| The callsign is the certificate's               | P3's certificate verification                                                | matrixrmapi's tests                       |
| No admin scope, one device                      | P3's scope check                                                             | matrixrmapi's tests                       |
| Only your own session                           | P3's owner check before renewal and revocation                               | matrixrmapi's tests                       |

## Tested, and not yet

**Done:**

- `:core` unit tests, and each of the scanner's fail-closed paths.
- On an emulator against a test deployment: ATAK's factory gave mutual TLS to `matrix.<domain>`; the deployment,
  which has no P3 yet, answered 404, and ODMatrix fell back to the browser sign-in.

**Not yet**, once P3 runs on a test deployment:

- a session issued, restored and synced;
- cross-signing at the first zero-touch sign-in;
- renewal keeping the device;
- revocation;
- account linking when the same person later signs in to Element X (P2).

## Preconditions before production

1. The platform fixes P8, P10 and P12 deployed.
2. A matrixrmapi release with P3.
3. The deny-scan rules and exception mechanism adopted in the plugin template (P9), with CODEOWNERS on
   `class-scan-exceptions-*.txt`.
4. A security review of this write-up and of P3.
5. The "not yet" tests passed on a test deployment.

## How to take it back

- **Without a release:** a platform without P3 answers 404, and ODMatrix falls back to the browser.
- **In code:** remove `gradle/class-scan-exceptions-app.txt`, `TakKeySockets`, `ZeroTouch`, `ZeroTouchSignIn` and the
  `autoSignIn` wiring. The scan then refuses any leftover use. The Matrix-process half is harmless on its own.
