package fi.opendefence.atak.matrix.ipc;

// One member of a room, for its info screen (PLAN.md S11): who, their power level, and whether only invited so far.
parcelable Member {
    String userId;
    String name;
    long level;
    boolean invited;
}
