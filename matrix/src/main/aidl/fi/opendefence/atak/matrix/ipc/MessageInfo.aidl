package fi.opendefence.atak.matrix.ipc;

// A message's details for its Info view: who sent it and when, whether its encryption can be trusted, who read it.
parcelable MessageInfo {
    // The SDK's verdict on the sender, from the message's encryption.
    const int TRUSTED = 0;
    const int NOTICE = 1;
    const int WARNING = 2;

    String senderId;
    String senderName;
    long time;
    boolean edited;
    int trust;
    // Why, when trust is not TRUSTED: the SDK's code, such as UNVERIFIED_IDENTITY.
    String trustReason;
    // Who has read up to it, other than its sender, newest first, with when (ms since the epoch).
    String[] readers;
    long[] readTimes;
}
