package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.MessageItem;

// The open room's side of IMatrixService.openRoom.
oneway interface ITimelineListener {
    // The newest messages, oldest first, after every change. atStart: nothing older is left to load.
    void onItems(in List<MessageItem> items, boolean atStart);

    // The display names of who is typing now; empty when no one is.
    void onTyping(in String[] names);

    // Whether this room may carry the user's position (PLAN.md R6): it is encrypted and every member is on our
    // server. IMatrixService.send drops the position where it may not.
    void onPositionRule(boolean allowed);
}
