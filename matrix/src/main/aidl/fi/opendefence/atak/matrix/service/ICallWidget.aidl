package fi.opendefence.atak.matrix.service;

// The call screen, as the Matrix process sees it.
oneway interface ICallWidget {
    // A widget API message for the page, as JSON.
    void toWidget(String message);
    // The widget driver stopped: the call screen closes.
    void ended();
    // The Matrix process ends the call, as the notification's Hang up does: Element Call leaves, then the screen closes.
    void hangUp();
}
