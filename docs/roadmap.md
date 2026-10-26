# Roadmap

Where ODMatrix stands, and what is open. What is built is described in [features.md](features.md).

## Status

Every feature in [features.md](features.md) is built and tested on an emulator against a test deployment, with
Element X on a second account. Nothing is released yet. Calls wait for a deployment that serves Element Call
([platform.md](platform.md), P14), and zero-touch sign-in for the platform's client-session route (P3).

## Before the first release

1. **Check the TAK.gov ATAK-CIV's signer.** Release builds admit only ATAK signed by the production key of the Google
   Play build (`ATAK_SIGNERS` in `matrix/build.gradle.kts`). If the TAK.gov download is signed by another key, add its
   SHA-256 there; otherwise a release build loads in that ATAK but cannot reach the Matrix process.
2. **TAK.gov Third-Party Pipeline.** Submit the source archive of a tag (README, Release). Still to learn from the
   first submission: whether TPP accepts a plugin that ships a prebuilt native library (the Matrix SDK), whether its
   build hosts can fetch the dependencies under strict verification, and which build mode it uses.
3. **ODMatrix's own licence**, and a LICENSE file with it.
4. **Security reviews** of [security/calls.md](security/calls.md) and
   [security/zero-touch-sign-in.md](security/zero-touch-sign-in.md).
5. **The update server** (P1): ship the signed APK there, and check whether `shouldLoad-<package>` in
   `TAK_defaults.pref` loads a newly installed plugin without ATAK's "Load plugin" prompt.
6. **Tests with people:** a hallway test with three to five operators on a handset (send a text, a photo and a voice
   message; open a direct message from a map contact; share a marker; count taps and time), then a field test.
7. **Long-running sync:** eight hours with ATAK in the background, for battery, data use and whether the Matrix
   process survives.

## Open work

| Area      | What                                                                                                                         |
| --------- | ---------------------------------------------------------------------------------------------------------------------------- |
| Calls     | An Earpiece/Speaker switch (WebView plays calls on the loudspeaker only); Bluetooth; calls with three or more people         |
| Calls     | The platform's host name for Element Call ([platform.md](platform.md), P14)                                                  |
| Sign-in   | Zero-touch sign-in end to end once P3 runs on a test deployment; QR sign-in (P5); fewer taps in the browser sign-in (P2, P6) |
| TLS       | Read the deployment CA from the data package, for deployments not on Let's Encrypt ([decisions.md](decisions.md), B13; P7)   |
| Media     | Download photos and files automatically on Wi-Fi; a drawn waveform for voice messages                                        |
| Threads   | A list of a room's threads; thread notifications apart from the room's                                                       |
| Map items | Who shared an item is kept in memory only, so after ATAK restarts only a new item can come in from Matrix                    |
| Map items | Send to… from a drawing's centre marker, which ATAK shows as a separate item; today the drawing's outline must be tapped     |
| Element X | An "Open in Element X" action for what ODMatrix does not do                                                                  |
| ATAK      | The 5.8 line's first tag on `atak-5.8` (README, Release); ATAK 5.7 is not built                                              |
| ATAK      | When ATAK 5.6 is dropped, move `TakKeySockets` to 5.8's `getSockFactory2`, its scan exception with it                        |

## Risks

- **Security fixes are slow to reach users:** a fix in the Rust SDK reaches them only after a TPP round trip.
- **SDK churn:** `sdk-android` releases about weekly; ODMatrix pins it and updates deliberately, re-checking notices.
- **Missed messages:** if Android kills the plugin's process, nothing syncs until ATAK binds it again; there is no
  push.
- **Callsign changes:** a new callsign means a new Matrix account on the platform.
- **Older handsets:** shipping `arm64-v8a` only leaves armv7 devices out.
