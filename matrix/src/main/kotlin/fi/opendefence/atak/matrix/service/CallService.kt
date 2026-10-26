package fi.opendefence.atak.matrix.service

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process

/**
 * The call screen's binder into the Matrix process (docs/features.md, Calls). The manifest does not export it; every
 * transaction checks again that the caller is the plugin's own UID.
 */
class CallService : Service() {
    override fun onCreate() {
        super.onCreate()
        Matrix.init(this)
    }

    private val binder =
        object : ICallService.Stub() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("not this plugin")
                return super.onTransact(code, data, reply, flags)
            }

            override fun open(
                roomId: String?,
                video: Boolean,
            ): String = CallWidgets.open(roomId.orEmpty(), video)

            override fun ready(widget: ICallWidget?) {
                widget?.let(CallWidgets::ready)
            }

            override fun fromWidget(message: String?) {
                message?.let(CallWidgets::fromWidget)
            }

            override fun close() = CallWidgets.close()
        }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onUnbind(intent: Intent): Boolean {
        CallWidgets.close() // the call screen went away
        return false
    }
}
