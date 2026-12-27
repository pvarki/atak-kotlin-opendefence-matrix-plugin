package fi.opendefence.atak.matrix.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.util.Rational
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.json.JSONObject
import java.io.File

/**
 * The call screen (docs/features.md, Calls; docs/decisions.md B17): Element Call, from the deployment's
 * `call.<domain>`, in a web view of its own process, `:call`. It is not exported; ATAK opens it through the
 * PendingIntent MatrixService hands out. The page talks to the Matrix process's widget driver through CallService, in
 * widget API messages only: it never holds the Matrix token. This class and its Page and Chrome are the only ones
 * allowed android.webkit (gradle/class-scan-exceptions-matrix.txt).
 */
class CallActivity : Activity() {
    private lateinit var web: WebView
    private val main = Handler(Looper.getMainLooper())
    private var service: ICallService? = null
    private var origin = ""
    private var listening = false
    private var asking = false

    // The call's page, once the Matrix process gave it and Element Call answered: it loads after the permissions.
    private var pending = ""
    private var widgetId: String? = null

    // Element Call is a script: the reviewed relaxation of docs/decisions.md B17 (docs/security/calls.md).
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Answered on a locked phone, the call shows over the lock screen, as a phone call does; started calls do not.
        if (intent.getBooleanExtra(ANSWERED, false)) setShowWhenLocked(true)
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        web = WebView(this)
        setContentView(web)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true // Element Call keeps its state in the page's storage
            mediaPlaybackRequiresUserGesture = false // the other side's audio starts without a tap
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        web.webViewClient = Page()
        web.webChromeClient = Chrome()
        web.addJavascriptInterface(Bridge(), BRIDGE)
        // Back keeps the call: it goes to a small window over the map. Element Call's own button hangs up.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                object : OnBackInvokedCallback {
                    override fun onBackInvoked() = shrink(back = true)
                },
            )
        }
        // The call's page first: the camera, microphone and notifications are asked for only when Element Call answers.
        bindService(Intent(this, CallService::class.java), connection, BIND_AUTO_CREATE)
    }

    // Element Call answers: ask for what the call needs, then start it.
    private fun permitted(url: String) {
        pending = url
        var needed = if (intent.getBooleanExtra(VIDEO, false)) VIDEO_PERMISSIONS else VOICE_PERMISSIONS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) needed = needed + Manifest.permission.POST_NOTIFICATIONS
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            start()
        } else {
            asking = true
            requestPermissions(missing.toTypedArray(), ASK)
        }
    }

    // Denied, the call still opens: the page shows that it has no microphone or camera.
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        asking = false
        start()
    }

    private fun start() {
        startForegroundService(Intent(this, CallForeground::class.java).putExtra(VIDEO, intent.getBooleanExtra(VIDEO, false)))
        load(pending)
    }

    @Deprecated("Back before Android 13")
    override fun onBackPressed() = shrink(back = true)

    // Home, or the recent-apps switch, while in a call: the call stays on screen, small. Android also says this when
    // its own permission prompt opens over the call, which must stay.
    override fun onUserLeaveHint() = shrink(back = false)

    private fun shrink(back: Boolean) {
        if (asking || isInPictureInPictureMode) return
        val shape = PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).build()
        val small = listening && runCatching { enterPictureInPictureMode(shape) }.getOrDefault(false)
        // Without picture-in-picture (the user may turn it off), Back still leaves the call running behind the map.
        if (!small && back) moveTaskToBack(true)
    }

    // The ongoing-call notification: its tap brings the call back; its Hang up ends it.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == HANG_UP) hangUp()
    }

    // Asks Element Call to leave, as its host would, so the others see it go at once; closes regardless soon after.
    private fun hangUp() {
        val id = widgetId
        if (listening && id != null) {
            val request = JSONObject().put("api", "toWidget").put("widgetId", id).put("requestId", "odmatrix-hangup")
            deliver(request.put("action", HANGUP).put("data", JSONObject()).toString())
        }
        main.postDelayed({ finish() }, HANG_UP_GRACE_MS)
    }

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName,
                binder: IBinder,
            ) {
                val s = ICallService.Stub.asInterface(binder)
                service = s
                val room = intent.getStringExtra(ROOM).orEmpty()
                val video = intent.getBooleanExtra(VIDEO, false)
                // open() waits for the Matrix process's thread: never on this one.
                Thread {
                    val url = runCatching { s.open(room, video) }.getOrDefault("")
                    val answers = url.isNotEmpty() && CallWidgets.serves(url)
                    main.post { if (answers) permitted(url) else unavailable() }
                }.start()
            }

            // The Matrix process died: the call cannot go on.
            override fun onServiceDisconnected(name: ComponentName) = finish()
        }

    private fun load(url: String) {
        val page = Uri.parse(url)
        if (url.isEmpty() || page.scheme == null || page.authority == null) {
            Log.w(TAG, "the call could not start")
            finish()
            return
        }
        origin = "${page.scheme}://${page.authority}"
        widgetId = Uri.parse("${CallWidgets.HOST}/" + page.fragment.orEmpty()).getQueryParameter("widgetId")
        // As a Matrix client hosts any widget: Element Call in an iframe of a page of its own, which listens before
        // Element Call loads. Each side takes messages from the other's origin only.
        web.loadDataWithBaseURL("${CallWidgets.HOST}/", host(url), "text/html", "utf-8", null)
    }

    // The page: Element Call's iframe, sandboxed so that it cannot navigate this screen, and the message relay.
    private fun host(url: String) =
        """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#101418}iframe{border:0;width:100%;height:100%;display:block}</style>
</head><body><iframe id="call" allow="camera;microphone;autoplay;fullscreen"
sandbox="allow-scripts allow-same-origin allow-forms allow-modals"></iframe><script>
var call=document.getElementById('call'),from=${JSONObject.quote(origin)};
window.addEventListener('message',function(e){
if(e.origin===from&&e.source===call.contentWindow)$BRIDGE.postMessage(JSON.stringify(e.data));});
function toWidget(m){call.contentWindow.postMessage(m,from);}
call.src=${JSONObject.quote(url)};
</script></body></html>"""

    private fun sameOrigin(uri: Uri?) = uri != null && origin.isNotEmpty() && "${uri.scheme}://${uri.authority}" == origin

    // A widget API message for Element Call, through the page's relay.
    private fun deliver(message: String) = web.evaluateJavascript("toWidget(JSON.parse(${JSONObject.quote(message)}))", null)

    private val widget =
        object : ICallWidget.Stub() {
            override fun toWidget(message: String?) {
                if (message != null) main.post { deliver(message) }
            }

            override fun ended() {
                main.post { finish() }
            }

            override fun hangUp() {
                main.post { this@CallActivity.hangUp() }
            }
        }

    override fun onDestroy() {
        stopService(Intent(this, CallForeground::class.java))
        if (service != null) runCatching { unbindService(connection) } // CallService closes the widget driver
        service = null
        web.destroy()
        super.onDestroy()
    }

    // The page never navigates; Element Call's frame stays on its own origin. Anything else is refused, never opened.
    private inner class Page : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ) = request.isForMainFrame || !sameOrigin(request.url)

        // The page and its relay are up: the widget driver may talk to Element Call now.
        override fun onPageFinished(
            view: WebView,
            url: String?,
        ) {
            if (listening || url?.startsWith(CallWidgets.HOST) != true) return
            listening = true
            runCatching { service?.ready(widget) }
        }

        // Element Call's page itself did not load: this deployment does not serve it (docs/platform.md, P14), or cannot
        // be reached.
        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) = unavailable(request)

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) = unavailable(request)
    }

    private fun unavailable(request: WebResourceRequest) {
        if (!sameOrigin(request.url) || request.url.path != "/room") return // one of its files: the page copes
        unavailable()
    }

    private fun unavailable() {
        Toast.makeText(this, R.string.matrix_call_unavailable, Toast.LENGTH_LONG).show()
        finish()
    }

    // The microphone and camera, for Element Call's origin alone.
    private inner class Chrome : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            val media = setOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE, PermissionRequest.RESOURCE_VIDEO_CAPTURE)
            if (sameOrigin(request.origin) && request.resources.all { it in media }) {
                request.grant(request.resources)
            } else {
                request.deny()
            }
        }
    }

    // Element Call's widget API messages, from the page's relay.
    private inner class Bridge {
        @JavascriptInterface
        fun postMessage(message: String) {
            runCatching { service?.fromWidget(message) }
            when (request(message)) {
                CLOSE -> main.post { finish() }
                HANGUP -> main.postDelayed({ finish() }, HANG_UP_GRACE_MS) // its leave goes out first
            }
        }
    }

    // The action of a request Element Call makes of its host; "" for anything else.
    private fun request(message: String) =
        runCatching {
            val m = JSONObject(message)
            if (m.optString("api") == "fromWidget" && !m.has("response")) m.optString("action") else ""
        }.getOrDefault("")

    companion object {
        const val ROOM = "room"
        const val VIDEO = "video"
        const val ANSWERED = "answered"
        const val HANG_UP = "fi.opendefence.atak.matrix.HANG_UP"
        private const val HANG_UP_GRACE_MS = 1500L
        private const val ASK = 1
        private const val BRIDGE = "odmatrixCall"
        private val VOICE_PERMISSIONS = listOf(Manifest.permission.RECORD_AUDIO)
        private val VIDEO_PERMISSIONS = VOICE_PERMISSIONS + Manifest.permission.CAMERA

        // The page's own data, which WebView keeps outside the Matrix folders: its storage, cookies, cache, textures and
        // its settings file.
        fun webData(context: Context): List<File> =
            listOf(
                File(context.dataDir, "app_webview"),
                File(context.noBackupFilesDir, ".webview"),
                File(context.cacheDir, "WebView"),
                File(context.dataDir, "app_textures"),
                File(context.dataDir, "shared_prefs/WebViewChromiumPrefs.xml"),
            )

        // Element Call's hang-up, which its host may also ask of it, and its request to be closed.
        private const val HANGUP = "im.vector.hangup"
        private const val CLOSE = "io.element.close"
    }
}
