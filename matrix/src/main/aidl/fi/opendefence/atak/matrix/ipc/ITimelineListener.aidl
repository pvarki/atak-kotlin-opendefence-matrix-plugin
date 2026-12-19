package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.MessageItem;

// The open room's side of IMatrixService.openRoom.
oneway interface ITimelineListener {
    // The newest messages, oldest first, after every change. atStart: nothing older is left to load.
    void onItems(in List<MessageItem> items, boolean atStart);

    // The display names of who is typing now; empty when no one is.
    void onTyping(in String[] names);

    // Whether this room may carry the user's position (docs/features.md, Location on messages): it is encrypted and
    // every member is on the user's own homeserver. IMatrixService.send drops the position where it may not.
    void onPositionRule(boolean allowed);

    // An attachment was not sent (docs/features.md, Video): it is larger than this process or the server takes, it is a
    // video that cannot be remuxed without its metadata, or the upload failed. name is the attachment's own name.
    const int NOT_SENT_TOO_LARGE = 1;
    const int NOT_SENT_VIDEO = 2;
    const int NOT_SENT_FAILED = 3;
    void onNotSent(String name, int why);
}
