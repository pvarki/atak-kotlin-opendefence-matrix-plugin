package fi.opendefence.atak.matrix.ipc;

// One live location share in a room the user is in (docs/features.md, Live locations), as the SDK reports it.
// Untrusted: ATAK's side holds it to LiveLocations' rules before anything goes on the map.
parcelable LiveShare {
    String userId;
    String name;
    long startMs;
    long timeoutMs;
    // Its last location, if it has one: a geo URI, and when it was taken (ms since the epoch).
    String geoUri;
    long fixMs;
}
