package fi.opendefence.atak.matrix.service;

import fi.opendefence.atak.matrix.service.ICallWidget;

// The call screen's side of the Matrix process (docs/features.md, Calls). Not exported, so only the plugin's own UID
// binds it; ATAK never sees it.
interface ICallService {
    // Prepares Element Call for the room; returns the page to load, or "" when the call cannot start.
    String open(String roomId, boolean video);
    // The page listens now: the widget driver's messages go to widget from here on, in order.
    void ready(ICallWidget widget);
    // A widget API message from the page, as JSON. The driver checks it against what was granted.
    void fromWidget(String message);
    // Ends the call's widget driver.
    void close();
}
