package fi.opendefence.atak.matrix.ipc;

// A message whose contents match a search (docs/features.md, Search): where it is, who sent it, and what it says.
// Kinds are RoomSummary's.
parcelable SearchHit {
    String roomId;
    String eventId;
    String sender;
    String senderName;
    int kind;
    String body;
    long time;
}
