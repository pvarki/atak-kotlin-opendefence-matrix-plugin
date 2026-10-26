# Changes outside this repository

What ODMatrix needs from the rest of the OpenDefence stack, numbered P1 to P14; code comments cite them by number.
None of these is part of the plugin's release, but some features depend on them.

| #   | Where                                                      | Change                                                                                                                                                                                                                                                                         | Needed for                        | State               |
| --- | ---------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------- | ------------------- |
| P1  | docker-atak-server, opendefence-platform `k8s/app-tak`     | Ship the TPP-signed APK and a regenerated `product.infz` under `update/<ATAK baseline>/`, bump the TAK image tag, and add `shouldLoad-fi.opendefence.atak.matrix=true` to `TAK_defaults.pref` so that ATAK loads the plugin once installed                                     | Installing from the update server | Open, at release    |
| P2  | docker-mas-server                                          | Take the MAS username from Keycloak's `preferred_username`, so a first sign-in skips "Create account"; allow ODMatrix as a native OAuth client; link a user made by P3 to their Keycloak account at their first browser sign-in                                                | Fewer taps; zero-touch sign-in    | Open                |
| P3  | python-matrix-rmapi                                        | `POST /api/v1/clients/session` behind mutual TLS: mints a MAS personal session for the verified certificate's callsign, for the Matrix client API on one device, expiring after 7 days, renewable and revocable, never Synapse admin; refuses service identities; rate-limited | Zero-touch sign-in                | Built, not released |
| P5  | opendefence-platform `k8s/app-matrix`                      | Optional: enable QR sign-in (MSC4108), so Element X on another device can sign ODMatrix in and verify it with one scan                                                                                                                                                         | QR sign-in                        | Optional            |
| P6  | opendefence-platform, Keycloak configuration               | Turn off the X.509 authenticator's confirmation page for the browser flow, so a certificate sign-in needs no extra "Continue"                                                                                                                                                  | One tap fewer at sign-in          | Open                |
| P7  | python-tak-rmapi                                           | For deployments not on Let's Encrypt: put the deployment CA, as PEM, into the data package's `TAK_defaults.pref` as `odmatrix_trust_ca` (ODMatrix's side is not built yet either; [decisions.md](decisions.md) B13)                                                            | Deployments with a private CA     | Open                |
| P8  | python-tak-rmapi                                           | Security fixes to the data-package routes and links, tracked privately in that repository                                                                                                                                                                                      | Zero-touch sign-in, in production | Open                |
| P9  | atak-kotlin-opendefence-plugin-template                    | The deny scan's class rules for ATAK's key-carrying clients, and per-class exceptions, for every plugin (ODMatrix already has both)                                                                                                                                            | Every plugin                      | Built, not merged   |
| P10 | python-matrix-rmapi, opendefence-platform `k8s/app-matrix` | Accept API calls only from Traefik and rasenmaeher's mesh identities: a Linkerd policy on the API port, `MTLS_REQUIRE_L5D`, libpvarki 2.4 or later                                                                                                                             | Zero-touch sign-in, in production | Built, not released |
| P11 | opendefence-platform `k8s/app-matrix`                      | Give Synapse only its own secret, separate from MAS's admin credential                                                                                                                                                                                                         | Hardening                         | Open                |
| P12 | opendefence-platform logging, python-tak-rmapi             | Keep bearer links and user identifiers out of logs; authenticate access to the log store                                                                                                                                                                                       | Zero-touch sign-in, in production | Open                |
| P13 | python-matrix-rmapi                                        | Add user rooms to the deployment's space through the platform's bot, so that ordinary members do not need power over the space                                                                                                                                                 | Hardening                         | Open                |
| P14 | opendefence-platform, new `k8s/element-call`               | Serve Element Call's web app, unmodified (AGPL-3.0), pinned by digest (below)                                                                                                                                                                                                  | Calls                             | Built, not deployed |

There is no P4: it was a note for another project's plan.

## P14: Element Call on the platform

The platform already runs Element Call's backend at `matrix-rtc.<domain>` (LiveKit and its token service), which
Element X uses with the copy of Element Call it embeds. ODMatrix cannot embed Element Call, which is AGPL-3.0
([licensing.md](licensing.md)), so the platform serves it:

- static files from the upstream image, pinned by digest, and a `config.json` naming the deployment's homeserver and
  LiveKit;
- a Content Security Policy that allows Element Call's two inline scripts by hash and `'wasm-unsafe-eval'`, connects
  only to the deployment's Matrix and LiveKit hosts, and admits only ODMatrix's call page as a frame ancestor. Each
  Element Call update needs the hashes recomputed.

**Open: the host name.** ODMatrix's release builds load `https://call.<domain>/room`. A new `call.<domain>` needs a DNS
record on every deployment, which is provisioned outside the platform repository, and a name on the deployment's
public certificate. The alternative is the root of `matrix-rtc.<domain>`, beside LiveKit's paths, which needs no DNS
or certificate change; ODMatrix's address would follow.

Until a deployment serves Element Call, ODMatrix's call screen says calls are not available and closes. Debug builds
can load a copy from the developer's machine instead ([development.md](development.md)).
