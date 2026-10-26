package fi.opendefence.atak.matrix.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * MAS's OAuth redirect lands here, in the Matrix process (docs/security.md, attack 4). It takes only the redirect URI
 * and hands it to the sign-in in progress, whose state and PKCE the SDK checks; then it puts ATAK back in front.
 */
class LoginActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Matrix.init(this)
        val uri = intent?.data
        if (uri != null && uri.scheme == "fi.opendefence.atak.matrix" && uri.path == "/callback") Matrix.finishSignIn(uri.toString())
        packageManager.getLaunchIntentForPackage(CallerGate.ATAK)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        finish()
    }
}
