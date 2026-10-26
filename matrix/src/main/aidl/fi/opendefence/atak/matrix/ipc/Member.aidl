package fi.opendefence.atak.matrix.ipc;

// One member of a room, for its info screen (docs/features.md, Room management): who, their power level, and whether
// only invited so far.
parcelable Member {
    String userId;
    String name;
    long level;
    boolean invited;
}
