// The plugin's user manual. Only its content is in this repo: formatting.typ, the logo and the fonts are OpenDefence's
// template in python-tpp-preflight, which its tpp-manual action adds when the release builds the PDF into each
// TPP zip (README.md, Release, at the repo's root; docs/user_manual/README.md says how to write it).
// Bold marks the words on screen only.
#import "formatting.typ": *

// Screenshots (images/) sit beside the text they belong to, as in the ATAK plugin manuals: text on the left, cropped
// captures on the right in a column of the given width share, stacked, or side by side with `row: true`.
#let with-shots(body, width: 40%, row: false, ..paths) = {
  let shots = paths.pos().map(path => image(path, width: 100%))
  grid(
    columns: (1fr, width),
    column-gutter: 1.5em,
    body,
    if row { grid(columns: shots.len(), column-gutter: 0.8em, ..shots) } else { stack(spacing: 0.8em, ..shots) },
  )
}

// tpp-manual writes the plugin version and the ATAK line from each zip into the two versions below.
#show: userguide.with(
  plugin-name: "OD Matrix",
  plugin-version: "0.0.0",
  platform: "ATAK",
  platform-version: "0.0.0",
)

#tak-slide[
  = Overview

  #with-shots(
    [
      OpenDefence Matrix (OD Matrix) puts Matrix chat beside the ATAK map, on the same account you use in Element X:
      rooms and direct messages, photos, files, voice messages, polls, calls, and map items shared through rooms.
      Rooms and direct chats made in OD Matrix are end-to-end encrypted.

      OD Matrix finds its server from the TAK server ATAK is connected to. Before you start:
      - enrol the device with the Deploy App and run its *Auto import package*, so that ATAK is connected to your
        OpenDefence TAK server;
      - have your Deploy App certificate on the device.

      To open the chat, tap the chat icon in ATAK's toolbar; it takes GeoChat's place while OD Matrix runs. With OD
      Main installed, *Chat* on OD Main's thumb bar opens it too. Both show how many messages are unread. GeoChat's
      *Chat* is also hidden from ATAK's Tools list while OD Matrix runs; edit the list to show it again.
    ],
    width: 26%,
    "images/s01-chats.png",
  )
]

#tak-slide[
  = Sign In

  When ATAK connects to the TAK server, OD Matrix signs in with your TAK certificate by itself where the deployment
  supports it. Otherwise it offers the sign-in: an ATAK notification says "Sign in to chat beside the map. Tap to
  open the chat." once, and the chat pane shows *Sign in*.
  + Tap the notification, or open the chat, and tap *Sign in*. Your browser opens your deployment's sign-in page.
  + Choose your Deploy App certificate when Android asks for it.
  + Finish the sign-in in the browser. ATAK comes back to the front with your chats.
  If the page does not load, or you leave it, tap *Start again* in the chat pane.

  You stay signed in when ATAK restarts. *Sign out of Matrix*, at the bottom of the chat's *Settings*, ends a call in
  progress and the session on the server, and removes the session and the stored messages from the device. ATAK's
  *Clear Content* does the same, and also removes the photos, voice recordings and settings the plugin keeps in ATAK.

  == Another Server

  Where your deployment has no Matrix server, or ATAK is not connected to an OpenDefence TAK server, the chat pane asks
  for a server address instead: type it, such as `matrix.example.org`, and tap *Sign in*. To change servers later, tap
  *Sign in to another server* in the chat's *Settings*; it signs you out first. Calls are not available on another
  server.
]

#tak-slide[
  == The First Time

  When something needs you, a strip with a lock shows at the top of the chat list; tap it.

  On your first device, OD Matrix sets up your encryption by itself. Save a recovery key, so that you can read your
  messages on a new device: in the chat's *Settings*, tap *Message security*, or set one up in Element X. Store the key
  safely.

  On a later device, and after you sign in to a new server, the strip says *Verify this device to read messages*:
  Matrix sees every new sign-in as a new device. Tap it. OD Matrix opens *Message security* as a card over the map; it is
  OD Matrix's own, not ATAK's, and Android leaves it out of screenshots because it can show your recovery key.
  - *Verify with another device*: accept the request on that device, such as Element X, then check that both show the
    same pictures in the same order.
  - *Use my recovery key*: type the key and tap *Unlock*.
  - *Close* leaves verification for later. Until you verify, this device cannot read encrypted messages.
]

#tak-slide[
  = Chats

  #with-shots(
    [
      The list shows your rooms and direct messages, with the latest message, its time and an unread count. An
      invitation shows as "Invites you"; open it to join. Below your chats, *More rooms in* lists the rooms of your
      deployment you can join with *Join*. When an unread chat is scrolled out of view, a *New messages* pill at that
      edge takes you to it.

      The header has:
      - the magnifying glass: search (see Search);
      - the speech bubble: *New message*, a new room or a direct chat with someone;
      - the phone icon: *Call someone*;
      - the gear: the chat's *Settings*.

      == Search

      Pick what to search: *Channels* filters the list by name, *People* finds someone in the server's directory and
      opens your direct chat with them, and *Contents* finds words in messages this device has received. *Order* sorts
      the list A–Z or by the most recent activity, and the choice is also saved as *Order* in the settings.
    ],
    width: 34%,
    "images/s02-search.png",
  )
]

#tak-slide[
  = Writing Messages

  #with-shots(
    [
      Type in the field at the bottom and tap the send button. A message written offline shows "Sending…" and goes when the
      network returns. A message the server refused shows "Not sent. Tap to retry".

      Each message shows its sender's name, yours included, and its time in the bubble's bottom-right corner. Names
      leave out your deployment's name. Your position goes with each message, as a line in it in your ATAK coordinate format; tap
      it to see the place on the map. The pin by the field turns this on or off for each room. It is off when ATAK hides your
      position and in rooms that are not encrypted. When it is off, tap it to see why.

      By default every server counts. To limit your position to servers you name, fill in *Servers that see your
      position* in OD Matrix Preferences (see Settings). Your own server always counts, and the pin is off in a room
      with people from any other server. OD Matrix checks again each time you send. A message you edit or retry never
      takes your position into a room that no longer allows it. With a list of servers, a message you write while the
      network is down goes without your position.

      Tap a message for its card: a reaction, *Reply*, *Reply in thread*, *Show on map* and *Copy text*; scroll the
      card for *Edit* and *Delete* on your own messages (a second tap confirms) and *Message info*, which says who sent
      it, when, and who has read it. An edited message says "edited"; a deleted one leaves "Message deleted". Swipe a
      message right to reply to it. Tap a photo to see it full screen.

      The first message of a thread shows "N replies in thread"; tap it to open the thread in the pane.
    ],
    width: 50%,
    row: true,
    "images/s03-room.png",
    "images/s04-actions.png",
  )
]

#tak-slide[
  = Photos, Files, Voice and Polls

  #with-shots(
    [
      Tap *+* by the field for *Camera*, *Video*, *Gallery*, *File* or *Poll*. What you type becomes the caption.
      - Photos are always re-encoded and sent smaller, without the location or other data stored in the file, also when
        you pick them with *File*. Hold the send button to send a photo at its original size (up to 4096 px), still
        without that data. A photo OD Matrix cannot open is not sent.
      - Videos are sent without the location stored in the file, also when you pick them with *File*. A video OD Matrix
        cannot clean is not sent.
      - Other files go as they are, up to 100 MB or the server's limit. A GIF or a TIFF picked as a file goes as it is
        too, with whatever is stored in it, so that a GeoTIFF map keeps its coordinates.
      - Voice messages: with nothing typed, the send button is a microphone. Hold it to record, release to send, slide
        left to cancel. A press under 1.5 seconds sends nothing.
      - Polls: a question, two to twenty answers, one per line, and whether results show before the poll ends. Tap an
        answer to vote; tap another to change your vote. The poll's creator taps the poll, then *End poll*, and confirms.

      == Map Overlays

      Tap a received KML, KMZ or GPX file, check what it is, then tap *Add to map*. It becomes an overlay on your map
      only, and ATAK fetches nothing because of it. A refused file says why. To remove the overlay, use ATAK's *Overlay
      Manager*.
    ],
    width: 50%,
    row: true,
    "images/s05-attach.png",
    "images/s06-poll-voice.png",
  )
]

#tak-slide[
  = Map Items

  #with-shots(
    [
      Points, drawings and routes travel through rooms.

      == Send

      + Tap the item on the map.
      + With OD Main, tap the share icon in the item's radial menu, then #box[*Chat…, ODMatrix*]. Without it, tap OD
        Matrix's button in the radial menu, a speech bubble with an arrow.
      + Pick the chat. Some chats carry a mark: *(not encrypted)*, *(people from …)* when someone is on another server
        than yours, or *(members not checked yet)*. You can still send to them.
      The room gets a *Map item* card with the item's position, not yours. Element X users see a map pin. Your own
      marker, TAK contacts and tracks are never sent, because the TAK server carries positions.

      An image marker (Quick Pic) goes as a pin and its photos. For any other item that has photos, ODMatrix asks after
      sending it whether to send them too. Photos go without the location stored in them, at most 10 per item.

      == Receive

      Tap *On map* on the card. The item goes on your map only, never on to the TAK server, with "Shared by" and
      the sender at the head of its remarks. Only points, drawings and routes from people on your own server
      come in, and nothing that would replace your own marker or a TAK contact. Image markers do not come in.
    ],
    width: 52%,
    row: true,
    "images/s07-radial.png",
    "images/s08-sendto.png",
    "images/s09-picker.png",
  )
]

#tak-slide[
  = Link a Map Item

  #with-shots(
    with-shots(
      [
        With OD Main, you can name a map item in a chat message, so that people who have it can show it on their map.
        The link carries no position.
        + Tap the item on the map, then tap the share icon in its radial menu, then #box[*Link in chat…, ODMatrix*].
        + Pick the chat, unless your own or your administrator's default chat is set. Tick *Always use this chat* to
          keep your choice.
        + The chat opens with the start of a report, for example "Hey, this is ALPHA1, Bridge, ”, and the cursor at the
          end. Write the rest and tap send. The link goes with your message, and nothing goes before you tap. Text you
          had already typed stays after the start.
        To link an item you send to a feed, first tick *Link in chat, ODMatrix* in the share sheet. After the send, the
        report names the feed: Bridge (feed FIRES).

        The X on the chip *Link: …* above the message field removes the link. It also clears the start of the report if
        you typed nothing after it. Under a message with a link, a card shows the item and *Show on map* when it is on
        your map. Otherwise it shows the item's name, *Not on your map*, and after a send to a feed, the feed. Element X
        users see the text only.
      ],
      width: 34%,
      "images/s14-link-sendto.png",
    ),
    width: 30%,
    "images/s15-link-draft.png",
    "images/s16-link-cards.png",
  )
]

#tak-slide[
  = Map and Contacts

  == Messaging from the Map

  A TAK contact's radial menu has OD Matrix's chat button, which opens your direct chat with them on Matrix. While you
  are signed in, tapping a contact in ATAK's contact list opens their Matrix chat instead of GeoChat when they have a
  Matrix account. A contact without an account gets GeoChat as before.

  == Live Locations

  Element X users who share their live location in a room you are in appear on your map, labelled with their name.
  A marker goes stale when the share runs out, and is removed when the person stops sharing, or when you leave the
  room or sign out. People who are already TAK contacts are not shown twice. Your own live location is not sent: the
  TAK server carries it.
]

#tak-slide[
  = Rooms

  #with-shots(
    [
      == A New Room

      Tap the speech bubble in the header, then *New room in* your deployment's space. Give a name and, if you like, a
      topic, and tap *Create*. The room is encrypted, anyone in the space can find and join it, and you are its admin.

      == Room Info

      Tap the room's name or *i* in its header. What you see depends on your role: rename the room, change its topic,
      invite people, remove or ban a member, make a member a moderator or an admin, or leave. Admins can also remove
      the room from the space. A second tap confirms removing and banning; leaving asks in a dialog.

      Matrix cannot delete a room: its admins remove it from the space and leave.
    ],
    width: 32%,
    "images/s10-roominfo.png",
  )
]

#tak-slide[
  = Calls

  Voice and video calls, one-to-one and in rooms, work with Element X users. They need Element Call on your
  deployment; without it, a short message says "Calls are not available on this deployment yet".
  - Start: tap the phone icon in a room's header (*Voice call* or *Video call* in a direct chat), or *Call someone* in the
    chat list. The first call asks for the camera, the microphone and notifications.
  - Join: a room with a call in progress shows a *Join* bar.
  - Ringing: a call in a direct chat rings with *Answer* and *Decline*; calls in rooms only notify. On a locked device,
    the ring screen needs Android's full-screen notification permission: tap *Allow* under *Calls* in the chat's
    *Settings*.
  - During a call, Back or Home shrinks it to a small window over the map. The call plays on the loudspeaker; there is
    no earpiece option.
]

#tak-slide[
  = Settings

  #with-shots(
    [
      _Settings → Tool Preferences → Specific Tool Preferences → OD Matrix Preferences_:
      - *Notify me in ATAK about*: all messages; direct messages and mentions (the default); or nothing. This device
        only; Element X keeps its own. Notifications name the chat, never the message.
      - *Order*: the chat list A–Z or by recent activity.
      - *Servers that see your position*: `*` for every server (the default), or server names separated by commas. Your
        own server always counts. Your position goes only into encrypted chats, whatever you write here.
      - *Matrix account*: who you are signed in as; a tap opens the chat.
      - *Message security*: the recovery key and the verification of this device.
      - *Calls*: lets calls ring on this device, including on the lock screen.
      - *User manual*: opens this guide.
      - *Open-source licences*.

      The gear in the chat list opens the chat's own *Settings*: the account, message security, calls, the licences,
      *Sign in to another server* and *Sign out of Matrix*. With OD Main it also has *Map links go to*, the chat a link
      opens or *Ask each time*, and *Reports open with*, who a report is for, "Hey" by default.
    ],
    width: 44%,
    row: true,
    "images/s13-matrix-prefs.png",
    "images/s11-pane-settings.png",
  )
]

#tak-slide[
  = Messages

  #table(
    columns: (auto, 1fr),
    stroke: none,
    [Connect ATAK to your OpenDefence TAK server, or sign in to another Matrix server.],
    [ATAK has no TAK server connection. Import your Deploy App package and connect, or type another server's address
      and tap *Sign in*.],

    [No Matrix server found at …],
    [OD Matrix found no Matrix server for the deployment of your TAK server. Type another server's address and tap
      *Sign in*.],

    [The browser sign-in does not come back], [Tap *Start again* in the chat pane and finish the sign-in.],
    [Offline. Messages send when you reconnect.], [No network. Messages written now go when it returns.],
    [A message cannot be read], [This device is not verified: tap the strip with the lock and use the recovery key or another device.],
    [… has no Matrix account yet], [That TAK contact has no Matrix account, or the server did not answer.],
    [A map item stays off the map], [The card says why: its kind, its sender's server, or what it would replace.],
    [This chat is not encrypted, so it cannot carry your position.], [Your position goes only into encrypted chats.],
    [Someone in this chat is on …],
    [The message names the server. Your position goes only to the servers in *Servers that see your position*. Add
      that server in OD Matrix Preferences, or leave your position off in this chat.],
    [ODMatrix is still checking who is in this chat. Try again in a moment.], [Wait a moment and tap the pin again.],
    [Not sent again: the message may carry your position, and this chat cannot carry it now.],
    [Send the text as a new message. It goes without your position.],
    [… was not sent: ODMatrix could not open the photo to remove the location stored in it.],
    [OD Matrix does not send a photo it cannot clean. Try another photo.],
    [Calls are not available on this deployment yet], [Your deployment does not serve Element Call yet.],
    [No notifications],
    [Check *Notify me in ATAK about* in ATAK's _Settings → Tool Preferences → Specific Tool Preferences → OD Matrix
      Preferences_, and Android's notification settings for ATAK.],
  )
]
