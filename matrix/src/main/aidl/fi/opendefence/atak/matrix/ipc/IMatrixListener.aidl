package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.RoomSummary;

// state: 0 signed out, 1 signing in, 2 signed in, 3 failed, 4 starting: the saved session is being restored (Matrix.kt). detail is plain words for the user.
oneway interface IMatrixListener {
    void onState(int state, String userId, String detail);

    // verification: 0 unknown, 1 verified, 2 unverified. recovery: 0 unknown, 1 enabled, 2 disabled, 3 incomplete.
    // requestWaiting: another of the user's devices asks to verify. Never a key (PLAN.md B4).
    void onSecurity(int verification, int recovery, boolean requestWaiting);

    // The whole chat list, most recent first, after every change; empty when signed out.
    void onRooms(in List<RoomSummary> rooms);

    // Whether the Matrix server is reachable. Messages sent while offline wait and go when it is back.
    void onConnection(boolean online);
}
