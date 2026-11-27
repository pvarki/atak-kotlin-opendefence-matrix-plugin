package fi.opendefence.atak.matrix

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import com.atakmap.android.maps.MapView
import com.atakmap.comms.CommsMapComponent
import com.atakmap.comms.CotServiceRemote
import fi.opendefence.atak.matrix.core.AutoSignIn

/**
 * Starts the sign-in the first time ATAK is connected to a deployment (docs/features.md, Sign-in; [AutoSignIn]
 * decides): zero-touch where it can, otherwise an offer to sign in; the browser never opens by itself. It looks when
 * ATAK's TAK outputs change, when ATAK comes to the front, and when the Matrix process reports nobody signed in. The
 * deployments already started, or signed in to, are kept in ATAK's storage, so each gets this once. It tells [changed] first,
 * so the sign-in card follows ATAK's TAK connection.
 */
internal class SignInTrigger(
    private val signedOut: () -> Boolean,
    private val serverName: () -> String?,
    private val signIn: () -> Unit,
    private val changed: () -> Unit,
) {
    private val prefs by lazy { Prefs.get() }
    private val main = Handler(Looper.getMainLooper())

    // ATAK calls its output listeners one after another, TAKServerListener's among them: look once they have all run.
    private val look =
        object : Runnable {
            override fun run() {
                changed()
                val tried = prefs.getStringSet(KEY_TRIED, null).orEmpty()
                val inFront = MapView.getMapView()?.hasWindowFocus() == true
                val server = AutoSignIn.serverToStart(signedOut(), inFront, serverName(), tried) ?: return
                prefs.edit().putStringSet(KEY_TRIED, tried + server).apply()
                signIn()
            }
        }

    private val outputs =
        object : CotServiceRemote.OutputsChangedListener {
            override fun onCotOutputUpdated(data: Bundle?) = check()

            override fun onCotOutputRemoved(data: Bundle?) = Unit
        }

    private val focus =
        object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if (hasFocus) check()
            }
        }

    fun start() {
        CommsMapComponent.getInstance()?.addOutputsChangedListener(outputs)
        MapView.getMapView()?.viewTreeObserver?.addOnWindowFocusChangeListener(focus)
    }

    fun stop() {
        main.removeCallbacks(look)
        CommsMapComponent.getInstance()?.removeOutputsChangedListener(outputs)
        MapView.getMapView()?.viewTreeObserver?.removeOnWindowFocusChangeListener(focus)
    }

    /** The user is signed in to [server]: it counts as tried, so a later sign-out is never undone by itself. */
    fun signedIn(server: String) {
        val tried = prefs.getStringSet(KEY_TRIED, null).orEmpty()
        if (server.isNotEmpty() && server !in tried) prefs.edit().putStringSet(KEY_TRIED, tried + server).apply()
    }

    /** Looks again soon; a burst of events looks once. */
    fun check() {
        main.removeCallbacks(look)
        main.post(look)
    }

    private companion object {
        const val KEY_TRIED = "auto_sign_in_tried"
    }
}
