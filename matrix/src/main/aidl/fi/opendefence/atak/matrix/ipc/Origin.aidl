package fi.opendefence.atak.matrix.ipc;

// Where the user is as they send (PLAN.md R6): ATAK's self position, and its text in the user's coordinate format.
parcelable Origin {
    double lat;
    double lon;
    // The fix's accuracy, metres.
    double accuracy;
    // For the line Element X users see, such as "35V LG 81050 42081".
    String label;
}
