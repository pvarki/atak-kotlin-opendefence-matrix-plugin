package fi.opendefence.atak.matrix.ipc;

import android.app.PendingIntent;
import fi.opendefence.atak.matrix.ipc.IMatrixListener;

// ATAK's side of the Matrix process (PLAN.md §5). CallerGate admits only ATAK to every call.
interface IMatrixService {
    // Bumped on every incompatible change; ATAK's side refuses a service it does not know.
    int apiVersion();

    // Sends the current state at once, then every change.
    void attach(IMatrixListener listener);

    // Starts a browser sign-in for the server name; returns the URL to open, or "" after publishing FAILED.
    // extraCaPem is the deployment CA from the data package (PLAN.md B13), or null.
    String beginSignIn(String serverName, String extraCaPem);

    void signOut();

    // Opens SecurityActivity in the Matrix process: the only screen that shows or takes a recovery key.
    PendingIntent securityScreen();
}
