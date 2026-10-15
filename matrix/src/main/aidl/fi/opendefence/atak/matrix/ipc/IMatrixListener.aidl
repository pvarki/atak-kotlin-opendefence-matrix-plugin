package fi.opendefence.atak.matrix.ipc;

// state: 0 signed out, 1 signing in, 2 signed in, 3 failed (Matrix.kt). detail is plain words for the user.
oneway interface IMatrixListener {
    void onState(int state, String userId, String detail);
}
