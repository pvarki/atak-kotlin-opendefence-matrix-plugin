# Development

Setup and commands are in [README.md](../README.md) and [AGENTS.md](../AGENTS.md). This page is the working knowledge
for running and testing ODMatrix on a device.

## What a test setup needs

- **A test deployment** of the OpenDefence platform, which the device is enrolled in through the Deploy App, with
  "Auto import package" run, so that ATAK is connected to `tak.<domain>`. ODMatrix finds its Matrix server from that
  connection.
- **Developer ATAK** of the line you built (`atak.apk` in that SDK's folder), because debug builds are signed with the
  SDK's development key, which only developer ATAK accepts, and a plugin loads only in the ATAK line it was built for.
  Never put a debug build on an operational device.
- **A second test account**, signed in to Element X, to send from the other side: messages, calls, polls, live
  locations, files. Element X can run on the same emulator or handset.

## The loop

- Build `./gradlew :app:assembleCivDebug` and `adb install -r` the APK. ATAK asks "Load plugin"; OK reloads the plugin
  in place, and the Matrix process restores its session by itself.
- Quit ATAK through its own Quit. A force-stop makes ATAK skip plugins on its next start.
- The plugin logs under the tag `OdMatrix`; the SDK's own logging is off, because it would print tokens.
- To see the pane on its side, use ATAK's Orientation tool: ATAK keeps portrait by default.

## Emulators

- Use an arm64 image (the native library is `arm64-v8a` only), API 28 or later.
- Developer ATAK crashes with "No config chosen" until an empty `/sdcard/atak/opengl.broken` exists.
- Grant storage: `adb shell appops set --uid com.atakmap.app.civ MANAGE_EXTERNAL_STORAGE allow`.
- Map items for tests can be put on the emulator's own map, without touching a server, by sending CoT XML to ATAK's
  local UDP input from the device: `adb shell 'nc -u 127.0.0.1 4242 < item.xml'`.

## Calls before the deployment serves Element Call

Debug builds can load Element Call from the developer's machine:

1. Serve an Element Call release build on `localhost`, with any static server that answers unknown paths with
   `index.html`, and a `config.json` naming the test deployment's homeserver.
2. Forward the port to the device: `adb reverse tcp:8088 tcp:8088`.
3. In `local.properties`: `odmatrix.elementCallUrl=http://localhost:8088`. The build refuses any other form.

`localhost` counts as a secure context, so the camera and microphone work. Release builds ignore the setting and use
only `https://call.<domain>`.

## Shared handsets

A test handset may be shared with other plugins' tests. Agree on its use before installing, and leave volumes and
settings as found.
