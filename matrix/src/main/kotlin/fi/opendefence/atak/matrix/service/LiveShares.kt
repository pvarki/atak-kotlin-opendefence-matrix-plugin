package fi.opendefence.atak.matrix.service

import android.util.Log
import fi.opendefence.atak.matrix.ipc.LiveShare
import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.LiveLocationShare
import org.matrix.rustcomponents.sdk.LiveLocationShareUpdate
import org.matrix.rustcomponents.sdk.LiveLocationsListener
import org.matrix.rustcomponents.sdk.LiveLocationsObserver
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.TaskHandle
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Live location shares in the rooms the user is in (docs/features.md, Live locations), through the SDK's per-room
 * observer. ATAK's side gets them all, at most every [EVERY_MS], and decides what reaches the map.
 */
internal object LiveShares {
    private const val EVERY_MS = 5_000L
    private const val MAX = 200

    private class Watch(
        val room: Room,
        val observer: LiveLocationsObserver,
    ) {
        var handle: TaskHandle? = null
        val shares = mutableListOf<LiveLocationShare>()
    }

    private val work = Executors.newSingleThreadScheduledExecutor { Thread(it, "odmatrix-live") }
    private val watched = mutableMapOf<String, Watch>()
    private var due: ScheduledFuture<*>? = null
    private var lastMs = 0L

    @Volatile var snapshot: List<LiveShare> = emptyList()
        private set

    /** The rooms the user is in now: watch the new ones, forget the ones left. */
    fun track(roomIds: Set<String>) =
        work.execute {
            (watched.keys - roomIds).forEach { forget(it) }
            (roomIds - watched.keys).forEach { id ->
                try {
                    val room = Rooms.room(id)
                    val watch = Watch(room, runBlocking { room.liveLocationsObserver() })
                    watch.handle = watch.observer.subscribe(listener(id))
                    watched[id] = watch
                } catch (e: Exception) {
                    Log.w(TAG, "live locations not watched in a room", e)
                }
            }
        }

    fun stop() =
        work.execute {
            watched.keys.toList().forEach { forget(it) }
            due?.cancel(false)
            due = null
            snapshot = emptyList()
            Matrix.publishLiveLocations(snapshot)
        }

    private fun forget(roomId: String) {
        val watch = watched.remove(roomId) ?: return
        runCatching { watch.handle?.cancel() }
        if (watch.shares.isNotEmpty()) publishSoon()
    }

    private fun listener(roomId: String) =
        object : LiveLocationsListener {
            override fun onUpdate(updates: List<LiveLocationShareUpdate>) =
                work.execute {
                    val shares = watched[roomId]?.shares ?: return@execute
                    try {
                        updates.forEach { apply(shares, it) }
                    } catch (e: Exception) {
                        Log.w(TAG, "a live location update did not apply", e)
                        shares.clear()
                    }
                    publishSoon()
                }
        }

    private fun apply(
        shares: MutableList<LiveLocationShare>,
        update: LiveLocationShareUpdate,
    ) {
        when (update) {
            is LiveLocationShareUpdate.Append -> {
                shares += update.values
            }

            is LiveLocationShareUpdate.Clear -> {
                shares.clear()
            }

            is LiveLocationShareUpdate.PushFront -> {
                shares.add(0, update.value)
            }

            is LiveLocationShareUpdate.PushBack -> {
                shares += update.value
            }

            is LiveLocationShareUpdate.PopFront -> {
                shares.removeAt(0)
            }

            is LiveLocationShareUpdate.PopBack -> {
                shares.removeAt(shares.lastIndex)
            }

            is LiveLocationShareUpdate.Insert -> {
                shares.add(update.index.toInt(), update.value)
            }

            is LiveLocationShareUpdate.Set -> {
                shares[update.index.toInt()] = update.value
            }

            is LiveLocationShareUpdate.Remove -> {
                shares.removeAt(update.index.toInt())
            }

            is LiveLocationShareUpdate.Truncate -> {
                shares.subList(update.length.toInt(), shares.size).clear()
            }

            is LiveLocationShareUpdate.Reset -> {
                shares.clear()
                shares += update.values
            }
        }
    }

    // At most one publish every EVERY_MS, and always one after the last change.
    private fun publishSoon() {
        if (due != null) return
        val wait = (lastMs + EVERY_MS - System.currentTimeMillis()).coerceAtLeast(0)
        due =
            work.schedule(
                {
                    due = null
                    lastMs = System.currentTimeMillis()
                    publish()
                },
                wait,
                TimeUnit.MILLISECONDS,
            )
    }

    private fun publish() {
        snapshot =
            watched.values
                .flatMap { watch -> watch.shares.map { parcel(watch.room, it) } }
                .take(MAX)
        Matrix.publishLiveLocations(snapshot)
    }

    private fun parcel(
        room: Room,
        share: LiveLocationShare,
    ) = LiveShare().apply {
        userId = share.userId
        name = runCatching { runBlocking { room.memberDisplayName(share.userId) } }.getOrNull() ?: share.userId
        startMs = share.startTs.toLong()
        timeoutMs = share.timeout.toLong()
        geoUri = share.lastLocation?.location?.geoUri
        fixMs = share.lastLocation?.ts?.toLong() ?: 0
    }
}
