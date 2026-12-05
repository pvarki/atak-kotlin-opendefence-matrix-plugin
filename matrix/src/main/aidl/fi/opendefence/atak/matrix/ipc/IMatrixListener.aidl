package fi.opendefence.atak.matrix.ipc;

import fi.opendefence.atak.matrix.ipc.LiveShare;
import fi.opendefence.atak.matrix.ipc.RoomSummary;

// state: 0 signed out, 1 signing in, 2 signed in, 3 failed, 4 starting: the saved session is being restored
// (Matrix.kt), 5 no Matrix: the deployment answers with no Matrix discovery. detail is plain words for the user.
// For 5, userId is the deployment's server name.
oneway interface IMatrixListener {
    void onState(int state, String userId, String detail);

    // verification: 0 unknown, 1 verified, 2 unverified. recovery: 0 unknown, 1 enabled, 2 disabled, 3 incomplete.
    // requestWaiting: another of the user's devices asks to verify. Never a key (docs/decisions.md B4).
    void onSecurity(int verification, int recovery, boolean requestWaiting);

    // The whole chat list, most recent first, after every change; empty when signed out.
    void onRooms(in List<RoomSummary> rooms);

    // Whether the Matrix server is reachable. Messages sent while offline wait and go when it is back.
    void onConnection(boolean online);

    // Zero-touch sign-in (docs/security/zero-touch-sign-in.md): the session matrixrmapi issued is halfway through its
    // life. ATAK's side asks for its renewal with the TAK certificate and hands it over with adoptSession; until then
    // this repeats hourly.
    void onRenewSession(String serverName, String deviceId, String sessionId);

    // Every live location share in the user's rooms (docs/features.md, Live locations), at most every 5 seconds; empty
    // when there are none or the user signed out.
    void onLiveLocations(in List<LiveShare> shares);
}
