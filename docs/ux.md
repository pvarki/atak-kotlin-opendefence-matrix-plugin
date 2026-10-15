# ODMatrix pane: wireframes (U1)

The wireframes live on a Claude canvas, nine phone screens of the ATAK pane:
<https://claude.ai/artifact/655avCUNiF4c8JnrAL971N> (private; the owner shares it).

Screens: first open, chats, room, voice message, attach, message actions, image, banners when something needs the
user, messaging from a map contact, and settings.

## Decisions (owner, 2026-10-15)

| #    | Decision                                                                                                                                                                                                                          |
| ---- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| UX-1 | **Changed:** people appear by the display name MAS gives them ("HAWK whole-quail"). Map labels stay as ATAK shows them.                                                                                                           |
| UX-2 | The pane takes half the screen and keeps the map visible; images and files take it to full height.                                                                                                                                |
| UX-3 | Every ODMatrix message carries a tappable position chip in ATAK's coordinate format. Element X users see a text line only when the sender has moved (R6). A pin in the composer shows whether this room gets the user's position. |
| UX-4 | Hold to record a voice message, release to send, slide left to cancel. The microphone becomes Send when there is text.                                                                                                            |
| UX-5 | The room menu offers "Open in Element X" for calls, room settings and anything ODMatrix does not do.                                                                                                                              |
| UX-6 | **Changed:** Settings offers ATAK notifications for all messages, direct messages and mentions (default), or nothing, on this device only; Element X keeps its own. The toolbar icon counts all unread.                           |

UX-2 to UX-5 are approved as drawn. Settings also holds the account, message security and sign-out.
