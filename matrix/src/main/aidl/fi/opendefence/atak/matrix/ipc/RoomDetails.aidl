package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.Member;

// A room's info screen (docs/features.md, Room management): what it is, who is in it, and what the user may do there,
// read from its power levels. The server enforces the levels; these only decide what the pane offers.
parcelable RoomDetails {
    String name;
    String topic;
    boolean direct;
    // The space it is in, or "".
    String space;
    long ownLevel;
    boolean canRename;
    boolean canSetTopic;
    boolean canInvite;
    boolean canRemove;
    boolean canBan;
    boolean canChangeRoles;
    // The user is its admin, and may change the space it is in.
    boolean canUnlink;
    // Joined first, then invited; at most a few hundred.
    List<Member> members;
}
