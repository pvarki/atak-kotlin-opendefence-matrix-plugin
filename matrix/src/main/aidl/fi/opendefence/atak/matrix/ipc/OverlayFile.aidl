package fi.opendefence.atak.matrix.ipc;

// A received KML, KMZ or GPX file, checked in the Matrix process (docs/features.md, Map overlays; docs/decisions.md
// B19). Only checked bytes cross: for a KMZ, repacked from the entries that passed.
parcelable OverlayFile {
    const int PASSED = 0;
    const int NOT_AN_OVERLAY = 1;
    const int TOO_LARGE = 2;
    const int DECLARATIONS = 3;
    const int FETCHES = 4;
    const int BAD_ENTRY = 5;
    const int NO_KML = 6;
    // It could not be fetched or read.
    const int FAILED = 7;

    int result;
    // "KML", "KMZ" or "GPX"; "" when it is none of them.
    String kind;
    // How many places, routes or tracks it holds.
    int items;
    // The checked file, read only; null unless it passed.
    ParcelFileDescriptor data;
}
