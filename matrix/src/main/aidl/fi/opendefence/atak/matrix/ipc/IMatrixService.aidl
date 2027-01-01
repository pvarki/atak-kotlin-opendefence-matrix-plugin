package fi.opendefence.atak.matrix.ipc;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.os.ParcelFileDescriptor;
import fi.opendefence.atak.matrix.ipc.IMatrixListener;
import fi.opendefence.atak.matrix.ipc.ITimelineListener;
import fi.opendefence.atak.matrix.ipc.MessageInfo;
import fi.opendefence.atak.matrix.ipc.OverlayFile;
import fi.opendefence.atak.matrix.ipc.Origin;
import fi.opendefence.atak.matrix.ipc.Person;
import fi.opendefence.atak.matrix.ipc.RoomDetails;
import fi.opendefence.atak.matrix.ipc.RoomSummary;
import fi.opendefence.atak.matrix.ipc.SearchHit;

// ATAK's side of the Matrix process (docs/architecture.md). CallerGate admits only ATAK to every call.
interface IMatrixService {
    // Bumped on every incompatible change; ATAK's side refuses a service it does not know.
    int apiVersion();

    // Sends the current state at once, then every change, until detach. ATAK reloads a plugin in its own process,
    // so a listener outlives its plugin instance unless it is detached.
    void attach(IMatrixListener listener);
    void detach(IMatrixListener listener);

    // Starts a browser sign-in for the server name; returns the URL to open, or "" after publishing FAILED.
    // extraCaPem is the deployment CA from the data package (docs/decisions.md B13), or null.
    String beginSignIn(String serverName, String extraCaPem);

    void signOut();
    // ATAK's Clear Content: what signOut removes and every other file of this process's, done before it returns
    // (Matrix.wipe), since ATAK quits right after.
    void wipe();

    // Zero-touch sign-in (docs/security/zero-touch-sign-in.md). The device this process asks
    // matrixrmapi's client-session route for: made once, kept until sign-out.
    String clientDevice();
    // That route's session in use, for its renewal and revocation; "" when signed in otherwise, or not at all.
    String clientSession();
    // Adopts a session the route issued for clientDevice(): a first sign-in, or a renewal of clientSession(). The
    // token goes one way, into this process. False when it is not a session for this device, or did not start.
    boolean adoptSession(String serverName, String userId, String deviceId, String sessionId, String accessToken,
        long expiresInSeconds);

    // Opens SecurityActivity in the Matrix process: the only screen that shows or takes a recovery key.
    PendingIntent securityScreen();

    // People in the server's user directory whose name or id matches term; empty when none or offline.
    List<Person> searchPeople(String term);

    // The direct chat with userId: the existing one, else a new encrypted one with them invited. "" on failure.
    String directChat(String userId);

    // Messages in the user's rooms whose contents match query, newest first: from the index this device keeps of what
    // it has decrypted, since the server cannot search encrypted rooms. Empty when none, or failed.
    List<SearchHit> searchMessages(String query);

    // Shares a map item to a room (docs/features.md, Map items): a location Element X shows as a pin, carrying the
    // item's CoT for ODMatrix. name labels the pin; geoUri is the item's position. An empty cotXml sends the pin alone
    // (an image marker: receivers refuse its CoT).
    void shareCot(String roomId, String cotXml, String name, String geoUri);

    // A photo of a map item, into roomId (docs/features.md, Map items): re-encoded as every photo is. Returns 0 once it
    // is queued, or ITimelineListener.NOT_SENT_* when it was not sent.
    int sharePhoto(String roomId, in ParcelFileDescriptor data, String name, String caption);

    // Rooms of the user's spaces that they may join and have not (RoomSummary.joinable); empty when none or offline.
    List<RoomSummary> joinableRooms();
    // Joins one of those rooms; false when it failed.
    boolean joinRoom(String roomId);

    // Rooms of the deployment's space (docs/features.md, Room management). The space new rooms go into: its name, or ""
    // when there is none.
    String roomSpace();
    // Makes a room in that space: encrypted, open to the space's members, and its child. The room id, or "" on failure.
    String createRoom(String name, String topic);
    // A room's info screen; null when it failed.
    RoomDetails roomDetails(String roomId);
    // Changes to a room; each is false when it failed, or the server refused it.
    boolean renameRoom(String roomId, String name);
    boolean setTopic(String roomId, String topic);
    boolean invite(String roomId, String userId);
    // Removes a member; a ban also stops them joining again.
    boolean removeMember(String roomId, String userId, boolean ban);
    // Gives a member a role: Rooms.MEMBER, MODERATOR or ADMIN.
    boolean setRole(String roomId, String userId, int level);
    // Takes the room out of its space; it stays, but the space no longer offers it.
    boolean removeFromSpace(String roomId);
    boolean leaveRoom(String roomId);

    // One room is open at a time; opening another closes the first. Joins the room first if it is an invite.
    void openRoom(String roomId, ITimelineListener listener);
    // Opens a thread of a room as openRoom opens the room: what is sent goes into the thread. rootId is the event id of
    // the thread's first message.
    void openThread(String roomId, String rootId, ITimelineListener listener);
    void closeRoom();
    void loadOlder();
    // Marks the open room read up to its newest message, for everyone (a public read receipt).
    void markRead();
    void typing(boolean typing);

    // Messages in the open room. text is Markdown. replyTo is an event id, or null. itemId is MessageItem.id.
    // from is the user's position, or null; it goes only where the rule (ITimelineListener.onPositionRule) allows it at
    // the moment of sending.
    void send(String text, String replyTo, in Origin from);
    // A message in the open room itself, not a thread, that links a map item (docs/features.md, Map links): sent as send
    // sends a new message, with from as there, and the link beside the text as fi.opendefence.link. The link is a pointer
    // and carries no position and no CoT. feed is "" for none. A link that fails MapLink.of, or a message with no open
    // room or in a thread, is not sent, and says so through ITimelineListener.onNotSent (NOT_SENT_LINK).
    void sendLinked(String text, in Origin from, String uid, String type, String name, String feed);
    void edit(String itemId, String text);
    void delete(String itemId);
    void retry(String itemId);
    // A sent message's details for its Info view; null for one not yet sent, or gone.
    MessageInfo messageInfo(String itemId);
    void react(String itemId, String key);

    // Images and files (docs/architecture.md): untrusted bytes are parsed only in this process.
    // An image message in the open room, scaled to at most maxPx on its long side: raw pixels, so no image codec runs
    // in ATAK. A small maxPx takes the message's thumbnail when it has one. Null when it is not an image, or failed.
    Bitmap image(String itemId, int maxPx);
    // An image's or a file's content, decrypted, read only; null on failure.
    ParcelFileDescriptor file(String itemId);
    // Opens a file message in the app the user picks: the file stays in this process's private storage, and the viewer
    // gets a read grant for it alone. ATAK, in front, sends the PendingIntent. Null on failure.
    PendingIntent viewFile(String itemId);
    // Sends data to the open room: a photo, decoded and re-encoded here without its metadata (scaled down unless
    // original); a video, remuxed here without its metadata (docs/features.md, Video); or a file. A file whose type or
    // first bytes say photo or video is cleaned like one sent as such, whatever kind says. caption and replyTo may be
    // null; replyTo and from are as in send. What is not sent, one that cannot be cleaned included, says so through
    // ITimelineListener.onNotSent.
    const int SEND_FILE = 0;
    const int SEND_IMAGE = 1;
    const int SEND_VIDEO = 2;
    void sendMedia(in ParcelFileDescriptor data, String name, String mime, int kind, boolean original,
        String caption, String replyTo, in Origin from);
    // Sends a voice message ATAK recorded (docs/features.md, Voice messages): its length, and loudness samples from 0
    // to 1 for the waveform Element X draws. replyTo and from are as in send.
    void sendVoice(in ParcelFileDescriptor data, String mime, long durationMs, in float[] waveform, String replyTo,
        in Origin from);

    // Opens the call screen for the room (docs/features.md, Calls): a new call, or the room's call when it has one.
    // video asks for the camera too. ATAK, in front, sends the PendingIntent.
    PendingIntent callScreen(String roomId, boolean video);

    // What keeps calls from ringing on this phone (docs/features.md, Calls), as flags; 0 when they ring. NO_RING: the
    // plugin may not notify, so a call shows nowhere. NO_LOCK_SCREEN: Android 14 and later withhold the full-screen
    // ring.
    const int CALL_ALERTS_NO_RING = 1;
    const int CALL_ALERTS_NO_LOCK_SCREEN = 2;
    int callAlerts();
    // Asks for what callAlerts says is missing. ATAK, in front, sends the PendingIntent.
    PendingIntent callAlertsScreen();

    // Polls in the open room (docs/features.md, Polls): the user's choices for a poll, replacing any earlier; a new
    // poll of one choice each; ending one the user made.
    void vote(String itemId, in String[] answerIds);
    void createPoll(String question, in String[] answers, boolean disclosed);
    void endPoll(String itemId);

    // A file message that may become an ATAK overlay (docs/features.md, Map overlays): fetched, checked, and handed
    // over only if it passed.
    OverlayFile overlay(String itemId);

    // Whether serverName's deployment serves Matrix where the browser sign-in looks (<domain>, then synapse.<domain>),
    // without signing in: 0 found, 1 none, 2 no answer (docs/features.md, Sign-in, Another server).
    int checkServer(String serverName);
    // A browser sign-in at a server the user typed: exactly that server, no extra CA. As beginSignIn otherwise.
    String beginOtherSignIn(String serverName);
    // Whether this session offers calls: false on another server (docs/decisions.md B20).
    boolean callsOffered();
    // The servers whose members may see the user's position (docs/decisions.md B21): "*" for every server, or names
    // separated by commas. ATAK sends it on connect and when the user changes it.
    void positionServers(String servers);
}
