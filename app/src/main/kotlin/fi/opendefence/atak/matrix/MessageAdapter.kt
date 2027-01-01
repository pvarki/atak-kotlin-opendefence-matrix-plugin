package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import com.atakmap.android.maps.MapTouchController
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.Voice
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.RoomSummary
import java.util.Date

/**
 * A room's rows (docs/features.md, Rooms and messages): day dividers, and messages with their quote, photo, reactions,
 * time and state. [fetch] gets a photo's thumbnail from the Matrix process; tapping a photo or a file calls [onImage]
 * or [onFile], and a voice message plays through [player].
 */
internal class MessageAdapter(
    private val context: Context,
    private val fetch: (itemId: String, then: (Bitmap?) -> Unit) -> Unit,
    private val onImage: (MessageItem) -> Unit,
    private val onVideo: (MessageItem) -> Unit,
    private val onFile: (MessageItem) -> Unit,
    private val player: VoicePlayer,
    private val onThread: (MessageItem) -> Unit,
    private val onCot: (MessageItem) -> Unit,
    private val me: () -> String,
    private val onVote: (itemId: String, answerIds: List<String>) -> Unit,
) : BaseAdapter() {
    var items: List<MessageItem> = emptyList()
        set(value) {
            field = value
            newestOwn = value.indexOfLast { it.own && !it.isNotice() }
            notifyDataSetChanged()
        }
    private var newestOwn = -1

    // Positions as the user's coordinate format writes them, worked out once each.
    private val labels = HashMap<String, String>()

    // Thumbnails by message, asked for once each while the room is open.
    private val thumbnails =
        object : LruCache<String, Bitmap>(THUMBNAIL_BYTES) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ) = value.byteCount
        }
    private val asked = HashSet<String>()

    /** Forgets the thumbnails, as when the room closes. */
    fun clear() {
        thumbnails.evictAll()
        asked.clear()
    }

    /** The message whose actions are open: ringed in the accent, with the rest of the room dimmed. */
    var selected: String? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    /** A thread is open: its messages start no threads of their own. */
    var inThread = false

    /** A direct message: the other person's name is the room's, so their messages carry none. */
    var direct = false
    private val density = context.resources.displayMetrics.density

    override fun getCount() = items.size

    override fun getItem(position: Int) = items[position]

    override fun getItemId(position: Int) = position.toLong()

    override fun getViewTypeCount() = 2

    override fun getItemViewType(position: Int) = if (items[position].isNotice()) DAY else MESSAGE

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = if (getItemViewType(position) == DAY) day(items[position], convertView) else message(position, convertView, parent)

    // A day divider, or a call notice (docs/ux.md UX-10): a centred line, not a message.
    private fun day(
        item: MessageItem,
        reuse: View?,
    ) = ((reuse as? TextView) ?: TextView(context)).apply {
        alpha = if (selected == null) 1f else DIMMED
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.muted))
        textSize = 12f
        setPadding(0, dp(10), 0, dp(4))
        text =
            if (item.kind == RoomSummary.CALL) {
                callNotice(item)
            } else {
                DateUtils.formatDateTime(context, item.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY)
            }
    }

    private fun callNotice(item: MessageItem): String {
        val time = DateFormat.getTimeFormat(context).format(Date(item.time))
        if (item.body == MessageItem.CALL_DECLINED) return context.getString(R.string.call_declined, time)
        val who = if (item.own) context.getString(R.string.call_you) else item.senderName.orEmpty()
        val what = if (item.body == MessageItem.CALL_VOICE) R.string.call_started_voice else R.string.call_started_video
        return context.getString(what, who, time)
    }

    private fun message(
        position: Int,
        reuse: View?,
        parent: ViewGroup,
    ): View {
        val row = reuse ?: PluginLayoutInflater.inflate(context, R.layout.message_row, null)
        val item = items[position]
        val previous = items.getOrNull(position - 1)
        // A run of messages from one person within five minutes shows their name once.
        val sameRun =
            previous != null && !previous.isNotice() && previous.sender == item.sender && item.time - previous.time < RUN_MS
        (row as LinearLayout).gravity = if (item.own) Gravity.END else Gravity.START
        val chosen = selected == item.id
        row.alpha = if (selected == null || chosen) 1f else DIMMED
        row.findViewById<TextView>(R.id.sender).apply {
            visibility = if (sameRun || direct) View.GONE else View.VISIBLE
            text = item.senderName
            setTextColor(NAMES[Math.floorMod(item.sender.hashCode(), NAMES.size)].toInt())
        }
        row.findViewById<View>(R.id.bubble).background =
            GradientDrawable().apply {
                setColor(context.getColor(if (item.own) R.color.bubble_own else R.color.bubble))
                cornerRadius = 12 * density
                if (chosen) setStroke(dp(2), context.getColor(R.color.accent))
            }
        row.findViewById<TextView>(R.id.quote).apply {
            visibility = if (item.replyTo.isNullOrEmpty()) View.GONE else View.VISIBLE
            text = quote(item)
        }
        val image = item.kind == RoomSummary.IMAGE
        val video = item.kind == RoomSummary.VIDEO
        val file = item.kind == RoomSummary.FILE
        val voice = item.kind == RoomSummary.VOICE || item.kind == RoomSummary.AUDIO
        row.findViewById<View>(R.id.voice).visibility = if (voice) View.VISIBLE else View.GONE
        if (voice) voice(row, item)
        row.findViewById<ImageView>(R.id.image).apply {
            visibility = if (image || video) View.VISIBLE else View.GONE
            if (image || video) {
                val (width, height) = frame(item, parent.width)
                layoutParams =
                    layoutParams.apply {
                        this.width = width
                        this.height = height
                    }
                setImageBitmap(thumbnail(item))
                contentDescription = context.getString(if (video) R.string.video_from else R.string.image_from, item.senderName)
                onTap(this) { if (video) onVideo(item) else onImage(item) }
            } else {
                setImageDrawable(null)
                onTap(this, null)
            }
        }
        val poll = item.kind == RoomSummary.POLL
        row.findViewById<LinearLayout>(R.id.poll).apply {
            visibility = if (poll) View.VISIBLE else View.GONE
            if (poll) PollView.fill(context, this, item, me(), (parent.width * BUBBLE_SHARE).toInt()) { onVote(item.id, it) }
        }
        val body = row.findViewById<TextView>(R.id.body)
        body.apply {
            maxWidth = (parent.width * BUBBLE_SHARE).toInt()
            val words = describe(context, item.kind, item.body.orEmpty())
            val size = if (file && item.size > 0) Formatter.formatShortFileSize(context, item.size) else null
            text =
                if (video) {
                    // A video's length to play, then what its sender said about it.
                    listOf(context.getString(R.string.video_line, Voice.clock(item.duration)), item.body.orEmpty())
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                } else {
                    size?.let { context.getString(R.string.file_size, words, it) } ?: words
                }
            visibility = if (voice || poll || (image && item.body.isNullOrEmpty()) || text.isEmpty()) View.GONE else View.VISIBLE
            val faint = item.kind == RoomSummary.DELETED || item.kind == RoomSummary.UNDECRYPTABLE
            setTypeface(null, if (faint) Typeface.ITALIC else Typeface.NORMAL)
            val colour =
                when {
                    faint -> R.color.muted
                    file || video -> R.color.accent
                    else -> R.color.text
                }
            setTextColor(context.getColor(colour))
            // A file opens from its name; anywhere else on the row opens the message's options.
            when {
                file -> onTap(this) { onFile(item) }
                video -> onTap(this) { onVideo(item) }
                else -> onTap(this, null)
            }
        }
        val location = row.findViewById<TextView>(R.id.location)
        location.apply {
            maxWidth = (parent.width * BUBBLE_SHARE).toInt()
            visibility = if (item.located) View.VISIBLE else View.GONE
            if (item.located) {
                text =
                    context.getString(
                        R.string.location_chip,
                        labels.getOrPut("${item.lat},${item.lon}") { MapPosition.label(item.lat, item.lon) },
                    )
                contentDescription = context.getString(R.string.location_show)
                setOnClickListener(
                    object : View.OnClickListener {
                        override fun onClick(v: View) = MapPosition.show(item.lat, item.lon, markerTitle(item))
                    },
                )
            } else {
                setOnClickListener(null)
            }
        }
        val cot = !item.cot.isNullOrEmpty()
        row.findViewById<View>(R.id.cot_label).visibility = if (cot) View.VISIBLE else View.GONE
        row.findViewById<TextView>(R.id.cot_open).apply {
            visibility = if (cot) View.VISIBLE else View.GONE
            setText(if (item.own) R.string.cot_show else R.string.cot_on_map)
            onTap(this, if (cot) ({ onCot(item) }) else null)
        }
        link(row, item)
        row.findViewById<TextView>(R.id.thread).apply {
            val replies = if (inThread) 0 else item.threadReplies
            visibility = if (replies > 0) View.VISIBLE else View.GONE
            text = context.resources.getQuantityString(R.plurals.thread_replies, replies, replies)
            onTap(this, if (replies > 0) ({ onThread(item) }) else null)
        }
        row.findViewById<TextView>(R.id.reactions).apply {
            val keys = item.reactionKeys.orEmpty()
            visibility = if (keys.isEmpty()) View.GONE else View.VISIBLE
            text = keys.indices.joinToString("   ") { "${keys[it]} ${item.reactionCounts[it]}" }
        }
        // The time sits in the bubble's bottom-right corner. The last line of text keeps room for it, so it shares that
        // line when it fits and wraps to a line of its own when not; a bubble with no text gives it a line below.
        val meta = meta(item, position == newestOwn)
        val last = listOf(location, body).firstOrNull { it.visibility == View.VISIBLE }
        last?.text = withRoomFor(last.text, meta)
        row.findViewById<View>(R.id.content).setPadding(0, 0, 0, if (last == null) dp(META_LINE_DP) else 0)
        row.findViewById<TextView>(R.id.meta).apply {
            text = meta
            (layoutParams as FrameLayout.LayoutParams).gravity = Gravity.BOTTOM or Gravity.END
        }
        return row
    }

    // A map link's card (docs/features.md, Map links): the item as this map has it, found again at every bind and tap, as
    // the map changes under the chat. Without the item, the name the link carries, that it is not here, and the feed it
    // went to.
    private fun link(
        row: View,
        item: MessageItem,
    ) {
        val uid = item.linkUid.orEmpty()
        row.findViewById<View>(R.id.link_card).visibility = if (uid.isEmpty()) View.GONE else View.VISIBLE
        if (uid.isEmpty()) return
        val found = MapView.getMapView()?.rootGroup?.deepFindUID(uid)
        row.findViewById<TextView>(R.id.link_name).apply {
            visibility = if (found == null) View.GONE else View.VISIBLE
            // Never the link's name here: the sender's words show only for an item this map does not have.
            text = found?.let { MapLink.nameOf(it.title).ifEmpty { context.getString(R.string.share_item) } }
        }
        row.findViewById<View>(R.id.link_missing).visibility = if (found == null) View.VISIBLE else View.GONE
        row.findViewById<TextView>(R.id.link_sent_name).text = item.linkName
        row.findViewById<TextView>(R.id.link_feed).apply {
            val feed = item.linkFeed.orEmpty()
            visibility = if (found == null && feed.isNotEmpty()) View.VISIBLE else View.GONE
            text = context.getString(R.string.link_feed, feed)
        }
        row.findViewById<TextView>(R.id.link_show).apply {
            visibility = if (found == null) View.GONE else View.VISIBLE
            onTap(this) {
                MapView
                    .getMapView()
                    ?.rootGroup
                    ?.deepFindUID(uid)
                    ?.let { MapTouchController.goTo(it, true) } ?: notifyDataSetChanged()
            }
        }
    }

    // Play or pause, how far it has played, and its length, or where it is while it plays. One still sending cannot
    // play.
    private fun voice(
        row: View,
        item: MessageItem,
    ) {
        val on = player.playing == item.id
        row.findViewById<ImageButton>(R.id.voice_play).apply {
            setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play)
            contentDescription = context.getString(if (on) R.string.voice_pause else R.string.voice_play)
            val sent = item.id.startsWith("$")
            alpha = if (sent) 1f else FAINT
            onTap(this, if (sent) ({ player.toggle(item) }) else null)
            // Not focusable: a focusable button in a list row keeps the row's own tap, so a voice message would have
            // no card.
            isFocusable = false
        }
        row.findViewById<ProgressBar>(R.id.voice_progress).progress = (player.progress(item.id) * PROGRESS_MAX).toInt()
        val at = player.position(item.id)
        row.findViewById<TextView>(R.id.voice_time).text = Voice.clock(if (at >= 0) at else item.duration)
    }

    // The thumbnail, or null while it is on its way: the row shows again when it arrives.
    private fun thumbnail(item: MessageItem): Bitmap? {
        thumbnails.get(item.id)?.let { return it }
        if (item.id.startsWith("$") && asked.add(item.id)) {
            fetch(item.id) { picture ->
                if (picture != null && item.id in asked) {
                    thumbnails.put(item.id, picture)
                    notifyDataSetChanged()
                }
            }
        }
        return null
    }

    // A photo's frame in the bubble: its shape, within bounds, so the row does not jump when the picture arrives.
    private fun frame(
        item: MessageItem,
        rowWidth: Int,
    ): Pair<Int, Int> {
        val width = if (rowWidth > 0) minOf(dp(IMAGE_DP), (rowWidth * BUBBLE_SHARE).toInt()) else dp(IMAGE_DP)
        val ratio = if (item.width > 0 && item.height > 0) item.height.toFloat() / item.width else 1f
        return width to (width * ratio).toInt().coerceIn(dp(IMAGE_DP / 3), dp(IMAGE_DP * 4 / 3))
    }

    // A listener, or none: a view without one must not swallow the tap that opens the row's options.
    private fun onTap(
        view: View,
        then: (() -> Unit)?,
    ) {
        if (then == null) {
            view.setOnClickListener(null)
            view.isClickable = false
            return
        }
        view.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = then()
            },
        )
    }

    private fun quote(item: MessageItem) =
        if (item.replyName.isNullOrEmpty()) {
            "…"
        } else {
            context.getString(R.string.preview_sender, item.replyName, describe(context, item.replyKind, item.replyBody.orEmpty()))
        }

    // Time, then whichever applies: edited, sending, not sent, and who has read the newest of your own messages.
    private fun meta(
        item: MessageItem,
        newestOfMine: Boolean,
    ) = buildList {
        add(DateFormat.getTimeFormat(context).format(Date(item.time)))
        if (item.edited) add(context.getString(R.string.meta_edited))
        when (item.sendState) {
            MessageItem.SENDING -> add(context.getString(R.string.meta_sending))
            MessageItem.FAILED -> add(context.getString(R.string.meta_failed))
            else -> if (newestOfMine && item.readBy > 0) add(context.getString(R.string.meta_read_by, item.readBy))
        }
    }.joinToString(", ")

    // [text], then room for [meta]: the same words at its size, unbreakable and transparent, for the corner to cover.
    private fun withRoomFor(
        text: CharSequence,
        meta: String,
    ): CharSequence {
        val start = text.length
        return SpannableStringBuilder(text).append(GAP).append(meta.replace(' ', NBSP)).apply {
            setSpan(AbsoluteSizeSpan(META_SP, true), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(Color.TRANSPARENT), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun markerTitle(item: MessageItem) = item.senderName + " " + DateFormat.getTimeFormat(context).format(Date(item.time))

    private fun dp(value: Int) = (value * density).toInt()

    private companion object {
        const val NBSP = '\u00A0'
        const val GAP = "\u00A0\u00A0\u00A0"
        const val META_SP = 11
        const val META_LINE_DP = 16

        const val DAY = 0
        const val MESSAGE = 1
        const val RUN_MS = 5 * 60_000L
        const val BUBBLE_SHARE = 0.78
        const val DIMMED = 0.35f
        const val FAINT = 0.4f
        const val PROGRESS_MAX = 1000
        const val IMAGE_DP = 240
        const val THUMBNAIL_BYTES = 16 * 1024 * 1024

        // Name colours that stay readable on the dark pane.
        val NAMES = longArrayOf(0xFF3FD6E8, 0xFFE8B93F, 0xFF8FD694, 0xFFF4998C, 0xFFC49BE8, 0xFF7FB0F0)
    }
}

/** A row that is not a message: a day divider or a call notice. Nothing is done to it. */
internal fun MessageItem.isNotice() = kind == MessageItem.DAY || kind == RoomSummary.CALL

/** A message as words: its text, or what it is when it has none to show here. */
internal fun describe(
    context: Context,
    kind: Int,
    body: String,
): String =
    when (kind) {
        RoomSummary.TEXT -> body
        RoomSummary.FILE -> context.getString(R.string.kind_file, body)
        RoomSummary.IMAGE -> body.ifEmpty { context.getString(R.string.kind_image) }
        RoomSummary.VOICE -> context.getString(R.string.kind_voice)
        RoomSummary.AUDIO -> context.getString(R.string.kind_audio)
        RoomSummary.VIDEO -> context.getString(R.string.kind_video)
        RoomSummary.LOCATION -> body.ifEmpty { context.getString(R.string.kind_location) }
        RoomSummary.DELETED -> context.getString(R.string.kind_deleted)
        RoomSummary.UNDECRYPTABLE -> context.getString(R.string.kind_undecryptable)
        RoomSummary.CALL -> context.getString(R.string.kind_call)
        RoomSummary.POLL -> context.getString(R.string.kind_poll, body)
        RoomSummary.LIVE -> context.getString(if (body.isEmpty()) R.string.kind_live_ended else R.string.kind_live)
        else -> context.getString(R.string.kind_elsewhere)
    }
