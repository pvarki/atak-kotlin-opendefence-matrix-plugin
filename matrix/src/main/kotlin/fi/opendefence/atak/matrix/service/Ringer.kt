package fi.opendefence.atak.matrix.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import fi.opendefence.atak.matrix.core.CallRing
import org.matrix.rustcomponents.sdk.LatestEventValue
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomInfo
import org.matrix.rustcomponents.sdk.TimelineItemContent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Rings for an incoming direct-message call (docs/features.md, Calls, docs/ux.md UX-10), for as long as CallRing says:
 * a call notification with Answer and Decline, and on a locked phone the ring screen. Answer opens the call screen;
 * Decline tells the caller and stops. Nothing here joins a call: only the user's Answer does. It holds the
 * application's context, which lives as long as this process, and nothing shorter-lived.
 */
@SuppressLint("StaticFieldLeak")
internal object Ringer {
    const val DECLINE = "fi.opendefence.atak.matrix.DECLINE"
    const val ROOM = "room"
    const val CHANNEL = "matrix_ring"
    private const val RINGING = 2

    class Ring(
        val room: Room,
        val roomId: String,
        val notice: CallRing.Notice,
        val caller: String,
        val video: Boolean,
    ) {
        @Volatile var eventId: String? = null
        val key = "$roomId@${notice.sentAtMs}"
    }

    private lateinit var app: Context
    private val ringing = ConcurrentHashMap<String, Ring>()
    private val handled = ConcurrentHashMap.newKeySet<String>()
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "odmatrix-ring") }

    /** The ring screen's: told when a ring starts or stops. */
    @Volatile var onChange: (() -> Unit)? = null

    fun init(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
    }

    fun ring(roomId: String): Ring? = ringing[roomId]

    /** A room changed: ring for a new call notice, keep ringing, or stop. */
    fun consider(
        room: Room,
        info: RoomInfo,
        latest: LatestEventValue,
    ) {
        if (!::app.isInitialized) return
        if (CallWidgets.elementCall() == null) return // no calls here, so nothing rings
        val me = runCatching { Matrix.client()?.userId() }.getOrNull() ?: return
        val current = ringing[info.id]
        val remote = latest as? LatestEventValue.Remote
        val content = remote?.content as? TimelineItemContent.RtcNotification
        val notice =
            if (remote != null && content != null) {
                CallRing.Notice(remote.sender, remote.timestamp.toLong(), content.isJoined, content.declinedBy)
            } else {
                current?.notice ?: return // a later message keeps a ring going, never starts one
            }
        val rings = CallRing.rings(info.isDirect, me, notice, info.activeRoomCallParticipants, System.currentTimeMillis())
        val key = "${info.id}@${notice.sentAtMs}"
        when {
            rings && key !in handled && current?.key != key -> {
                val caller = remote?.let { nameOf(it.profile, it.sender) } ?: info.displayName ?: notice.sender
                start(Ring(room, info.id, notice, caller, content?.callIntent != "audio"))
            }

            !rings && current != null -> {
                stop(info.id)
            }
        }
    }

    /** The user answered, here or from the notification: the call screen opened. */
    fun answered(roomId: String) {
        ringing[roomId]?.let { handled += it.key }
        stop(roomId)
    }

    /** The user declined: the caller hears so (m.rtc.decline), and this phone stops. */
    fun decline(roomId: String) {
        val ring = ringing[roomId] ?: return
        handled += ring.key
        stop(roomId)
        val event = ring.eventId
        if (event == null) {
            Log.w(TAG, "declined a call whose notice is not known yet")
            return
        }
        Matrix.background { ring.room.declineCall(event) }
    }

    private fun start(ring: Ring) {
        ringing[ring.roomId] = ring
        notify(ring)
        onChange?.invoke()
        val left = ring.notice.sentAtMs + CallRing.RING_MS - System.currentTimeMillis()
        timer.schedule({ if (ringing[ring.roomId] === ring) stop(ring.roomId) }, left, TimeUnit.MILLISECONDS)
        // Decline names the notice: the room's latest event, which the room list does not carry.
        Matrix.background { ring.room.timeline().use { ring.eventId = it.latestEventId() } }
    }

    private fun stop(roomId: String) {
        if (ringing.remove(roomId) == null) return
        app.getSystemService(NotificationManager::class.java).cancel(roomId, RINGING)
        onChange?.invoke()
    }

    private fun notify(ring: Ring) {
        val notifications = app.getSystemService(NotificationManager::class.java)
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.matrix_ring_channel), NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), sound) },
        )
        val code = ring.roomId.hashCode()
        val answer =
            PendingIntent.getActivity(app, code, answerIntent(ring), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val decline =
            PendingIntent.getBroadcast(
                app,
                code,
                Intent(app, RingReceiver::class.java).setAction(DECLINE).putExtra(ROOM, ring.roomId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        // On a locked phone, the ring screen: it answers only when the user taps Answer.
        val screen =
            PendingIntent.getActivity(
                app,
                code,
                Intent(app, RingActivity::class.java).putExtra(ROOM, ring.roomId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val what = app.getString(if (ring.video) R.string.matrix_ring_video else R.string.matrix_ring_voice)
        val builder =
            Notification
                .Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.matrix_ic_call)
                .setContentTitle(ring.caller)
                .setContentText(what)
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setFullScreenIntent(screen, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setStyle(Notification.CallStyle.forIncomingCall(Person.Builder().setName(ring.caller).build(), decline, answer))
        } else {
            builder
                .addAction(Notification.Action.Builder(null, app.getString(R.string.matrix_ring_decline), decline).build())
                .addAction(Notification.Action.Builder(null, app.getString(R.string.matrix_ring_answer), answer).build())
        }
        val ringtone = builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
        notifications.notify(ring.roomId, RINGING, ringtone)
    }

    /** The call screen, joining the ringing call. */
    fun answerIntent(ring: Ring): Intent =
        Intent(app, CallActivity::class.java)
            .putExtra(CallActivity.ROOM, ring.roomId)
            .putExtra(CallActivity.VIDEO, ring.video)
            .putExtra(CallActivity.ANSWERED, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
