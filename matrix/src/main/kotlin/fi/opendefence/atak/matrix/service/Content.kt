package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.ipc.RoomSummary
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.TimelineItemContent

/** What a message is, as RoomSummary's kinds; NONE for what is not a message, such as a join. */
internal fun kindOf(content: TimelineItemContent): Int {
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
        is MessageType.Image -> type.content.caption.orEmpty()
        is MessageType.Text, is MessageType.Notice, is MessageType.Emote -> Position.withoutLine(message.body)
        else -> ""
    }
}

/** A message's body as it was sent, location line included; "" for anything else. */
internal fun sentBodyOf(content: TimelineItemContent): String =
    ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content?.body.orEmpty()

/** A person as the room shows them: their display name, which MAS sets (docs/ux.md, UX-1), else their user id. */
internal fun nameOf(
    profile: ProfileDetails,
    userId: String,
) = (profile as? ProfileDetails.Ready)?.displayName ?: userId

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
