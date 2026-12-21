package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.DisplayName
import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.ipc.RoomSummary
import org.matrix.rustcomponents.sdk.MediaSource
import org.matrix.rustcomponents.sdk.MembershipState
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.TimelineItemContent

/**
 * Whether a room member sees the room (the location rule, docs/features.md): someone who left, was banned or only knocks
 * does not; anyone else, a state this build does not know included, does.
 */
internal fun reads(state: MembershipState) =
    when (state) {
        is MembershipState.Leave, is MembershipState.Ban, is MembershipState.Knock -> false
        else -> true
    }

/** What a message is, as RoomSummary's kinds; NONE for what is not a message, such as a join. */
internal fun kindOf(content: TimelineItemContent): Int {
    if (content is TimelineItemContent.RtcNotification || content is TimelineItemContent.CallInvite) return RoomSummary.CALL
    val like = (content as? TimelineItemContent.MsgLike)?.content?.kind ?: return RoomSummary.NONE
    return when (like) {
        is MsgLikeKind.Message -> {
            when (val type = like.content.msgType) {
                is MessageType.Text, is MessageType.Notice, is MessageType.Emote -> RoomSummary.TEXT
                is MessageType.Image -> RoomSummary.IMAGE
                is MessageType.Audio -> if (type.content.voice != null) RoomSummary.VOICE else RoomSummary.AUDIO
                is MessageType.Video -> RoomSummary.VIDEO
                is MessageType.File -> RoomSummary.FILE
                is MessageType.Location -> RoomSummary.LOCATION
                else -> RoomSummary.OTHER
            }
        }

        is MsgLikeKind.Redacted -> {
            RoomSummary.DELETED
        }

        is MsgLikeKind.Poll -> {
            RoomSummary.POLL
        }

        is MsgLikeKind.LiveLocation -> {
            RoomSummary.LIVE
        }

        is MsgLikeKind.UnableToDecrypt -> {
            RoomSummary.UNDECRYPTABLE
        }

        else -> {
            RoomSummary.OTHER
        }
    }
}

/** A text message's plain body, an image's caption or a file's name; "" for anything else. */
internal fun bodyOf(content: TimelineItemContent): String {
    val message = ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content ?: return ""
    return when (val type = message.msgType) {
        is MessageType.File -> type.content.filename
        is MessageType.Image -> Position.withoutLine(type.content.caption.orEmpty())
        is MessageType.Video -> Position.withoutLine(type.content.caption.orEmpty())
        is MessageType.Text, is MessageType.Notice, is MessageType.Emote -> Position.withoutLine(message.body)
        is MessageType.Location -> type.content.body
        else -> ""
    }
}

/** "live" for a live location share still going on; "" for anything else (RoomSummary.LIVE). */
internal fun liveOf(content: TimelineItemContent): String =
    if (((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.LiveLocation)?.content?.isLive == true) "live" else ""

/** A poll's question; "" for anything else. */
internal fun questionOf(content: TimelineItemContent): String =
    ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Poll)?.question.orEmpty()

/**
 * An image, a video, an audio file or voice message, or a file a message carries: where to fetch it, and what it says.
 * A video's [thumbnail] is the only picture of it this process decodes.
 */
internal class Attached(
    val image: Boolean,
    val source: MediaSource,
    val thumbnail: MediaSource?,
    val name: String,
    val mime: String,
    val size: Long,
    val width: Int,
    val height: Int,
    val duration: Long = 0,
    val video: Boolean = false,
)

/** What [content] carries, as [Attached]; null for any other message. Its sizes come from the sender, unchecked. */
internal fun attachedOf(content: TimelineItemContent): Attached? {
    val message = ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content ?: return null
    return when (val type = message.msgType) {
        is MessageType.Image -> {
            val info = type.content.info
            Attached(
                true,
                type.content.source,
                info?.thumbnailSource,
                type.content.filename,
                info?.mimetype.orEmpty(),
                bounded(info?.size),
                bounded(info?.width).toInt(),
                bounded(info?.height).toInt(),
            )
        }

        is MessageType.Audio -> {
            val info = type.content.info
            val length = info?.duration ?: type.content.audio?.duration
            Attached(
                false,
                type.content.source,
                null,
                type.content.filename,
                info?.mimetype.orEmpty(),
                bounded(info?.size),
                0,
                0,
                length?.toMillis()?.coerceIn(0, Int.MAX_VALUE.toLong()) ?: 0,
            )
        }

        is MessageType.Video -> {
            val info = type.content.info
            Attached(
                false,
                type.content.source,
                info?.thumbnailSource,
                type.content.filename,
                info?.mimetype.orEmpty(),
                bounded(info?.size),
                bounded(info?.width).toInt(),
                bounded(info?.height).toInt(),
                info?.duration?.toMillis()?.coerceIn(0, Int.MAX_VALUE.toLong()) ?: 0,
                video = true,
            )
        }

        is MessageType.File -> {
            val info = type.content.info
            Attached(false, type.content.source, null, type.content.filename, info?.mimetype.orEmpty(), bounded(info?.size), 0, 0)
        }

        else -> {
            null
        }
    }
}

private fun bounded(value: ULong?): Long = (value ?: 0uL).coerceAtMost(Int.MAX_VALUE.toULong()).toLong()

/** A message's body as it was sent, location line included; "" for anything else. */
internal fun sentBodyOf(content: TimelineItemContent): String =
    ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content?.body.orEmpty()

/** A person as the room shows them: their display name, which MAS sets (docs/ux.md, UX-1), else their user id. */
internal fun nameOf(
    profile: ProfileDetails,
    userId: String,
) = (profile as? ProfileDetails.Ready)?.displayName?.let { shownName(it, userId) } ?: userId

/** A person's [name] as the chat shows it: without the own deployment's name (core DisplayName). */
internal fun shownName(
    name: String,
    userId: String,
) = DisplayName.shown(name, userId, Matrix.deploymentServer())

// Element X writes a mention into the plain body as a Markdown link to matrix.to.
private val mentionLink = Regex("""\[([^\]]+)]\(https://matrix\.to/#/(@[^)\s]+)\)""")

/** [body] with each mention link shown as "@" and the person's [name], else the link's own text. */
internal suspend fun readable(
    body: String,
    name: suspend (userId: String) -> String?,
): String {
    val links = mentionLink.findAll(body).toList()
    if (links.isEmpty()) return body
    val names = HashMap<String, String>()
    for (link in links) {
        val (text, userId) = link.destructured
        names[userId] = runCatching { name(userId) }.getOrNull() ?: text.removePrefix("@")
    }
    return mentionLink.replace(body) { "@" + names.getValue(it.groupValues[2]) }
}
