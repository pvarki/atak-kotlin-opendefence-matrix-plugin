package fi.opendefence.atak.matrix.service

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import fi.opendefence.atak.matrix.ipc.IMatrixService

/**
 * Lets calls ring on this phone (docs/features.md, Calls): asks for the plugin's notifications, and on Android 14 and
 * later opens the setting for its full-screen ring. It shows nothing of its own, is not exported, and opens only
 * through the PendingIntent MatrixService hands ATAK's side when the user taps Allow.
 */
class CallAlertsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val asking = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (asking && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), ASK)
        } else {
            next()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when {
            granted -> next()

            // Android no longer asks: its settings are the only way left, and the user asked for this.
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) -> settings(notificationSettings())

            else -> finish() // the user said no just now
        }
    }

    private fun next() {
        val missing = missing(this)
        when {
            missing and IMatrixService.CALL_ALERTS_NO_RING != 0 -> {
                settings(notificationSettings())
            }

            missing and IMatrixService.CALL_ALERTS_NO_LOCK_SCREEN != 0 && Build.VERSION.SDK_INT >= 34 -> {
                settings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }

            else -> {
                finish()
            }
        }
    }

    private fun notificationSettings() = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

    private fun settings(page: Intent) {
        runCatching { startActivity(page) }
        finish()
    }

    companion object {
        private const val ASK = 1

        /** What keeps calls from ringing here, as IMatrixService.callAlerts says; 0 when they ring. */
        fun missing(context: Context): Int {
            val notifications = context.getSystemService(NotificationManager::class.java)
            val ringOff = notifications.getNotificationChannel(Ringer.CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
            var missing = 0
            if (!notifications.areNotificationsEnabled() || ringOff) missing = missing or IMatrixService.CALL_ALERTS_NO_RING
            if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) {
                missing = missing or IMatrixService.CALL_ALERTS_NO_LOCK_SCREEN
            }
            return missing
        }
    }
}
