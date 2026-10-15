package fi.opendefence.atak.matrix.service

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import fi.opendefence.atak.matrix.ipc.IMatrixListener
import fi.opendefence.atak.matrix.ipc.IMatrixService

/** The Matrix process's binder (PLAN.md §5). Every transaction passes CallerGate first. */
class MatrixService : Service() {
    private lateinit var gate: CallerGate

    override fun onCreate() {
        super.onCreate()
        gate = CallerGate(packageManager, CallerGate.pins(BuildConfig.ATAK_SIGNERS))
        Matrix.init(this)
    }

    private val binder =
        object : IMatrixService.Stub() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                gate.check(Binder.getCallingUid())
                return super.onTransact(code, data, reply, flags)
            }

            override fun apiVersion(): Int = API_VERSION

            override fun attach(listener: IMatrixListener?) {
                listener?.let(Matrix::attach)
            }

            override fun beginSignIn(
                serverName: String?,
                extraCaPem: String?,
            ): String = Matrix.beginSignIn(serverName.orEmpty(), extraCaPem)

            override fun signOut() {
                Matrix.signOut()
            }
        }

    override fun onBind(intent: Intent): IBinder = binder

    companion object {
        const val API_VERSION = 1
    }
}
