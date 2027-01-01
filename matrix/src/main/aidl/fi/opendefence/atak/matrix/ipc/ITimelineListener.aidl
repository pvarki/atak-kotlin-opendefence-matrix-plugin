package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.MessageItem;

// The open room's side of IMatrixService.openRoom.
oneway interface ITimelineListener {
    // The newest messages, oldest first, after every change. atStart: nothing older is left to load.
    void onItems(in List<MessageItem> items, boolean atStart);

    // The display names of who is typing now; empty when no one is.
    void onTyping(in String[] names);

    // Whether this room may carry the user's position now (docs/features.md, Location on messages), after every change:
    // RULE_ALLOWED, or why not. server names the other server for RULE_OTHER_SERVER and is empty otherwise.
    // IMatrixService.send drops the position wherever the rule refuses it at the moment of sending.
    const int RULE_ALLOWED = 0;
    const int RULE_NOT_ENCRYPTED = 1;
    const int RULE_OTHER_SERVER = 2;
    const int RULE_UNKNOWN = 3;
    void onPositionRule(int rule, String server);

    // An attachment was not sent (docs/features.md, Video): it is larger than this process or the server takes, it is a
    // video that cannot be remuxed, or a photo that cannot be re-encoded, without its metadata (nothing goes as it is),
    // or the upload failed. name is the attachment's own name.
    // NOT_SENT_POSITION: a message was not sent again (retry) because it may carry the user's position (one the server
    // has not echoed is taken to) and the room may not carry it now; name is empty.
    // NOT_SENT_LINK: a message that links a map item was not sent (IMatrixService.sendLinked): the link is not one, the
    // pane is in a thread, or no room is open; name is empty.
    const int NOT_SENT_TOO_LARGE = 1;
    const int NOT_SENT_VIDEO = 2;
    const int NOT_SENT_FAILED = 3;
    const int NOT_SENT_PHOTO = 4;
    const int NOT_SENT_POSITION = 5;
    const int NOT_SENT_LINK = 6;
    void onNotSent(String name, int why);
}
