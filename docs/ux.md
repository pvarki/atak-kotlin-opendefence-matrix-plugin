# ODMatrix pane: wireframes (U1)

The wireframes live on a Claude canvas, nine phone screens of the ATAK pane:
<https://claude.ai/artifact/655avCUNiF4c8JnrAL971N> (private; the owner shares it).

Screens: first open, chats, room, voice message, attach, message actions, image, banners when something needs the
user, messaging from a map contact, and settings.

## Decisions (owner, 2026-10-15)

| #    | Decision                                                                                                                                                                                                                                                                                                                                                        |
| ---- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| UX-1 | **Changed:** people appear by the display name MAS gives them ("HAWK whole-quail"). Map labels stay as ATAK shows them.                                                                                                                                                                                                                                         |
| UX-2 | **Changed:** upright, the pane takes 65% of the screen and keeps a strip of map; on its side, half the width beside the map. Photos take it to full height.                                                                                                                                                                                                     |
| UX-3 | Every ODMatrix message carries a tappable position chip in ATAK's coordinate format. Element X users see a text line only when the sender has moved (R6). A pin in the composer shows whether this room gets the user's position.                                                                                                                               |
| UX-4 | Hold to record a voice message, release to send, slide left to cancel. The microphone becomes Send when there is text.                                                                                                                                                                                                                                          |
| UX-5 | The room menu offers "Open in Element X" for calls, room settings and anything ODMatrix does not do.                                                                                                                                                                                                                                                            |
| UX-6 | **Changed:** Settings offers ATAK notifications for all messages, direct messages and mentions (default), or nothing, on this device only; Element X keeps its own. The toolbar icon counts all unread.                                                                                                                                                         |
| UX-7 | **Added:** the chat list's header has a search button that names what it searches: Channels at first, or Contents or People. Tapped, it opens a field with the three as chips. Contents searches what this device has decrypted.                                                                                                                                |
| UX-8 | **Added (S11, for review):** New message starts with "New room in <space>": a name, an optional topic, and Create in the header, where the keyboard never covers it. The room opens once made.                                                                                                                                                                  |
| UX-9 | **Added (S11, for review):** the room's name, or the info button beside it, opens Room info: name, topic and space; Rename, the topic, Invite people, Remove from the space and Leave, each only where the room allows it; then the members and their roles. A member offers Message, and to someone who outranks them, roles, Remove and Ban, confirmed first. |

UX-2 to UX-5 are approved as drawn. Settings also holds the account, message security and sign-out.
