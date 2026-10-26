package fi.opendefence.atak.matrix.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps a call going while its screen is not in front (docs/features.md, Calls). Android freezes a process in the
 * background, and gives the microphone and camera only to one in front or with a foreground service of that type. Its
 * notification brings the call back, or hangs up. It runs in the call screen's process, from the call's start to its
 * end.
 */
class CallForeground : Service() {
    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val granted = { p: String -> checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED }
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            stopSelf() // no call to keep going without a microphone
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            startForeground(ONGOING, ongoing()) // Android 9 and 10 have no microphone or camera types
            return START_NOT_STICKY
        }
        // Only the kinds whose permission the user gave: a type without its permission is refused.
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (intent?.getBooleanExtra(CallActivity.VIDEO, false) == true && granted(Manifest.permission.CAMERA)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        startForeground(ONGOING, ongoing(), types)
        return START_NOT_STICKY
    }

    private fun ongoing(): Notification {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.matrix_call_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val back = Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val hangUp = Intent(back).setAction(CallActivity.HANG_UP)
        return Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.matrix_ic_call)
            .setContentTitle(getString(R.string.matrix_call_ongoing))
            .setContentText(getString(R.string.matrix_call_return))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setContentIntent(PendingIntent.getActivity(this, 0, back, PendingIntent.FLAG_IMMUTABLE))
            .addAction(
                Notification.Action
                    .Builder(
                        null,
                        getString(R.string.matrix_call_hang_up),
                        PendingIntent.getActivity(this, 1, hangUp, PendingIntent.FLAG_IMMUTABLE),
                    ).build(),
            ).build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "matrix_calls"
        const val ONGOING = 1
    }
}
