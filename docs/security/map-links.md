# Map links: security write-up

How a map link travels, what it adds to the handset, and what guards it. The feature is described in
[features.md](../features.md#map-links).

**Status:** built, awaiting security review. ODMain's side of the contract is `contract/IN-ATAK.md` in its repository.

## What it does

1. ODMain hands ODMatrix a map item's uid (`P.HANDOFF`, topic `link`, or `feedlink` with the feed's name). ODMatrix finds
   the live item, refuses it by the rule Send to Matrix uses, and builds a link from its uid, CoT type and title.
2. The chat opens with a draft in the composer. The user writes the rest and sends it.
3. `sendLinked` carries the text and the link's four fields over the binder. The Matrix process checks them again and
   sends the text as an ordinary message with `fi.opendefence.link` beside it. The position rule for messages applies.
4. A reader's Matrix process takes the same four fields out of the event, checks them, and the pane draws a card. The
   card looks the item up on the reader's own map, at every draw and every tap. It shows the item's title from that map;
   only when the map does not have the item does it show the link's name: the sender's words, as plain text on one line,
   never linkified or parsed.

## What a link can do

A link is a pointer. It holds a uid, a CoT type, a name and a feed name, and no position, no CoT and no file.
Nothing is imported or placed: the card's button only moves the map to an item the reader's ATAK already holds. A
hostile sender can therefore make a card offer to centre the map on whatever item has that uid, or, for an item the
reader does not have, show a name of the sender's choosing. It cannot create, move or replace an item.

## Checks

- `MapLink` in `:core`, one check for every end: a uid of 1 to 64 characters from letters, digits and `._:-`; a type
  of dash-separated alphanumeric words starting with a letter, its length capped before the pattern runs; a name and
  a feed of 1 to 64 characters on one line, with no control, format, line or paragraph separator or lone surrogate. A
  feed name never holds `|`. A link that fails any check is no link, and the message shows as text.
- `sendLinked` sends nothing, and reports `NOT_SENT_LINK`, for a link that fails, for a pane in a thread, and when no
  room is open.
- Every binder call, this one included, goes through `CallerGate`.
- Reading takes each field as a string only; any other JSON type means no link. The Matrix process reads links from
  any sender on any server, because a link only points.
- Names and feeds are never logged, nor are uids.

## ODMain's messages

All are checked in `:core` (`OdMain`), like the existing ones, and carry ODMatrix's own key.

- `has` in the ping reply is a comma list of lower-case words up to 64 characters; anything else counts as empty.
- `P.SETTING` carries the admin's chat as a hash: 16 lower-case hex characters. A value that is not one is ignored. It
  is kept in memory and never written. Each phone compares it with the hashes of its own rooms, so no room id goes to ODMain.
- `P.SETTING_PICK.result` carries the hash and a caption of at most 24 characters. The caption is the chat's name made to
  fit ODMain's text rule: control and format characters, `|`, characters outside the Basic Multilingual Plane and
  anything that draws nothing are dropped, so a chat with an emoji in its name does not make ODMain drop the answer.
  When nothing is left it is "Chat", or "Keskustelu" on a Finnish phone.
- A link hand-off ODMatrix does not take is answered `cancel` when ODMatrix has shown its own reason (a waiting
  attachment, no chat joined), and `refused` when it has shown nothing, so that ODMain explains.
- A hand-off for a topic ODMatrix has not offered (a feed row when ODMain did not say `has` `feed`) is dropped. So are
  `P.SETTING` and `P.SETTING_PICK` while ODMain did not say `has` `pick`.

## What it adds to the handset

- One binder call, `sendLinked`, and four more fields on each message row.
- Two preferences in ATAK's storage: the user's default chat (a room id) and the recipient's name. The admin's chat is
  not stored.
- No new permission, process, dependency or network use.
