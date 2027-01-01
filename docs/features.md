# Features

What ODMatrix does, feature by feature, as built. Each section names the rules that guard it; the screens are in
[ux.md](ux.md), where each part runs in [architecture.md](architecture.md), and the reasons in
[decisions.md](decisions.md). Open work is in [roadmap.md](roadmap.md).

ODMatrix aims at features similar to Element X's: where a feature exists in both, ODMatrix behaves the same way on
the wire, so the two clients work together on one account and in one room.

## Sign-in

- **Where the server comes from:** the TAK server ATAK is connected to, as the Deploy App's "Auto import package"
  leaves it. `tak.<domain>` gives the Matrix server name `<domain>`, and its `.well-known` the homeserver; the
  browser sign-in also asks `synapse.<domain>` where `<domain>` serves no Matrix discovery, as on docker-compose
  deployments ([architecture.md](architecture.md#finding-the-homeserver)). There is no server field for the
  deployment's server. Nothing is read from the data package.
- **The browser sign-in:** OAuth 2.0 through MAS in the system browser (never an embedded browser, RFC 8252). MAS
  sends the browser to Keycloak, which takes the Deploy App certificate from Android's credential store. The redirect
  `fi.opendefence.atak.matrix:/callback` lands in `LoginActivity` in the Matrix process, which finishes sign-in,
  starts sync and brings ATAK back. When ATAK connects and ODMatrix is signed out, it never opens the browser by
  itself: the pane offers "Sign in", and a notification says so once; a tap opens the pane.
- **Zero-touch sign-in** with the TAK certificate, where the platform supports it: see [Zero-touch
  sign-in](#zero-touch-sign-in).
- **Another server:** where the deployment has no Matrix (no `tak.<domain>` connection, or no Matrix discovery at
  `<domain>` or `synapse.<domain>`), the sign-in card asks for a server address; otherwise Settings offers "Sign in to
  another server" after a sign-out. The address is used as typed (a host name, or `https://` and a host name), with the
  same browser sign-in and trust, and never zero-touch (B20). A server without browser sign-in is named as such. Calls
  are not offered there. There is no deployment space there: rooms come only from invitations, and direct chats work as
  everywhere.
- **Restore:** the session is sealed in the Matrix process's private storage, and comes back without a sign-in when
  the process restarts. MAS's short-lived access tokens are refreshed by the SDK and resealed.
- **Sign-out** ends a call in progress and the session at the server, and wipes the session, the stores and the call
  screen's page data on the device.
- **The device's name** at MAS comes from the User-Agent, which names the plugin and the handset model.

## Encryption and verification

- **The first device** of a user sets up their cross-signing identity by itself. Settings, not the chats' banner, says
  when no recovery key is saved; the security screen creates one and shows it once, or the user sets one up in
  Element X.
- **A later device** (ODMatrix after Element X, or after a sign-out) asks to be verified: with the recovery key, which
  also restores the key backup, or by comparing emojis with another of the user's devices. An incoming verification
  request from another device shows in the pane.
- **The security screen** runs in the Matrix process, is not exported, opens only through a PendingIntent, and is
  blanked in screenshots and recent apps. ATAK's side sees only states, never a key. It floats over the map as a card
  in the pane's colours under an OD Matrix header, says why a device needs verifying (a new sign-in, a new server),
  and always offers _Close_.
- **Messages waiting for keys** say so in plain words. Message info names the sender device's trust in words.
- **SDK logging is off**: the SDK's own logs would print tokens.

## Chat list

- The user's rooms and direct messages, with the latest message, the time, unread counts and mentions. Invites show
  as "Invites you"; opening one joins.
- **Order:** by name, as the user's language sorts words, by default. The Channels search and ATAK's Settings offer the
  order, A–Z or Recent (the server's order, by latest activity), remembered on the device.
- **Unread out of view:** while a chat with unread messages or an invite is scrolled out of view, a "New messages"
  pill at that edge says so; a tap scrolls to the nearest one. A row counts as seen while its middle shows.
- **More rooms:** rooms of the deployment's space that the user may join show below, by name, with Join.
- **The header:** search, Chat (a new room or a direct chat), Call (pick someone, then Voice or Video), Settings.
- **Calls in progress** show on their room's row.

`ChatOrder` in `:core` holds the order and the out-of-view rule.

## Rooms and messages

- **Text** with replies (with a quote), edits ("edited"), deletion (a second tap confirms), reactions, copy, typing
  notices, read receipts ("Read by" on the newest own message, and per message in Info), day dividers, and older
  messages as the user scrolls up.
- **Mentions** read as the person's display name. Bodies show as plain text; links and mentions are styled by
  ODMatrix's own code. `formatted_body` (HTML) is never rendered.
- **A tap on a message** opens its card: reactions, then one action per row (reply, reply in thread, copy, edit,
  delete, Retry for a message the server refused, Show on map, Info). Info names the sender, the time, whether it was
  edited, the sender's trust, and who has read it.
- **Swipe right** on a message to reply to it.
- **People** appear by the display name MAS gives them. The platform ends it with the deployment's name, the first
  label of the server name. For a person on the user's own server that word is dropped, and a name from another server
  keeps it (core `DisplayName`). Map labels stay as ATAK shows them.
- **Direct messages** start from New message (the server's user directory), from the Call button, or from a TAK
  contact on the map ([Messaging from the map](#messaging-from-the-map)). An existing direct chat is reused; a new
  one is encrypted.

## Room management

ODMatrix makes and runs rooms in the deployment's space; spaces themselves, and rooms outside the deployment's
space, stay in Element X.

- **New room:** a name and an optional topic. The room is encrypted, lets anyone in the space join, shows members the
  history from when they joined, and has its creator as its only admin (B14). It goes into the deployment's space
  (`m.space.child` and `m.space.parent`). Call events stay open to everyone, so calls work.
- **Room info** shows the name, topic and members with their roles, and offers what the user's power level allows:
  rename, set the topic, invite people, remove or ban a member (a second tap confirms), make a member a moderator
  (50) or an admin (100) or take it back up to the user's own level, remove the room from the space (admins), and
  leave. The server enforces the levels; the pane only hides what the server would refuse.
- Matrix cannot delete a room: its admins remove it from the space and leave.

`Rooms` in `:core` holds the level rules.

## Search

From the chat list, a field with three scopes:

- **Channels** filters the chat list and the joinable rooms by name, and offers the list's order.
- **People** asks the server's user directory; a result opens the direct chat.
- **Contents** asks the SDK's search index of messages, which the Matrix process keeps encrypted with the store key.
  Once signed in, the SDK pages the rooms' history into the index in the background, so older messages are found too;
  that costs data once. The list says "Searching…" while the index answers, for up to five seconds.

## Notifications

- Through ATAK's own notifications. ATAK's Settings › Tool Preferences › Specific Tool Preferences › OD Matrix
  Preferences offers all messages, direct messages and mentions (the default), or nothing; the choice is per device,
  and Element X keeps its own.
- A notification names the chat and how much is new, never the message text, because ATAK shows notifications on a
  locked screen. A tap opens the chat. A notification clears when the chat is read anywhere, and the chat open in the
  pane stays quiet.
- The toolbar icon carries the unread count.

## Offline

With no network, the chat list says so. A message written offline shows "Sending…" and goes by itself when the network
returns. The timeline stays readable.

## Images and files

- **Attach** (+ by the composer): Camera, Video, Gallery (photos and videos), File and Poll. They run through ATAK's
  activity and permissions: the system photo picker, the document picker and the camera app, with no new permission
  prompt. A camera photo goes into ATAK's file provider and is deleted once sent or dropped. A picked attachment waits
  above the composer, and the text in the composer becomes its caption.
- **Photos are always re-encoded** in the Matrix process, so no photo carries its file's metadata (GPS included),
  whichever way it was picked, File included. A file counts as a photo by its type or its first bytes: JPEG, PNG, WebP,
  HEIC/HEIF or AVIF. The decoder turns the photo upright and scales it to 1600 px on the long side. It goes as JPEG
  (PNG when transparent) with a 320 px thumbnail. Holding Send sends up to 4096 px, still re-encoded. A photo the
  decoder cannot open, or one over 50 megapixels, is refused and never sent as it is.
- **Videos** picked through File are remuxed like those from Gallery (see [Video](#video)). A file counts as a video by
  its type.
- **Other files** go as they are, up to the server's upload limit and at most 100 MB. A GIF or a TIFF picked as a file
  goes as it is too, so GeoTIFF maps keep their georeference. An attachment that cannot be sent says why.
- **Received photos** show as thumbnails; a tap opens the photo at full height with sender, room, time, caption and
  Reply, with drag, double-tap and pinch zoom. ATAK receives raw pixels of at most 1280 px.
- **Received files** open on tap in an app the user picks, through a provider that is not exported, with a grant for
  that file alone. KML, KMZ and GPX files can instead go on the map ([Map overlays](#map-overlays)).
- **Replies:** an attachment sent while replying answers that message.

## Voice messages

- **Record:** the send button is the microphone while there is nothing to send. Press and hold to record, release to
  send, slide left to cancel; a press under 1.5 s sends nothing and says how. Recording uses ATAK's microphone permission and runs only while
  the button is held, under Android's microphone indicator. Ogg/Opus (AAC on Android 9, which has no Opus encoder),
  with a waveform for Element X.
- **Play:** a play button, progress and length; one message plays at a time. The Matrix process decrypts and hands
  ATAK a read-only descriptor; Android's media service parses it.

## Video

- **Received video** shows its sender's thumbnail, never a frame decoded from the video, with its length and caption.
  A tap fetches it and plays it at full height with Reply, play and pause, and a seek bar, at media volume. The
  Matrix process decrypts it and hands ATAK a read-only descriptor; Android's media processes decode it.
- **Sending video** (Attach › Video records with the camera app; Gallery and File pick): the Matrix process remuxes it
  into a new MP4 or WebM, copying one video track and at most one audio track and dropping every piece of metadata,
  the recording location included. Nothing is re-encoded. A video that cannot be remuxed is refused, never sent as it
  is. The thumbnail is a frame of the remuxed video. `Videos` in `:core` picks the container.

## Threads

- The room hides what is said in threads; a thread's first message shows "N replies in thread", which opens it.
- "Reply in thread" opens a thread in the same pane, with its own composer. Text, photos, files and voice messages
  sent there go into the thread (`m.thread`), as Element X sends them.

## Polls

- **Read:** the question, each answer with its share of the votes as a bar and a count, the user's choice marked,
  and the total. An undisclosed poll shows no counts until it ends; an ended poll shows its final result.
- **Vote** by tapping an answer; tapping another moves the vote, and a multiple-choice poll toggles up to its limit.
- **Make:** Attach › Poll: a question, two to twenty answers, and whether results show before the end. **End:** its
  maker ends it from the message's actions, confirmed first.
- At most 340 characters per question and answer, shown as plain text. `Polls` in `:core` holds the rules.

## Location on messages

Every message ODMatrix sends can carry where the sender was, as
`"fi.opendefence.location": {"geo_uri": "geo:<lat>,<lon>;u=<accuracy m>", "ts": <ms>}` inside the encrypted content.

- **Readers in ODMatrix** see a chip under the message in their own ATAK coordinate format; a tap goes there on the
  map.
- **Element X readers** see one trailing line, `📍 <position>`, only after the sender has moved more than 100 m or 10
  minutes have passed since their last such line in that room.
- **Rules:** off whenever ATAK hides the user's location. Positions go only into encrypted rooms. The members who
  count are those joined or invited, not those who left, were banned or only knock. By default every server counts. A
  setting in ATAK's OD Matrix Preferences, "Servers that see your position", narrows this to a list of servers: `*` for
  every server, or server names separated by commas. The user's own server always counts (B21). The rule is checked
  again while the room is open and at every send. With `*`, encryption alone decides and the members are not
  read. With a narrowed list, a message written while the network is down carries no position, since it goes
  later, after the room may have changed.
- **The pin:** on by default where the rules allow it (B5), and switched per room by a pin in the composer. Where they
  do not, the pin's message says why: the room is not encrypted, someone in it is on a named server that is not on the
  list, or ODMatrix is still checking who is in it.
- **Which messages:** text, photos, files and videos carry it. Voice messages carry it in the message content, without
  the Element X line. Polls do not.
- **Edits and retries:** an edit keeps the old location line only while the rule allows it. A failed message that may
  carry a position is not sent again where the rule now refuses it: one the server never echoed is taken to carry one,
  since nothing says it does not. Deleting a failed message always works.

`Position` in `:core` validates and formats positions.

## Map items

Points, routes and drawings travel through rooms as CoT. ATAK's image markers travel as a pin and their photos.

- **Send:** a map item's radial menu offers Send to Matrix (or ODMain's Send to… when ODMain is installed, see
  [ODMain](#odmain)). The user picks a chat. ATAK makes the item's CoT, and the Matrix process sends an `m.location`
  pin at the item's position with the CoT beside it (`fi.opendefence.cot`, at most 16 KiB). A route, whose CoT has no
  point of its own, goes at its centre. Element X shows a map pin; ODMatrix shows a "Map item" card. The position is
  the item's, not the user's, so the rules for location on messages do not apply.
- **Image markers:** an image marker (ATAK's Quick Pic, type `b-i-x-i`) has a Send to Matrix button too, also while
  ODMain is installed, since ODMain's Send to… does not list it. It goes as a pin at the marker's position with no CoT,
  because receivers refuse that type, and its photos follow without a question.
- **Photos of other items:** after a point, route or drawing has been sent, ODMatrix asks whether to send the item's
  photos too. Cancel sends nothing more. ATAK keeps them as the item's attachments, and only files named like photos
  count: other attachments are never sent.
- **Photo cleaning:** each photo is decoded and re-encoded in the Matrix process like any photo, so the location stored
  in it is gone. One that cannot be re-encoded is not sent, and the file is never sent as it is. At most 10 photos go
  with one item, with the item's title as the caption. They carry no position of the user's.
- **The picker** lists every chat. A mark after a chat's name says "(not encrypted)", "(people from <server>)" where
  someone is on another server than the user's own, both as "(not encrypted, people from <server>)", or "(members not
  checked yet)". Sending still works to every one of them.
- **Never sent:** the user's own marker, TAK contacts, and machine-placed markers (tracks). TAK Server carries
  positions.
- **Receive:** a card's "On map" puts the item on the map, only on the user's tap. ATAK's own CoT parser reads it.
  `CotRules` in `:core` decides first: types on an allow-list (points, drawings, routes), no tracks, senders on the
  user's own homeserver only (B7), a UID that never names the user's own marker, a TAK contact or an item another
  source placed, details on an allow-list, and at most 20 items a minute per sender. The item goes to ATAK's internal
  dispatcher only, never on to TAK Server, with "Shared by <name> (<Matrix ID>) over Matrix" at the head of its
  remarks. Image markers from others stay off the map.

## Map links

A link points at a map item in a chat message, so that people who have the item can show it on their own map. It is
there only with ODMain: without it nothing of this shows, and the radial Send to Matrix stays as it is.

- **Start:** ODMain's Send to… lists "Link in chat…" (Finnish "Linkki keskusteluun…") for the same items as Send to
  Matrix: never the user's own marker, a TAK contact or a track. The chat opens with the composer filled as
  `<recipient>, this is <callsign>, <item>, ` (Finnish `<recipient>, tässä <callsign>, <item>, `) and the cursor at
  the end. Nothing is sent until the user writes the rest and taps Send: a mark alone is no report. A chip above the
  composer, "Link: <name>", has a button that removes the link. When the composer holds only the draft, the button
  clears it too; once the user has typed a word, all the text stays. Text the user had already typed
  stays, after the draft; a message being edited is cancelled. A photo or file waiting to be sent is never replaced: the
  link is refused with "Send or remove the attachment first, then link again." When ODMatrix has said why it does not
  take a link (this, or no chat joined), it answers ODMain cancel, so ODMain adds no message; when it has said nothing,
  it answers refused and ODMain explains. The report survives a closed pane, as
  when a photo opens, and ends when the user leaves or changes the chat. When the Matrix process refuses the message
  ("The message with the link was not sent."), its text comes back into the composer with the chip.
- **The words:** `<callsign>` is the user's own ATAK callsign, read when the draft opens. `<recipient>` is "Hey"
  ("Hei") until the user sets one in Settings, for example KIRVES1. A feed send adds "(feed <name>)" after the item's
  name.
- **What goes:** the text, and beside it `fi.opendefence.link` with the item's uid, CoT type and name, and after a
  feed send the feed's name. It carries no position and no CoT. The Matrix process checks every field again before
  it sends. The position rule for messages applies as it does to any text. An edit cannot carry the link again, so
  an edited message is read from its original. Element X shows the text alone.
- **Which chat:** the user's own default wins ("Always use this chat" in the picker, or Settings, Map links go to).
  Otherwise the admin's chat, one for the whole operation, set in ODMain's setup. Otherwise the picker, the same
  list as Chat…, with a check row at its foot, "Always use this chat", off at first. The admin's chat reaches the
  phone as the first 16 hex characters of the SHA-256 of its room id, so ODMain's setup never holds an id; each
  phone finds the room among its own and says "(admin)" after its name in Settings. A phone that has not joined it
  asks.
- **Reading:** under a message that has a link, a card. When the item is on the user's map, the card shows its title
  as this map has it and a "Show on map" button; otherwise the name the link carries, on one line as plain text, with
  "Not on your map" under it and, after a feed send, "Sent to feed <name>". The map is looked at again every time the
  message is drawn and the button is tapped.
- **Settings:** two rows, shown while ODMain answers. "Map links go to" shows the default chat, or the admin's chat
  with "(admin)", or "Ask each time". A tap opens the picker with one more row on top, "Ask each time", which clears
  the user's own default. "Reports open with" shows the recipient, "Hey" by default. A tap opens a one-line field
  (hint "e.g. KIRVES1"), and an empty field restores the default.

## Messaging from the map

- **A TAK contact's radial menu** has a Message button, which opens the direct chat with `@<callsign>:<domain>`. A
  contact with no Matrix account gets a short notice.
- **Matrix as a contact's chat:** while signed in, each TAK contact whose callsign names a Matrix account gets a Matrix
  contact connector that outranks GeoChat's, so tapping them in ATAK's contacts opens their direct chat. A default the
  user picks in ATAK still wins; a contact with no Matrix account opens GeoChat as before.
- **The toolbar:** the plugin's button takes GeoChat's place in ATAK's toolbar while the plugin runs, in memory only;
  saved toolbar layouts keep GeoChat.
- **The Tools list:** GeoChat's _Chat_ entry is hidden from ATAK's Tools list while the plugin runs, in memory only,
  unless the user keeps GeoChat on the toolbar beside the plugin's button. The list's edit mode still shows it, and
  the user can show it again there.

## Live locations

Element X users who share their live location (MSC3489) in a room the user is in appear on ATAK's map.

- One marker per person, at their newest location across rooms, labelled with their display name, with their Matrix
  ID in its remarks.
- **Rules** (`LiveLocations` in `:core`): the sender is on the user's own homeserver and is not the user; the share
  is live and its last location at most 10 minutes old; the location is a valid geo URI; a person who is already a TAK
  contact is left out; at most 100 markers, and one update per person every 5 seconds.
- The marker's UID has an `odmatrix-live.` prefix, so it can never name a TAK contact or the user's own marker. It is
  a friendly ground point with no contact detail, so ATAK neither lists it as a contact nor offers GeoChat. It goes
  stale at the share's end, and is removed when the share stops, the room is left or the user signs out.
- Internal dispatch only, never to TAK Server. The user's own live location is not sent: TAK Server carries it to TAK
  users.

## Map overlays

A received KML, KMZ or GPX file can go on the map as an overlay (B19). Data packages never go into ATAK: ATAK's
importer would also take settings, certificates and apps from them.

- **Checked in the Matrix process** (`Overlays` in `:core`) before ATAK sees a byte: at most 10 MB; a KMZ at most 100
  entries and 20 MB unpacked, holding only KML and PNG, JPEG or GIF images under safe names; KML or GPX with the right
  root element and no DOCTYPE or entity declarations; KML with no network links, and no reference that names a
  scheme, an absolute path or `..`, so ATAK fetches nothing because of it. A KMZ is repacked from what was checked.
- **Confirmed per file:** what it is, who sent it, how many places, and that it becomes an overlay on this map only. A
  refused file says why and can still open in another app.
- **Imported** through ATAK's own overlay importers for KML, KMZ and GPX only. Nothing is sent on to TAK Server. The
  deny scan keeps every other ATAK importer out of reach.

## Calls

Voice and video calls, one-to-one and in rooms, through Element Call, the same call app Element X uses, so calls work
with Element X users (B17). Media is end-to-end encrypted per participant.

- **Start:** the Call button in a room's header (Voice or Video in a direct message; in a room, Element Call's lobby),
  or Call in the chat list's header. **Join:** a room with a call in progress shows a Join bar.
- **Ringing:** a call in a direct message rings: a call notification with Answer and Decline, and on a locked phone a
  ring screen. Decline tells the caller. Calls in rooms only notify. A ring never answers by itself. On Android 14 and
  later, the ring screen on a locked phone needs the user's grant of full-screen notifications, offered once in the
  chat list and always in Settings.
- **During a call:** the call takes the whole screen. Back or Home shrinks it to picture-in-picture over the map; an
  ongoing-call notification brings it back or hangs up. Call starts and ends show as notices in the room.
- **Audio:** WebView plays calls on the loudspeaker; there is no earpiece switch.
- **Without Element Call on the deployment**, the call screen says calls are not available and closes, before it asks
  for the camera, the microphone or notifications: it first asks the call route whether Element Call answers.

How it works and its security: [security/calls.md](security/calls.md).

## Zero-touch sign-in

Where the platform offers its client-session route ([platform.md](platform.md), P3), ODMatrix signs in with no tap
at all, using the user's TAK certificate through ATAK's own socket factory; elsewhere it falls back to the browser
sign-in. How it works and its security: [security/zero-touch-sign-in.md](security/zero-touch-sign-in.md).

## ODMain

ODMain, the OpenDefence Main plugin, offers other plugins places in its own menus through its in-ATAK API. When ODMain
is installed and answers, ODMatrix uses them; when it is not, ODMatrix keeps its own buttons. Every message from
ODMain is checked in `:core` (`OdMain`, with tests), only the extras the API lists are read, and tokens are never
logged.

- **Send to…:** ODMatrix offers a "Chat…" row (Finnish "Keskustelu…") in ODMain's Send to… menu for points,
  drawings, range and bearing lines and routes. A tap hands the item to ODMatrix, which finds the live item, checks it
  against its own rule, and opens the same room picker as its own button. While ODMain answers, ODMatrix adds no
  radial button of its own to an item that ODMain's menu lists; every other item keeps ODMatrix's button.
- **Thumb bar:** ODMatrix offers a Chat button (Finnish "Keskustelu") on ODMain's bar at the bottom of the map, drawn
  from ODMatrix's own toolbar picture, with the unread count as a badge (at most 99). A tap opens the pane. Only a
  count leaves ODMatrix: no room, sender or text.
- **Map links:** ODMatrix offers "Link in chat…" in the same menu, for every item that menu lists. When ODMain's reply
  to the ping says `has` `feed`, ODMatrix also offers a feed row, "Link in chat", whose note is the default chat's
  name, so that a feed send can start a link. When it says `has` `pick`, ODMatrix offers the setting "Chat for map
  links" (Finnish "Linkkien keskustelu"), which the admin picks in ODMatrix's own picker; ODMain keeps only a hash of
  the room and a caption, which is "Chat" ("Keskustelu") when the name leaves nothing. The names in these offers go
  out again when they change, at most once in 10 s, and after "Always use this chat". See [Map links](#map-links).
- **Trust:** any app on the device can put a message on ATAK's bus. ODMatrix takes ODMain's token only from the reply
  to its own latest ping, which carries a fresh random token, and acts only on a hand-off, tap, setting or pick that
  carries ODMatrix's own key, and on a setting or pick only while ODMain's reply says `has` `pick`.
- **The room picker** ignores taps for its first 500 ms, so the second tap of a double tap never picks a room.
- ODMatrix's offers, the setting included, are withdrawn at sign-out and when the plugin stops.
