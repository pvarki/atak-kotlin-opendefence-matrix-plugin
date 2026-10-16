package fi.opendefence.atak.matrix.ipc;

// One row of the chat list (PLAN.md §8 S5). The latest message's text crosses only for kind TEXT, FILE (its name) and
// POLL (its question).
parcelable RoomSummary {
    const int NONE = 0;
    const int TEXT = 1;
    const int IMAGE = 2;
    const int VOICE = 3;
    const int AUDIO = 4;
    const int VIDEO = 5;
    const int FILE = 6;
    const int LOCATION = 7;
    const int DELETED = 8;
    const int UNDECRYPTABLE = 9;
    const int OTHER = 10;
    const int CALL = 11;
    const int POLL = 12;
    // A live location share (PLAN.md S14): body is "live" while it goes on, "" once it has ended.
    const int LIVE = 13;

    String id;
    String name;
    boolean direct;
    boolean invite;
    // The latest message: when (ms since the epoch, 0 for none), whose, what.
    long time;
    boolean own;
    String sender;
    int kind;
    String body;
    int unread;
    int mentions;
    // A room of the user's space that they can join but have not: its space's name and how many are in it.
    boolean joinable;
    String space;
    int members;
    // The room's call (PLAN.md S13): whether one is going, how many are in it, and whether they agree on video.
    boolean call;
    int inCall;
    boolean videoCall;
}
