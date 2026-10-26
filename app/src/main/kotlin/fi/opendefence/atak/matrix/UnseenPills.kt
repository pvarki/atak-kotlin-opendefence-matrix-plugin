package fi.opendefence.atak.matrix

import android.view.View
import android.view.ViewTreeObserver
import android.widget.AbsListView
import android.widget.ListView
import fi.opendefence.atak.matrix.core.ChatOrder

/**
 * Unread chats out of view (docs/features.md, Chat list): while one is scrolled off the chat list, a pill at that edge
 * says so, and a tap scrolls to the nearest. Only over the chats themselves, never over search results.
 */
internal class UnseenPills(
    private val list: ListView,
    private val up: View,
    private val down: View,
    private val rooms: RoomAdapter,
) {
    private var above: Int? = null
    private var below: Int? = null
    private var shown = false to false // the pills above and below, as last shown

    init {
        list.setOnScrollListener(
            object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(
                    view: AbsListView,
                    scrollState: Int,
                ) = Unit

                override fun onScroll(
                    view: AbsListView,
                    first: Int,
                    visible: Int,
                    total: Int,
                ) = update()
            },
        )
        // New rows, a search, or the pane's size: any layout may change what is out of view.
        list.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() = update()
            },
        )
        onClick(up) { above?.let(list::smoothScrollToPosition) }
        onClick(down) { below?.let(list::smoothScrollToPosition) }
    }

    private fun update() {
        val unread = if (list.adapter === rooms && list.visibility == View.VISIBLE) rooms.unread else emptyList()
        // A row cut by the list's edge counts as seen while its middle shows, and as out of view once it does not.
        val topHidden = list.getChildAt(0)?.let { (it.top + it.bottom) / 2 < 0 } == true
        val footHidden = list.getChildAt(list.childCount - 1)?.let { (it.top + it.bottom) / 2 > list.height } == true
        above = ChatOrder.above(unread, list.firstVisiblePosition + if (topHidden) 1 else 0)
        below = ChatOrder.below(unread, list.lastVisiblePosition - if (footHidden) 1 else 0)
        val now = (above != null) to (below != null)
        if (now == shown) return
        shown = now
        // After the layout pass that called this: a view shown during one stays unlaid out, with no size.
        list.post(
            object : Runnable {
                override fun run() {
                    up.visibility = if (shown.first) View.VISIBLE else View.GONE
                    down.visibility = if (shown.second) View.VISIBLE else View.GONE
                }
            },
        )
    }

    private fun onClick(
        view: View,
        then: () -> Unit,
    ) = view.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )
}
