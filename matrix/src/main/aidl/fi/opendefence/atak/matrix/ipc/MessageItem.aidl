package fi.opendefence.atak.matrix.ipc;

// One row of a room's timeline (docs/features.md, Rooms and messages): a message, a call notice, or a day divider.
// Kinds are RoomSummary's.
parcelable MessageItem {
    const int DAY = 100;

    // A call notice's body (kind RoomSummary.CALL, docs/features.md, Calls): how the call went.
    const String CALL_VOICE = "voice";
    const String CALL_VIDEO = "video";
    const String CALL_DECLINED = "declined";

    // In order: a message shows the worst of its own, its edit's and its deletion's.
    const int SENT = 0;
    const int SENDING = 1;
    // The server refused it; IMatrixService.retry sends it again.
    const int FAILED = 2;

    // An event id ("$…") once the server has it, else the local transaction id; "" for a day divider.
    String id;
    String sender;
    String senderName;
    boolean own;
    long time;
    int kind;
    // The text, an image's caption, or a file's name.
    String body;
    boolean edited;
    boolean editable;
    int sendState;
    // The message this one answers, if any: its event id, sender's name, kind and text.
    String replyTo;
    String replyName;
    int replyKind;
    String replyBody;
    String[] reactionKeys;
    int[] reactionCounts;
    boolean[] reactionMine;
    // How many others have read up to here.
    int readBy;
    // Where the sender was (docs/features.md, Location on messages), when the message says and it is a valid position.
    boolean located;
    double lat;
    double lon;
    double accuracy;
    // An image's or a file's size in bytes, and an image's width and height; 0 when the message does not say.
    long size;
    int width;
    int height;
    // A voice message's or an audio file's length in milliseconds; 0 when the message does not say.
    long duration;
    // How many replies the thread this message starts has; 0 when it starts none.
    int threadReplies;
    // A shared map item's CoT (docs/features.md, Map items), as the sender's message carries it, at most 16 KiB; "" for
    // none. Untrusted: ATAK's side parses it with ATAK's own CoT parser and checks it before anything goes on the map.
    String cot;
    // A map item the message links (docs/features.md, Map links), a text message only: its uid, CoT type and name, and the
    // feed it went to; "" for what the message does not say, and all four when it has no valid link. Untrusted from any
    // sender, and checked in :core before it crosses: it only points.
    String linkUid;
    String linkType;
    String linkName;
    String linkFeed;
    // A poll (kind RoomSummary.POLL, docs/features.md, Polls): body is its question. Its answers' ids and texts, in
    // order; for each person who voted, their id in pollVoters and their choices in pollChoices, as answer ids joined
    // by ' '; how many choices each may make; whether results show before it ends; whether it has ended. Untrusted,
    // counted in :core.
    String[] pollAnswerIds;
    String[] pollAnswers;
    String[] pollVoters;
    String[] pollChoices;
    int pollMax;
    boolean pollDisclosed;
    boolean pollEnded;
}
