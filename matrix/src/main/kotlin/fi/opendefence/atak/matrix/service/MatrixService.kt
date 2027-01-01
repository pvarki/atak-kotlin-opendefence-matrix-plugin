package fi.opendefence.atak.matrix.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import fi.opendefence.atak.matrix.core.ClientSessions
import fi.opendefence.atak.matrix.ipc.IMatrixListener
import fi.opendefence.atak.matrix.ipc.IMatrixService
import fi.opendefence.atak.matrix.ipc.ITimelineListener
import fi.opendefence.atak.matrix.ipc.MessageInfo
import fi.opendefence.atak.matrix.ipc.Origin
import fi.opendefence.atak.matrix.ipc.OverlayFile
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomDetails
import fi.opendefence.atak.matrix.ipc.RoomSummary
import fi.opendefence.atak.matrix.ipc.SearchHit

/** The Matrix process's binder (docs/architecture.md). Every transaction passes CallerGate first. */
class MatrixService : Service() {
    private lateinit var gate: CallerGate

    override fun onCreate() {
        super.onCreate()
        gate = CallerGate(packageManager, CallerGate.pins(BuildConfig.ATAK_SIGNERS))
        Matrix.init(this)
        Media.init(cacheDir)
        Ringer.init(this)
    }

    private val binder =
        object : IMatrixService.Stub() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                gate.check(Binder.getCallingUid())
                return super.onTransact(code, data, reply, flags)
            }

            override fun apiVersion(): Int = API_VERSION

            override fun attach(listener: IMatrixListener?) {
                listener?.let(Matrix::attach)
            }

            override fun detach(listener: IMatrixListener?) {
                listener?.let(Matrix::detach)
            }

            override fun beginSignIn(
                serverName: String?,
                extraCaPem: String?,
            ): String = Matrix.beginSignIn(serverName.orEmpty(), extraCaPem, typed = false)

            override fun checkServer(serverName: String?): Int = Matrix.checkServer(serverName.orEmpty())

            override fun beginOtherSignIn(serverName: String?): String = Matrix.beginSignIn(serverName.orEmpty(), null, typed = true)

            override fun callsOffered(): Boolean = CallWidgets.elementCall() != null

            override fun positionServers(servers: String?) = OpenRoom.positionServers(servers.orEmpty())

            override fun wipe() {
                Matrix.wipe()
            }

            override fun signOut() {
                Matrix.signOut()
            }

            override fun clientDevice(): String = Matrix.clientDevice()

            override fun clientSession(): String = Matrix.clientSession()

            override fun adoptSession(
                serverName: String?,
                userId: String?,
                deviceId: String?,
                sessionId: String?,
                accessToken: String?,
                expiresInSeconds: Long,
            ): Boolean =
                Matrix.adoptSession(
                    serverName.orEmpty(),
                    ClientSessions.Session(
                        userId.orEmpty(),
                        deviceId.orEmpty(),
                        sessionId.orEmpty(),
                        accessToken.orEmpty(),
                        expiresInSeconds,
                    ),
                )

            override fun securityScreen(): PendingIntent =
                PendingIntent.getActivity(
                    this@MatrixService,
                    0,
                    Intent(this@MatrixService, SecurityActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )

            override fun callScreen(
                roomId: String?,
                video: Boolean,
            ): PendingIntent {
                val room = roomId.orEmpty()
                val screen =
                    Intent(this@MatrixService, CallActivity::class.java)
                        .putExtra(CallActivity.ROOM, room)
                        .putExtra(CallActivity.VIDEO, video)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return PendingIntent.getActivity(
                    this@MatrixService,
                    "$room/$video".hashCode(),
                    screen,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }

            override fun vote(
                itemId: String?,
                answerIds: Array<out String>?,
            ) = OpenRoom.vote(itemId.orEmpty(), answerIds.orEmpty().toList())

            override fun createPoll(
                question: String?,
                answers: Array<out String>?,
                disclosed: Boolean,
            ) = OpenRoom.createPoll(question.orEmpty(), answers.orEmpty().toList(), disclosed)

            override fun endPoll(itemId: String?) = OpenRoom.endPoll(itemId.orEmpty())

            override fun overlay(itemId: String?): OverlayFile = OpenRoom.overlay(itemId.orEmpty())

            override fun callAlerts(): Int = CallAlertsActivity.missing(this@MatrixService)

            override fun callAlertsScreen(): PendingIntent =
                PendingIntent.getActivity(
                    this@MatrixService,
                    0,
                    Intent(this@MatrixService, CallAlertsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )

            override fun searchPeople(term: String?): List<Person> = People.search(term.orEmpty())

            override fun directChat(userId: String?): String = People.directChat(userId.orEmpty())

            override fun searchMessages(query: String?): List<SearchHit> = Search.messages(query.orEmpty())

            override fun shareCot(
                roomId: String?,
                cotXml: String?,
                name: String?,
                geoUri: String?,
            ) = OpenRoom.shareCot(roomId.orEmpty(), cotXml.orEmpty(), name.orEmpty(), geoUri.orEmpty())

            override fun sharePhoto(
                roomId: String?,
                data: ParcelFileDescriptor?,
                name: String?,
                caption: String?,
            ): Int {
                if (data == null) return ITimelineListener.NOT_SENT_FAILED
                return OpenRoom.sharePhoto(roomId.orEmpty(), data, name.orEmpty(), caption.orEmpty())
            }

            override fun joinableRooms(): List<RoomSummary> = Spaces.joinable()

            override fun joinRoom(roomId: String?): Boolean = Spaces.join(roomId.orEmpty())

            override fun roomSpace(): String = RoomAdmin.space()

            override fun createRoom(
                name: String?,
                topic: String?,
            ): String = RoomAdmin.create(name.orEmpty(), topic.orEmpty())

            override fun roomDetails(roomId: String?): RoomDetails? = RoomAdmin.details(roomId.orEmpty())

            override fun renameRoom(
                roomId: String?,
                name: String?,
            ): Boolean = RoomAdmin.rename(roomId.orEmpty(), name.orEmpty())

            override fun setTopic(
                roomId: String?,
                topic: String?,
            ): Boolean = RoomAdmin.setTopic(roomId.orEmpty(), topic.orEmpty())

            override fun invite(
                roomId: String?,
                userId: String?,
            ): Boolean = RoomAdmin.invite(roomId.orEmpty(), userId.orEmpty())

            override fun removeMember(
                roomId: String?,
                userId: String?,
                ban: Boolean,
            ): Boolean = RoomAdmin.remove(roomId.orEmpty(), userId.orEmpty(), ban)

            override fun setRole(
                roomId: String?,
                userId: String?,
                level: Int,
            ): Boolean = RoomAdmin.setRole(roomId.orEmpty(), userId.orEmpty(), level)

            override fun removeFromSpace(roomId: String?): Boolean = RoomAdmin.removeFromSpace(roomId.orEmpty())

            override fun leaveRoom(roomId: String?): Boolean = RoomAdmin.leave(roomId.orEmpty())

            override fun openRoom(
                roomId: String?,
                listener: ITimelineListener?,
            ) {
                if (roomId != null && listener != null) OpenRoom.open(roomId, listener)
            }

            override fun openThread(
                roomId: String?,
                rootId: String?,
                listener: ITimelineListener?,
            ) {
                if (roomId != null && rootId != null && listener != null) OpenRoom.open(roomId, listener, rootId)
            }

            override fun closeRoom() = OpenRoom.close()

            override fun loadOlder() = OpenRoom.loadOlder()

            override fun markRead() = OpenRoom.markRead()

            override fun typing(typing: Boolean) = OpenRoom.typing(typing)

            override fun send(
                text: String?,
                replyTo: String?,
                from: Origin?,
            ) = OpenRoom.send(text.orEmpty(), replyTo, from)

            override fun sendLinked(
                text: String?,
                from: Origin?,
                uid: String?,
                type: String?,
                name: String?,
                feed: String?,
            ) = OpenRoom.sendLinked(text.orEmpty(), from, uid.orEmpty(), type.orEmpty(), name.orEmpty(), feed.orEmpty())

            override fun edit(
                itemId: String?,
                text: String?,
            ) = OpenRoom.edit(itemId.orEmpty(), text.orEmpty())

            override fun delete(itemId: String?) = OpenRoom.delete(itemId.orEmpty())

            override fun retry(itemId: String?) = OpenRoom.retry(itemId.orEmpty())

            override fun messageInfo(itemId: String?): MessageInfo? = OpenRoom.info(itemId.orEmpty())

            override fun react(
                itemId: String?,
                key: String?,
            ) = OpenRoom.react(itemId.orEmpty(), key.orEmpty())

            override fun image(
                itemId: String?,
                maxPx: Int,
            ): Bitmap? = OpenRoom.image(itemId.orEmpty(), maxPx)

            override fun file(itemId: String?): ParcelFileDescriptor? = OpenRoom.file(itemId.orEmpty())

            override fun viewFile(itemId: String?): PendingIntent? =
                OpenRoom.viewable(itemId.orEmpty())?.let { (uri, mime) -> FilesProvider.viewer(this@MatrixService, uri, mime) }

            override fun sendMedia(
                data: ParcelFileDescriptor?,
                name: String?,
                mime: String?,
                kind: Int,
                original: Boolean,
                caption: String?,
                replyTo: String?,
                from: Origin?,
            ) {
                if (data != null) OpenRoom.sendMedia(data, name.orEmpty(), mime.orEmpty(), kind, original, caption, replyTo, from)
            }

            override fun sendVoice(
                data: ParcelFileDescriptor?,
                mime: String?,
                durationMs: Long,
                waveform: FloatArray?,
                replyTo: String?,
                from: Origin?,
            ) {
                if (data != null) OpenRoom.sendVoice(data, mime.orEmpty(), durationMs, waveform ?: FloatArray(0), replyTo, from)
            }
        }

    override fun onBind(intent: Intent): IBinder = binder

    companion object {
        const val API_VERSION = 32
    }
}
