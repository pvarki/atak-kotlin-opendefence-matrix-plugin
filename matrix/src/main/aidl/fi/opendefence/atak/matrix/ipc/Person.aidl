package fi.opendefence.atak.matrix.ipc;

// Someone the user can message: their Matrix user id and the display name MAS gives them (docs/ux.md, UX-1).
parcelable Person {
    String userId;
    String name;
}
