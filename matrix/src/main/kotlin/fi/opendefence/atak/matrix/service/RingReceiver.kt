package fi.opendefence.atak.matrix.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The ring's Decline (docs/features.md, Calls). Not exported: only the ring notification's PendingIntent reaches it.
 */
class RingReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        Ringer.init(context)
        if (intent.action == Ringer.DECLINE) intent.getStringExtra(Ringer.ROOM)?.let(Ringer::decline)
    }
}
