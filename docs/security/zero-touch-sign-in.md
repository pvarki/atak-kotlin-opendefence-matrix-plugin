# Zero-touch sign-in: security write-up

PLAN.md S12; decisions B15 (the J1 relaxation) and B16 (P3). Written 2026-10-16.

**Status:** built and committed locally in four repos; nothing is pushed or deployed. It waits for the owner's security
review and for the platform preconditions below. Until P3 is deployed, ODMatrix finds no route (HTTP 404) and falls back
to the browser sign-in, so shipping this code changes nothing on today's platform.

## What it does

When ATAK first connects to a deployment's TAK server, as the Deploy App's "Auto import package" leaves it:

1. ODMatrix's ATAK side makes one HTTPS call to `https://matrix.<domain>/api/v1/clients/session`. It presents the
   user's TAK client certificate through ATAK's own socket factory and sends the device ID the Matrix process asked
   for.
2. matrixrmapi checks that the request came through Traefik and verifies the client certificate against the platform
   CA. It takes the callsign from the certificate's CN, finds or creates that MAS user, and mints a MAS personal session
   for the Matrix client API on that one device. It never grants Synapse admin, and the session expires after 7 days.
3. The token goes one way, over the binder, into the Matrix process. That process checks the session again, restores
   it, and syncs. A first device sets up cross-signing by itself, as with the browser sign-in.
4. Halfway through the session's life, the Matrix process asks ATAK's side to renew it. matrixrmapi regenerates the
   same session, so the device and its keys stay. At sign-out, ATAK's side asks matrixrmapi to revoke the session.

If any step fails (an older platform, no TAK certificate, no connection, a refusal), the pane falls back to the browser
sign-in (A+), once per deployment.

## Where the code is

| Repo, local branch                                              | Commits                                           | What                                                                                                  |
| --------------------------------------------------------------- | ------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| atak-opendefence-matrix-plugin, `main`                          | `8a99b66` `a9e8394`                               | The scanner takes reviewed per-class exceptions; ATAK's key-carrying clients are denied               |
|                                                                 | `427601b` `fa7b068` `84f6e0e`                     | Session checks in `:core`, adoption and renewal in `:matrix`, `TakKeySockets` + `ZeroTouch` in `:app` |
| atak-kotlin-opendefence-plugin-template, `feat/scan-exceptions` | `1b0a7b3` `9c8cb17` `7d1ef9d`                     | The same scanner change and rules, for every plugin (P9)                                              |
| python-matrix-rmapi, `feat/client-session`                      | `a36446e` `e0c0c21` `fb19e9e` `1a5b086` `2886b43` | libpvarki 2.4; certificate check; MAS calls; the session and revoke routes (P3)                       |
| opendefence-platform, `feat/matrix-client-session`              | `bd098a4` `6e3c7a3`                               | Linkerd policy on matrixrmapi's port and `MTLS_REQUIRE_L5D` (issue 01); `TRAEFIK_IDENTITY`            |

## The relaxations

Each is something the system could not do before.

1. **One class in ATAK's process uses ATAK's key-carrying socket factory (J1).**
   - **Where:** `gradle/class-scan-exceptions-app.txt` lets exactly `fi/opendefence/atak/matrix/TakKeySockets` call
     `CertificateManager.getSockFactory` and hold a `CertificateManager$ExtendedSSLSocketFactory`. No other class may;
     the scan refuses it anywhere else.
   - **What the class can do:** layer TLS on a socket, presenting the TAK client key that ATAK's factory selects for
     the connected TAK server.
   - **What it cannot do:** see the key or its password, which stay inside ATAK's factory.
   - **How it is built:** a fresh factory, never ATAK's shared cached one, with strict hostname checks. It trusts
     ATAK's CAs plus ATAK's public-CA set, never the Android system store.
   - **What review sees:** the surface lock shows every external class and method the new code uses: the factory,
     sockets, one `HttpsURLConnection`, and JSON.
2. **ATAK's process makes network calls of its own.** Until now only the Matrix process talked to the network. Now
   ATAK's process makes one HTTPS POST per sign-in, renewal or sign-out.
   - **Host:** always `matrix.<domain>` for the deployment of a _connected_ TAK server.
   - **Path:** fixed.
   - **Answer:** bounded to 16 KiB and checked field by field before use.
3. **A Matrix token passes through ATAK's process.** It moves one way, from matrixrmapi to the Matrix process; it is
   never logged and never stored in ATAK's process. PLAN.md §5 always allowed this "in B only".
4. **The platform gets a route that mints Matrix sessions (P3).** It sits in front of matrixrmapi's MAS admin
   credential, which can already mint any session (crown jewel JP). The route exists only behind issue 01's fix.
5. **Build-time changes.**
   - ODMatrix compiles against Android's legacy Apache library, which ATAK itself loads at runtime: ATAK's factory
     extends it. This is compile only; nothing is bundled.
   - matrixrmapi declares `cryptography` directly. It was already in the lock as a transitive dependency. The owner
     approves dependencies.

## Why this design, of the four

|       | How                                                              | Verdict                                                                                                                     |
| ----- | ---------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| A+    | Start the browser sign-in by itself                              | Built (`86a8f28`) and kept as the fallback; 1 tap, the certificate prompt                                                   |
| **B** | **TAK certificate, from ATAK's process, through ATAK's factory** | **This.** No tap; nothing new for an attacker who holds the certificate; the key stays in ATAK                              |
| C     | A token in the import package                                    | Refused: the package link is replayable for 300 s and logged (issue 04)                                                     |
| D     | Deploy App certificate from KeyChain, in the Matrix process      | Refused: the process that parses everything room members send could then use the user's platform identity, admin for admins |

## Threat analysis

For each attacker: what they start with, and what this design gives them.

- **A stolen TAK certificate and key.** They get a Matrix session for that user. They could already sign in through
  Keycloak, which trusts the same CA and maps the same CN, so this is nothing new.
  - The theft is the problem, and issue 03 makes it easy today: any enrolled user who learns another's UUID can fetch
    that user's p12.
  - **Precondition: fix issues 03 and 04 first.**
- **Another app on the handset.** It cannot reach `TakKeySockets`, which runs in ATAK's process. Nothing exported
  starts a zero-touch sign-in, and `adoptSession` passes CallerGate like every binder call.
- **A room member with hostile content, or a compromised Matrix process.**
  - Today such an attacker holds the Matrix session. They gain nothing new, because the TAK key stays in ATAK's
    process.
  - They can ask ATAK's side to renew. ATAK then returns a token for the same user and device, which they already
    have.
  - They can name a server in that request, but ATAK's side calls only a server whose TAK connection is live
    (`ZeroTouchSignIn.takFor`). So the TAK certificate never goes to a host they choose. _Limit:_ with two deployments
    connected at once, they could get a session on the other deployment, for the same person.
- **An attacker on the network.**
  - The TLS check is strict on hostnames and uses ATAK's CA list.
  - Defeating it needs a certificate for `matrix.<domain>` mis-issued by one of ATAK's public CAs, plus a network
    position. Even then, client authentication does not hand over the key; the attacker sees the device ID and could
    answer with a session of their own making.
  - The Matrix process pins the ISRG roots, so such a session would still only reach the real homeserver.
  - _Limit:_ `TakKeySockets` cannot pin as the Matrix process does, because ATAK's factory has its own trust.
- **A compromised pod in the cluster.**
  - Issue 01's Linkerd policy admits only Traefik and rmapi to matrixrmapi, and `MTLS_REQUIRE_L5D` refuses any caller
    without a mesh identity.
  - P3 also requires Traefik's mesh identity, and verifies the forwarded leaf itself against the platform CA bundle.
  - Header injection does not work (crown-jewel path PI).
- **A malicious P3 caller who is a legitimate user.**
  - P3 takes the callsign only from the verified leaf.
  - It refuses service accounts: the platform bot, and rasenmaeher's CN.
  - It allows the client API scope on one strictly checked device, never Synapse admin. A device ID with a scope
    smuggled in is refused, which is tested.
  - It renews or revokes only the caller's own session on the caller's own device. Another person's session ID is
    refused, which is tested.
  - It allows 12 sessions per callsign per hour, counted per worker.
- **Revocation.**
  - Revoking a person in Deploy App makes the edge refuse their certificate (`callsign-validity`, OCSP), so no
    renewal.
  - `/users/revoked` deactivates the MAS user, which ends their sessions.
  - A session left behind expires within 7 days.

## Guards, and where each is enforced

| Guard                                           | Enforced by                                                                  | Checked by                                   |
| ----------------------------------------------- | ---------------------------------------------------------------------------- | -------------------------------------------- |
| Only `TakKeySockets` touches ATAK's key factory | Deny scan + `class-scan-exceptions-app.txt` (fails if unused)                | `scanProbes` (both ways), the scan report    |
| No other ATAK route to the key                  | Class rules: socket factory, HTTP clients, REST framework, `UriFactory.open` | Template and ODMatrix rules                  |
| Calls go only to the connected deployment       | `ZeroTouchSignIn.takFor`, `ServerName`                                       | Emulator test (Q13)                          |
| The answer is what it claims                    | `ClientSessions.check` in ATAK's process and again in the Matrix process     | `ClientSessionsTest`                         |
| Only through the edge                           | Linkerd policy, `MTLS_REQUIRE_L5D`, P3's Traefik-identity check              | matrixrmapi tests; manifests                 |
| The callsign is the certificate's               | `CertVerifier` (webpki, clientAuth EKU, one CN)                              | `test_identity.py`                           |
| No admin scope, one device                      | `client_scope`                                                               | `test_mas_admin.py`, `test_clientsession.py` |
| Only your own session                           | P3's owner check before regenerate and revoke                                | `test_clientsession.py`                      |

## Tested, and not yet

**Done:**

- `:core` unit tests.
- matrixrmapi: 123 tests, 72 % coverage, mypy, bandit.
- The scanner's fail-closed paths, each one.
- ODMatrix's full gate.
- On the emulator against whole-quail:
  - ATAK's factory gave mutual TLS to `matrix.<domain>`, and the deployed platform answered 404 (Q13: yes).
  - Zero-touch then fell back to the browser path.

**Not yet** (S12a, once P3 is deployed to a test deployment):

- issue, restore and sync;
- cross-signing at the first zero-touch sign-in;
- renewal keeping the device (Q12: MAS's `regenerate` keeps the session, per its source);
- revoke;
- account linking when the same person later signs in to Element X (Q14).

## Preconditions before production

1. Issues 03 and 04 fixed in takrmapi (p12 routes, bearer links and UUIDs in logs), and issue 05 (logs readable).
2. Issue 01 deployed with a matrixrmapi release that has P3, and libpvarki 2.4.
3. The template's rules and exception mechanism adopted (P9), and CODEOWNERS on `class-scan-exceptions-*.txt` at
   harness adoption.
4. The owner's security review of this write-up (B15) and of P3 (B16).
5. S12a passed on a test deployment.

## How to take it back

- **Without a release:** a platform without P3 answers 404, and ODMatrix falls back to the browser.
- **In code:** remove `gradle/class-scan-exceptions-app.txt`, `TakKeySockets`, `ZeroTouch`, `ZeroTouchSignIn` and the
  `autoSignIn` wiring. The scan then refuses any leftover use. The Matrix-process half is harmless on its own.
