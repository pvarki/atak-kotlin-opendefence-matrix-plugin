package fi.opendefence.atak.matrix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.atak.plugins.impl.PluginContextProvider
import com.atak.plugins.impl.PluginLayoutInflater
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.MapView
import com.atakmap.app.preferences.ToolsPreferenceFragment
import com.atakmap.comms.TAKServerListener
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.OdMain
import fi.opendefence.atak.matrix.core.OtherServer
import fi.opendefence.atak.matrix.core.PaneFit
import fi.opendefence.atak.matrix.core.PluginLog
import fi.opendefence.atak.matrix.core.ReportDraft
import fi.opendefence.atak.matrix.core.ServerName
import fi.opendefence.atak.matrix.ipc.IMatrixService
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomSummary
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * The plugin's composition root in ATAK's process. ATAK creates it from assets/plugin.xml; whatever onStart
 * registers, onStop unregisters. Matrix itself runs in the plugin's own process, behind [MatrixLink]. The pane shows
 * one screen at a time: sign-in, chats, a room and its info, new message, new room or settings (docs/ux.md).
 */
class MatrixPlugin(
    services: IServiceController,
) : IPlugin {
    // In the phone's language: ATAK keeps its own at en-US (PhoneLanguage).
    private val context: Context =
        PhoneLanguage
            .of(requireNotNull(services.getService(PluginContextProvider::class.java)).pluginContext)
            .apply { setTheme(R.style.PluginTheme) }
    private val ui: IHostUIService? = services.getService(IHostUIService::class.java)
    private val log = PluginLog(TAG)
    private val root: FrameLayout = (inflate(R.layout.pane) as FrameLayout).apply { setBackgroundColor(context.getColor(R.color.pane)) }

    private val signin = inflate(R.layout.signin)
    private val status: TextView = signin.findViewById(R.id.status)
    private val action: Button = signin.findViewById(R.id.action)
    private val title: TextView = signin.findViewById(R.id.signin_title)
    private val otherServer: EditText = signin.findViewById(R.id.other_server)
    private val otherCancel: Button = signin.findViewById(R.id.other_cancel)
    private val hint: TextView = signin.findViewById(R.id.signin_hint)

    private val chats = inflate(R.layout.chats)
    private val rooms = RoomAdapter(context)
    private val roomList: ListView = chats.findViewById(R.id.rooms)
    private val empty: TextView = chats.findViewById(R.id.empty)
    private val attention: View = chats.findViewById(R.id.attention)
    private val offline: View = chats.findViewById(R.id.offline)
    private val attentionIcon: ImageView = chats.findViewById(R.id.attention_icon)
    private val attentionText: TextView = chats.findViewById(R.id.attention_text)

    private val settings = inflate(R.layout.settings)
    private val account: TextView = settings.findViewById(R.id.account)
    private val securitySummary: TextView = settings.findViewById(R.id.security_summary)
    private val callsSummary: TextView = settings.findViewById(R.id.calls_summary)
    private val callsAllow: View = settings.findViewById(R.id.calls_allow)
    private val linkChatRow: View = settings.findViewById(R.id.link_chat_row)
    private val linkChatSummary: TextView = settings.findViewById(R.id.link_chat_summary)
    private val linkRecipientRow: View = settings.findViewById(R.id.link_recipient_row)
    private val linkRecipientSummary: TextView = settings.findViewById(R.id.link_recipient_summary)
    private var securityNeed: Pair<Int, Int>? = null
    private var callAlerts = 0
    private var callAlertsCheckedAt = 0L

    private val licences = inflate(R.layout.licences)
    private val licencesText: TextView = licences.findViewById(R.id.licences_text)

    private val notifier: Notifier = Notifier(context) { odMain.unread(it) }
    private val link =
        MatrixLink(context, log, ::show, ::showSecurity, ::showRooms, { MatrixPreferences.serversOf(Prefs.get()) }) { online ->
            offline.visibility =
                if (online) View.GONE else View.VISIBLE
        }
    private val attach = Attach(context) { room.stage(it) }

    // TAK contacts are the deployment's users: its server name from ATAK, or from the session when ATAK's TAK link is
    // down; none on another server.
    private val live = LiveMarkers(context) { serverName() ?: userId.substringAfter(':', "").takeIf { onDeployment && it.isNotEmpty() } }
    private val roomPicker = RoomPicker(context) { rooms.rooms }
    private val linkDefaults = LinkDefaults(context, roomPicker)
    private val room: RoomScreen =
        RoomScreen(
            context,
            link,
            ::paneShowing,
            attach,
            ::viewImage,
            ::viewVideo,
            { Files.open(context, link, it) },
            { CotImport.place(context, it, userId) },
            { userId },
            linkDefaults::recipient,
        ) { closeRoom() }
    private val photo =
        ImageScreen(context, link, ::closeImage) { item ->
            closeImage()
            room.answer(item)
        }
    private var photoPane: Pane? = null
    private val video =
        VideoScreen(context, link, ::closeVideo) { item ->
            closeVideo()
            room.answer(item)
        }
    private var videoPane: Pane? = null
    private val search: ChatSearch = ChatSearch(context, chats, link, rooms, roomList, empty, ::openRoom, ::messagePerson)
    private val newRoom: NewRoomScreen = NewRoomScreen(context, link, { showScreen(people.view) }, ::openRoom)
    private val people: PeopleScreen =
        PeopleScreen(context, link, { showScreen(chats) }, ::openRoom, { room.call(it) }) { space ->
            newRoom.show(space)
            showScreen(newRoom.view)
        }
    private val roomInfo: RoomInfoScreen =
        RoomInfoScreen(context, link, { userId }, { showScreen(room.view) }, ::inviteTo, ::messagePerson, ::closeRoom) {
            room.renamed(it)
        }
    private val fromMap = MapMessage(context, ::serverName, { signedIn }, ::messageContact)
    private val contacts = MatrixContacts(context, ::serverName, ::messageContact)
    private val shareItem: MapShare =
        MapShare(context, { signedIn }, roomPicker, { odMain.answering() }, link::shareCot, link::sharePhotos, link::offMain)
    private val mapLinks = MapLinks(context, { signedIn }, roomPicker, linkDefaults, { odMain.notes() }, ::openLinked)
    private val odMain: OdMainLink =
        OdMainLink(context, BuildConfig.PLUGIN_VERSION, ::showPane, linkDefaults, roomPicker) { call, reply ->
            if (call.topic == OdMain.ELEMENT) shareItem.handoff(call.uid, reply) else mapLinks.handoff(call, reply)
        }
    private val geoChatSlot = GeoChatSlot(context.packageName)
    private var signedIn = false

    // Another server (docs/decisions.md B20): chosen in Settings, until Cancel or a sign-in; and the deployment found
    // with no Matrix, by checkServer or a sign-in that found none.
    private var otherChosen = false
    private var noMatrixAt: String? = null

    // The deployment a tapped sign-in went to, so a NO_MATRIX answer names it (not whatever ATAK is connected to now).
    private var signingInAt: String? = null

    // Zero-touch or the browser sign-in it started is under way: a redraw of the card must not re-enable Sign in.
    private var autoInFlight = false
    private var lastDetail = ""

    // Whether this session offers calls, which it does exactly when it is on the deployment's server.
    private var callsOffered = true
    private var onDeployment = true
    private var state = UNKNOWN
    private val zeroTouch = ZeroTouchSignIn(link, log)
    private val clearContent = ClearContent(link, log)
    private val trigger =
        SignInTrigger(
            { (state == MatrixLink.SIGNED_OUT || state == MatrixLink.NO_MATRIX) && !otherChosen },
            ::serverName,
            ::autoSignIn,
            ::onTakChanged,
        )
    private var userId = ""

    // The main pane ATAK holds while it is open: null once ATAK closed it, which it also does when a photo or video pane
    // opens (it closes a pane that is not retained). The panes already built, by size step, since ATAK keeps every one it
    // is given; the steps the held pane was shown at; whether it is reopening at other steps, and which; the height it was
    // first laid out at, and whether that height has changed since (showPane, checkFit); the text field that had focus
    // when it closed to reopen, which the reopened pane's view starts without; the height of the room ATAK splits between
    // the map and its panes upright, learnt from the pane, and the map width it was learnt at; the height the screen
    // measured when the pane was fitted, until its first layout.
    private var pane: Pane? = null
    private val panes = HashMap<Int, Pane>()
    private var paneSteps = PaneFit.CAP
    private var reopening = false
    private var reopenSteps = PaneFit.CAP
    private var shownHeight = 0
    private var resized = false
    private var refocus: View? = null
    private var split = 0
    private var splitWidth = 0
    private var need = 0
    private val handler = Handler(Looper.getMainLooper())

    // An object, not a SAM lambda, in each of these: lambdas break in release builds.
    private val paneLife =
        object : IHostUIService.IPaneLifecycleListener {
            override fun onPaneVisible(visible: Boolean) = Unit

            override fun onPaneClose() {
                pane = null
                if (reopening) {
                    reopen(REOPEN_TRIES)
                } else {
                    refocus = null
                    // A map link's report stays: a close does not say whether the user, a photo or video, or another ATAK
                    // pane caused it. Leaving or changing the chat ends the report (RoomScreen.startReport).
                }
            }
        }

    private val layoutChanged =
        object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                clearKeyboard()
                checkFit()
            }
        }

    private val attachChanged =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnGlobalLayoutListener(layoutChanged)

            override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnGlobalLayoutListener(layoutChanged)
        }

    private val toolbarItem =
        ToolbarItem
            .Builder(
                context.getString(R.string.app_name),
                MarshalManager.marshal(context.getDrawable(R.drawable.ic_plugin), Drawable::class.java, Bitmap::class.java),
            ).setIdentifier(context.packageName) // stable, so ATAK keeps the user's toolbar layout
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = showPane()
                },
            ).build()

    // A tapped notification: ATAK brings itself to the front and sends this.
    private val opener =
        object : BroadcastReceiver() {
            override fun onReceive(
                c: Context,
                intent: Intent,
            ) {
                val id =
                    try {
                        intent.getStringExtra(Notifier.EXTRA_ROOM)
                    } catch (_: RuntimeException) {
                        null
                    }
                rooms.rooms.firstOrNull { it.id == id }?.let(::openRoom)
                showPane()
            }
        }

    // What the rows of ATAK's Settings page (MatrixPreferences) do. Held here: the page holds it only weakly.
    private val preferenceActions =
        object : MatrixPreferences.Actions {
            override fun userId() = this@MatrixPlugin.userId

            override fun openPane() = showPane()

            override fun openSecurity() = link.openSecurity()

            override fun allowCalls() = this@MatrixPlugin.allowCalls()

            override fun openLicences() {
                showLicences()
                showPane()
            }
        }

    // The chat list follows an order picked in ATAK's Settings. Held here: SharedPreferences keeps listeners weakly.
    private val prefsChanged =
        object : SharedPreferences.OnSharedPreferenceChangeListener {
            override fun onSharedPreferenceChanged(
                prefs: SharedPreferences,
                key: String?,
            ) {
                if (key == ChatSearch.KEY_ORDER) search.orderChanged()
                if (key == MatrixPreferences.KEY_SERVERS) link.positionServers(MatrixPreferences.serversOf(prefs))
            }
        }

    init {
        link.onLiveLocations = live::update
        roomList.adapter = rooms
        room.onInfo = { id ->
            roomInfo.show(id, room.roomName)
            showScreen(roomInfo.view)
        }
        onClick(action) { act() }
        onClick(otherCancel) {
            otherChosen = false
            noMatrixAt = null
            if (state == MatrixLink.FAILED ||
                state == MatrixLink.NO_MATRIX
            ) {
                showCard(MatrixLink.SIGNED_OUT, "")
            } else {
                showCard(state, lastDetail)
            }
        }
        otherServer.setOnEditorActionListener(
            object : TextView.OnEditorActionListener {
                override fun onEditorAction(
                    v: TextView,
                    actionId: Int,
                    event: KeyEvent?,
                ): Boolean {
                    // A hardware keyboard's Enter arrives as a key event, twice: down and up.
                    val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER
                    if (actionId != EditorInfo.IME_ACTION_GO && !enter) return false
                    if ((!enter || event?.action == KeyEvent.ACTION_DOWN) && action.isEnabled) act()
                    return true
                }
            },
        )
        onClick(attention) { if (securityNeed != null) link.openSecurity() else allowCalls() }
        onClick(chats.findViewById(R.id.settings)) {
            showScreen(settings)
            link.callAlerts(::showCallAlerts)
            showLinkSettings()
        }
        onClick(chats.findViewById(R.id.new_chat)) {
            people.reset()
            showScreen(people.view)
        }
        onClick(chats.findViewById(R.id.new_call)) {
            people.reset(calling = true)
            showScreen(people.view)
        }
        UnseenPills(roomList, chats.findViewById(R.id.unseen_above), chats.findViewById(R.id.unseen_below), rooms)
        onClick(settings.findViewById(R.id.back)) { showScreen(chats) }
        onClick(settings.findViewById(R.id.security_open)) { link.openSecurity() }
        onClick(callsAllow) { allowCalls() }
        onClick(linkChatRow) { chooseLinkChat() }
        onClick(linkRecipientRow) { askRecipient() }
        onClick(settings.findViewById(R.id.sign_out)) { signOut() }
        onClick(settings.findViewById(R.id.other_server_open)) { chooseOther() }
        link.onRenew = { server, device, session -> zeroTouch.renew(server, device, session) }
        onClick(settings.findViewById(R.id.licences_open)) { showLicences() }
        onClick(licences.findViewById(R.id.licences_back)) { showScreen(settings) }
        roomList.onItemClickListener =
            object : AdapterView.OnItemClickListener {
                override fun onItemClick(
                    parent: AdapterView<*>,
                    view: View,
                    position: Int,
                    id: Long,
                ) {
                    if (search.tapped(position)) return
                    val picked = rooms.getItem(position) ?: return
                    if (picked.joinable) join(picked) else openRoom(picked)
                }
            }
        showScreen(signin)
    }

    override fun onStart() {
        root.addOnAttachStateChangeListener(attachChanged)
        ui?.addToolbarItem(toolbarItem)
        geoChatSlot.start()
        contacts.start()
        AtakBroadcast.getInstance().registerReceiver(opener, AtakBroadcast.DocumentedIntentFilter(Notifier.OPEN_ROOM))
        notifier.start()
        fromMap.register()
        shareItem.register()
        odMain.start()
        attach.start()
        link.bind()
        clearContent.start()
        trigger.start()
        Prefs.get().registerOnSharedPreferenceChangeListener(prefsChanged)
        MatrixPreferences.remember(context, preferenceActions)
        ToolsPreferenceFragment.register(
            ToolsPreferenceFragment.ToolPreference(
                context.getString(R.string.prefs_title),
                context.getString(R.string.prefs_summary),
                MatrixPreferences.KEY,
                context.getDrawable(R.drawable.ic_plugin),
                MatrixPreferences(),
            ),
        )
        log.info("started")
    }

    override fun onStop() {
        ToolsPreferenceFragment.unregister(MatrixPreferences.KEY)
        Prefs.get().unregisterOnSharedPreferenceChangeListener(prefsChanged)
        trigger.stop()
        fromMap.unregister()
        roomPicker.close()
        shareItem.unregister()
        odMain.stop()
        attach.stop()
        contacts.stop()
        MapPosition.clear()
        room.close()
        clearContent.stop()
        link.unbind()
        live.clear()
        notifier.stop()
        AtakBroadcast.getInstance().unregisterReceiver(opener)
        photoPane?.let { ui?.closePane(it) }
        photoPane = null
        video.clear()
        videoPane?.let { ui?.closePane(it) }
        videoPane = null
        // Stop any reopen, so closing the pane below does not start one.
        reopening = false
        refocus = null
        handler.removeCallbacksAndMessages(null)
        root.removeOnAttachStateChangeListener(attachChanged)
        if (root.isAttachedToWindow) root.viewTreeObserver.removeOnGlobalLayoutListener(layoutChanged)
        pane?.let { ui?.closePane(it) }
        pane = null
        panes.clear()
        geoChatSlot.stop()
        ui?.removeToolbarItem(toolbarItem)
        log.info("stopped")
    }

    private fun act() {
        if (otherServer.visibility == View.VISIBLE) return signInOther()
        val server = serverName() ?: return showCard(state, lastDetail)
        action.isEnabled = false
        signingInAt = server
        link.signIn(server, ::openSignInPage)
    }

    // A sign-in at the server the user typed: exactly that server (docs/decisions.md B20).
    private fun signInOther() {
        val server = OtherServer.parse(otherServer.text.toString()) ?: return status.setText(R.string.other_bad_address)
        // Typing the connected deployment is the deployment's own sign-in.
        if (server == serverName()) {
            signingInAt = server
            action.isEnabled = false
            return link.signIn(server, ::openSignInPage)
        }
        action.isEnabled = false
        link.signInOther(server, ::openSignInPage)
    }

    private fun openSignInPage(url: String) {
        // The Matrix process names the page; ATAK opens only a web page, never another app's link such as tak://.
        val page = Uri.parse(url)
        if (page.scheme != "https") return log.audit("refused a sign-in link that is not https")
        root.context.startActivity(Intent(Intent.ACTION_VIEW, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Zero-touch sign-in first (docs/security/zero-touch-sign-in.md): the TAK certificate, through matrixrmapi; when it
    // cannot, an offer to sign in in the browser.
    private fun autoSignIn() {
        val server = serverName() ?: return offerSignIn()
        action.isEnabled = false
        status.setText(R.string.status_signing_in_auto)
        autoInFlight = true
        zeroTouch.signIn(server) { checkDeployment(server) }
    }

    // When zero-touch cannot sign in, the card offers Sign in at once, and a check looks, with no tap, whether the
    // deployment serves Matrix at all (docs/architecture.md, Finding the homeserver): where it does not, the card offers
    // another server instead. A late answer changes nothing once the user has moved on.
    private fun checkDeployment(server: String) {
        autoInFlight = false
        offerSignIn()
        link.checkServer(server) { found ->
            if (signedIn || serverName() != server) return@checkServer
            if (found == OtherServer.NONE) noMatrixAt = server
            if (found == OtherServer.FOUND && noMatrixAt == server) noMatrixAt = null
            if (state == MatrixLink.SIGNED_OUT || state == MatrixLink.NO_MATRIX) showCard(state, lastDetail)
        }
    }

    // ATAK's TAK connection changed. A deployment connected while the user is signed in, anywhere, counts as tried.
    // Signed out, the card follows (another server where none is connected, the deployment's when one is), unless a
    // zero-touch is under way or the state is not known yet.
    private fun onTakChanged() {
        if (signedIn) {
            serverName()?.let(trigger::signedIn)
            return
        }
        if (autoInFlight || state == UNKNOWN || state == MatrixLink.STARTING) return
        showCard(state, lastDetail)
    }

    // The browser never opens by itself over the map (docs/features.md, Sign-in): the pane offers Sign in, and a
    // notification says so; a tap on it opens the pane.
    private fun offerSignIn() {
        showCard(MatrixLink.SIGNED_OUT, "")
        notifier.askSignIn()
    }

    // A zero-touch session is revoked at MAS first, best effort; any other session ends in the Matrix process.
    private fun signOut() =
        link.clientSession { session ->
            val server = serverName()
            if (session.isEmpty() || server == null) link.signOut() else zeroTouch.revoke(server, session) { link.signOut() }
        }

    // The deployment's Matrix server, from the TAK server ATAK is connected to (docs/architecture.md).
    private fun serverName(): String? =
        TAKServerListener
            .getInstance()
            ?.connectedServers
            .orEmpty()
            .firstNotNullOfOrNull { ServerName.fromConnectString(it.connectString) }

    private fun show(
        state: Int,
        userId: String,
        detail: String,
    ) {
        val wasSignedIn = signedIn
        this.state = state
        signedIn = state == MatrixLink.SIGNED_IN
        this.userId = if (signedIn) userId else ""
        live.signedIn(this.userId)
        contacts.signedIn(signedIn)
        odMain.signedIn(signedIn)
        if (signedIn) {
            if (!wasSignedIn) otherChosen = false // a new sign-in ends the choice
            autoInFlight = false
            signingInAt = null
            trigger.signedIn(userId.substringAfter(':', ""))
            serverName()?.let(trigger::signedIn) // while signed in anywhere, a later sign-out is never undone by zero-touch
            link.callsOffered(::showCallsOffered)
            notifier.clearSignIn()
            account.text = context.getString(R.string.settings_account, userId)
            if (!wasSignedIn) showScreen(chats)
            return
        }
        lastDetail = detail
        if (state == MatrixLink.FAILED || state == MatrixLink.NO_MATRIX) autoInFlight = false
        if (wasSignedIn) {
            room.close()
            roomPicker.close()
            notifier.clear()
        }
        if (state == MatrixLink.NO_MATRIX) noMatrixAt = userId.ifEmpty { signingInAt }
        showCard(state, detail)
        showScreen(signin)
        if (state == MatrixLink.SIGNED_OUT || state == MatrixLink.NO_MATRIX) trigger.check()
    }

    // The sign-in card: the deployment's, or another server's where the deployment has no Matrix or the user chose one
    // in Settings (docs/features.md, Sign-in, Another server).
    private fun showCard(
        state: Int,
        detail: String,
    ) {
        val deployment = serverName()
        val other = OtherServer.offered(otherChosen, deployment, noMatrixAt)
        title.setText(if (other) R.string.other_title else R.string.signin_title)
        otherServer.visibility = if (other) View.VISIBLE else View.GONE
        otherCancel.visibility = if (other && deployment != null) View.VISIBLE else View.GONE
        hint.setText(if (other) R.string.other_signin_hint else R.string.signin_hint)
        status.text =
            when (state) {
                MatrixLink.SIGNING_IN -> {
                    context.getString(R.string.status_signing_in)
                }

                MatrixLink.STARTING -> {
                    context.getString(R.string.status_connecting)
                }

                MatrixLink.FAILED -> {
                    detail
                }

                else -> {
                    when {
                        !other -> {
                            if (state == MatrixLink.NO_MATRIX) {
                                context.getString(R.string.status_signed_out)
                            } else {
                                detail.ifEmpty { context.getString(R.string.status_signed_out) }
                            }
                        }

                        otherChosen -> {
                            context.getString(R.string.other_why_chosen)
                        }

                        deployment == null -> {
                            context.getString(R.string.other_why_no_tak)
                        }

                        else -> {
                            context.getString(R.string.other_why_no_matrix, deployment)
                        }
                    }
                }
            }
        // A browser page that never loads must not leave the user stuck: while it waits, Sign in starts afresh, and the
        // Matrix process drops the sign-in it replaces.
        action.isEnabled = state != MatrixLink.STARTING && !autoInFlight
        otherCancel.isEnabled = action.isEnabled
        action.setText(if (state == MatrixLink.SIGNING_IN) R.string.action_sign_in_again else R.string.action_sign_in)
    }

    // Another server needs a sign-out first: one account at a time (docs/features.md, Sign-in, Another server).
    private fun chooseOther() {
        if (userId.isEmpty()) {
            otherChosen = true
            showCard(state, lastDetail)
            showScreen(signin)
            return
        }
        Dialogs.confirm(
            context,
            context.getString(R.string.settings_other_confirm, userId.substringAfter(':', "")),
            context.getString(R.string.action_sign_out),
        ) {
            otherChosen = true
            signOut()
        }
    }

    // No calls on another server (docs/decisions.md B20): the chat list's call button and the room's call buttons go.
    private fun showCallsOffered(offered: Boolean) {
        callsOffered = offered
        onDeployment = offered
        chats.findViewById<View>(R.id.new_call).visibility = if (offered) View.VISIBLE else View.GONE
        settings.findViewById<View>(R.id.calls_row).visibility = if (offered) View.VISIBLE else View.GONE
        room.callsOffered = offered
        showAttention()
    }

    // One strip when E2EE needs the user, nothing otherwise (docs/ux.md, principle 8). Settings keeps the long text.
    // A missing recovery key does not block reading, so it shows in Settings only, never in the chats' strip.
    private fun showSecurity(
        verification: Int,
        recovery: Int,
        requestWaiting: Boolean,
    ) {
        securityNeed =
            when {
                requestWaiting -> R.string.security_request to R.string.strip_request
                verification == UNVERIFIED -> R.string.security_unverified to R.string.strip_unverified
                else -> null
            }
        securitySummary.setText(
            securityNeed?.first
                ?: R.string.security_no_recovery.takeIf { verification == VERIFIED && recovery == RECOVERY_DISABLED }
                ?: R.string.security_ok,
        )
        showAttention()
    }

    // Calls ring only where the plugin may notify (docs/features.md, Calls). Settings always says so; Chats offers it
    // once.
    private fun showCallAlerts(missing: Int) {
        callAlerts = missing
        callsSummary.setText(
            when {
                missing and IMatrixService.CALL_ALERTS_NO_RING != 0 -> R.string.calls_cannot_ring
                missing and IMatrixService.CALL_ALERTS_NO_LOCK_SCREEN != 0 -> R.string.calls_not_on_lock_screen
                else -> R.string.calls_ring
            },
        )
        callsAllow.visibility = if (missing == 0) View.GONE else View.VISIBLE
        showAttention()
    }

    // Map links (docs/features.md, Map links) come with ODMain, so their two settings show only while it answers.
    private fun showLinkSettings() {
        val on = odMain.answering()
        linkChatRow.visibility = if (on) View.VISIBLE else View.GONE
        linkRecipientRow.visibility = if (on) View.VISIBLE else View.GONE
        linkChatSummary.text = linkDefaults.summary()
        linkRecipientSummary.text = linkDefaults.recipient() ?: context.getString(R.string.link_recipient_default)
    }

    private fun chooseLinkChat() {
        roomPicker.show(
            context.getString(R.string.link_chat_title),
            askEach = context.getString(R.string.link_ask),
            picked = { chat, _ ->
                linkDefaults.chooseOwn(chat?.id)
                showLinkSettings()
                odMain.notes()
            },
            dismissed = {},
        )
    }

    private fun askRecipient() =
        Dialogs.ask(
            context,
            context.getString(R.string.link_recipient_title),
            linkDefaults.recipient().orEmpty(),
            ReportDraft.MAX_RECIPIENT,
            false,
            context.getString(R.string.link_recipient_hint),
        ) { typed ->
            if (!linkDefaults.setRecipient(typed)) Toast.makeText(context, R.string.link_recipient_bad, Toast.LENGTH_LONG).show()
            showLinkSettings()
        }

    private fun allowCalls() {
        Prefs
            .get()
            .edit()
            .putBoolean(CALL_ALERTS_OFFERED, true)
            .apply()
        link.openCallAlerts()
        showAttention()
    }

    // The one thing that needs the user: message security first, then calls that cannot ring, offered once.
    private fun showAttention() {
        val offerCalls =
            callsOffered &&
                callAlerts and IMatrixService.CALL_ALERTS_NO_RING != 0 && !Prefs.get().getBoolean(CALL_ALERTS_OFFERED, false)
        val need =
            securityNeed?.let { it.second to R.drawable.ic_lock }
                ?: (R.string.strip_calls to R.drawable.ic_call).takeIf { offerCalls }
        attention.visibility = if (need == null) View.GONE else View.VISIBLE
        need?.let { (text, icon) ->
            attentionText.setText(text)
            attentionIcon.setImageResource(icon)
        }
    }

    private fun showRooms(list: List<RoomSummary>) {
        rooms.rooms = list
        odMain.notes()
        if (search.active) {
            search.roomsChanged()
        } else {
            empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            roomList.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        }
        notifier.update(list, room.roomId?.takeIf { paneShowing() })
        room.update(list)
        // The user may have changed what lets calls ring, in Android's settings, since the last look.
        val now = System.currentTimeMillis()
        if (now - callAlertsCheckedAt > CALL_ALERTS_EVERY_MS) {
            callAlertsCheckedAt = now
            link.callAlerts(::showCallAlerts)
        }
    }

    // A TAK contact's direct chat, in the pane: from their radial menu, or from ATAK's contacts, which have
    // somewhere else to go when the contact has no Matrix account.
    private fun messageContact(
        matrixId: String,
        callsign: String,
        otherwise: (() -> Unit)? = null,
    ) {
        link.directChat(matrixId) { roomId ->
            if (roomId.isEmpty()) {
                if (otherwise != null) return@directChat otherwise()
                Toast.makeText(context, context.getString(R.string.map_no_account, callsign), Toast.LENGTH_LONG).show()
                return@directChat
            }
            // The chat list knows the name MAS gives them (UX-1); a chat made a moment ago is not in it yet.
            openRoom(
                rooms.rooms.firstOrNull { it.id == roomId } ?: RoomSummary().apply {
                    id = roomId
                    name = callsign
                    direct = true
                },
            )
            showPane()
        }
    }

    // Someone found in a search: the direct chat with them, made if there is none.
    private fun messagePerson(person: Person) =
        link.directChat(person.userId) { roomId ->
            if (roomId.isEmpty()) return@directChat Toast.makeText(context, R.string.people_failed, Toast.LENGTH_LONG).show()
            openRoom(
                RoomSummary().apply {
                    id = roomId
                    name = person.name
                    direct = true
                },
            )
        }

    // The people search, picking someone to invite to a room; back, and an invite, return to its info.
    private fun inviteTo(
        roomId: String,
        roomName: String,
    ) {
        people.pickFor(context.getString(R.string.invite_title, roomName), { showScreen(roomInfo.view) }) { person ->
            link.invite(roomId, person.userId) { ok ->
                Toast
                    .makeText(
                        context,
                        if (ok) context.getString(R.string.invited, person.name) else context.getString(R.string.info_failed),
                        Toast.LENGTH_LONG,
                    ).show()
                roomInfo.refresh()
                showScreen(roomInfo.view)
            }
        }
        showScreen(people.view)
    }

    private fun openRoom(summary: RoomSummary) {
        search.stop() // back from the room is the chat list, as before searching
        room.open(summary)
        showScreen(room.view)
    }

    // A map item linked from ODMain: the chat's own timeline, in the pane.
    private fun openLinked(
        chat: RoomSummary,
        link: MapLink,
        reply: (OdMain.State) -> Unit,
    ) {
        // Before the room changes: leaving a room drops what waits in its composer.
        if (room.attachmentBlocksReport()) return reply(OdMain.State.CANCEL)
        openRoom(chat)
        showPane()
        room.startReport(link, reply)
    }

    private fun closeRoom() {
        room.close()
        showScreen(chats)
    }

    private fun paneShowing() = pane?.let { ui?.isPaneVisible(it) } == true

    private fun showScreen(screen: View) {
        if (root.getChildAt(0) === screen) return
        // A new screen closes the keyboard, as other chat apps do: ATAK's pane does not resize for it.
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken, 0)
        root.removeAllViews()
        root.addView(screen)
        if (screen === chats) link.joinableRooms { rooms.joinable = it }
    }

    private fun join(offered: RoomSummary) =
        link.joinRoom(offered.id) { joined ->
            if (!joined) return@joinRoom Toast.makeText(context, R.string.join_failed, Toast.LENGTH_LONG).show()
            rooms.joinable = rooms.joinable.filter { it.id != offered.id }
            offered.joinable = false
            openRoom(offered)
        }

    // Upright, the chat takes what its screen needs, at most PaneFit.CAP of the room ATAK splits between the map and its
    // panes and at least PaneFit.FLOOR (docs/ux.md, UX-2). It opens fitted. ATAK reads a pane's size once, so when its
    // screen needs more while it is open, it reopens at the most, once; it shrinks only when next opened. On its side,
    // ATAK puts it beside the map at half the width. Back from a photo or video, ATAK has closed the chat pane while the
    // MapView still has the photo pane's size, so it comes back at the steps it had, not fitted again (refit).
    private fun showPane(refit: Boolean = true) {
        val host = ui ?: return
        // A reopening is under way, from closePane to the new pane's showing: the old pane is held until ATAK's posted
        // onPaneClose, and showing it now would register it a second time.
        if (reopening) return
        val shown =
            pane ?: run {
                need = 0
                val steps = if (refit) fit() else paneSteps
                chatPane(steps).also {
                    pane = it
                    paneSteps = steps
                    shownHeight = 0
                    resized = false
                }
            }
        if (!host.isPaneVisible(shown)) host.showPane(shown, paneLife)
        room.markRead()
        link.callAlerts(::showCallAlerts)
    }

    private fun chatPane(steps: Int): Pane =
        panes.getOrPut(steps) {
            PaneBuilder(root)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.5)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, PaneFit.share(steps))
                .build()
        }

    // The steps the current screen needs, measured before ATAK has the view, in the room ATAK splits between the map and its
    // panes. That room is the pane's own height over its share once the pane has been shown at this map width (refit); the
    // MapView stands in before that, which is the room only while no other pane is open, as a marker's details pane is.
    // While root still has a parent, ATAK holds it in the fragment of the pane last shown, and another pane's fragment
    // cannot take it: the steps last shown, so the same pane is shown again. A room with messages, or whose messages are
    // still on their way, takes the most rather than opening at its header and composer and growing a moment later.
    private fun fit(): Int {
        if (root.parent != null) return paneSteps
        val map = MapView.getMapView()
        if (map == null || !map.isPortrait) return PaneFit.CAP
        if (roomWithMessages() || (root.getChildAt(0) === room.view && room.waiting)) return PaneFit.CAP
        root.measure(
            View.MeasureSpec.makeMeasureSpec(map.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(map.rootView.height, View.MeasureSpec.AT_MOST),
        )
        need = root.measuredHeight
        return PaneFit.steps(need, if (splitWidth == map.width) split else map.height)
    }

    // After each layout of the open pane: at the first, the pane is refitted where the room was not known; a different
    // height than at first means the user dragged ATAK's handle or turned the phone, and their size wins; otherwise a
    // screen that needs more room than the pane has, or a room whose messages have come, makes it grow.
    private fun checkFit() {
        val height = root.height
        if (height > 0 && !reopening) restoreFocus()
        if (shownHeight == 0) {
            shownHeight = height
            if (height > 0 && refit()) return
        } else if (height != shownHeight) {
            resized = true
        }
        if (resized || reopening || paneSteps >= PaneFit.CAP || root.paddingBottom > 0) return
        if (roomWithMessages() || overflows(root)) reopenAt(PaneFit.CAP)
    }

    private fun roomWithMessages(): Boolean = root.getChildAt(0) === room.view && room.hasMessages

    // At the pane's first layout, upright: learns the room ATAK splits from the pane's height over its share, and reopens
    // the pane, once, where the screen's fitted height takes other steps in that room than it was shown at.
    private fun refit(): Boolean {
        val map = MapView.getMapView()
        if (map == null || !map.isPortrait) return false
        split = (shownHeight * PaneFit.STEPS + paneSteps / 2) / paneSteps
        splitWidth = map.width
        val steps = if (need > 0) PaneFit.steps(need, split) else paneSteps
        need = 0
        if (steps == paneSteps) return false
        reopenAt(steps)
        return true
    }

    // Whether the screen needs more room than the pane has: a list or a scroll view that can scroll, or, where nothing
    // scrolls, a view laid out below its parent's bottom edge (a status that grew down over the sign-in button, the attach
    // buttons in a room with no messages). Only where a view sits counts: a text clipped inside its own box does not, and
    // nor does a text field's own scrolling, so a long draft does not close the keyboard. What scrolls by itself is not
    // entered.
    private fun overflows(view: View): Boolean {
        if (!view.isShown) return false
        if (view is AbsListView || view is ScrollView) return view.canScrollVertically(1) || view.canScrollVertically(-1)
        if (view !is ViewGroup) return false
        return (0 until view.childCount).any {
            val child = view.getChildAt(it)
            (child.visibility == View.VISIBLE && child.bottom > view.height + CUT_PX) || overflows(child)
        }
    }

    // Closing the pane takes the focus from the text field the user is typing in, and with it the keyboard: the field
    // gets both back once the reopened pane has been laid out. A field that only holds the focus, with the keyboard down,
    // gets nothing back, so a room that grows as it opens does not raise the keyboard.
    private fun reopenAt(steps: Int) {
        val now = pane ?: return
        // Only a pane ATAK shows can close and call back: one it has yet to show would leave reopening set.
        if (ui?.isPaneVisible(now) != true) return
        refocus = root.findFocus()?.takeIf { it is EditText && keyboardUp(it) }
        reopenSteps = steps
        reopening = true
        ui?.closePane(now) ?: run {
            reopening = false
            refocus = null
        }
    }

    // With the keyboard up, ATAK pans its whole window until the text field shows, and at 72% that takes the pane's top,
    // with ATAK's handle that closes the pane, off the screen. Instead the pane's screen ends where the keyboard starts:
    // the field shows already, ATAK pans nothing, and the handle, the screen's header and the map stay (docs/ux.md,
    // UX-2). While it does, the pane does not grow (checkFit). Below Android 11 nothing tells where the keyboard is, so
    // there ATAK still pans.
    private fun clearKeyboard() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !root.isAttachedToWindow) return
        val window = root.rootView as? ViewGroup ?: return
        val keyboard = root.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
        val box = Rect(0, 0, root.width, root.height)
        window.offsetDescendantRectToMyCoords(root, box)
        val under = if (keyboard > 0) (box.bottom - (window.height - keyboard)).coerceAtLeast(0) else 0
        if (root.paddingBottom != under) root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, under)
    }

    // Below Android 11 nothing tells whether the keyboard is up, so there it is taken as down.
    private fun keyboardUp(view: View): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    private fun restoreFocus() {
        val field = refocus ?: return
        refocus = null
        if (!field.isShown) return
        handler.post(
            object : Runnable {
                override fun run() {
                    if (field.isShown && field.requestFocus()) {
                        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
                    }
                }
            },
        )
    }

    // ATAK takes the closed pane's view out of its parent a moment after the close, and a view with a parent cannot go in
    // a new pane. The pane was already open, so it is not marked read again.
    private fun reopen(tries: Int) {
        if (root.parent == null) {
            reopening = false
            val reopened = chatPane(reopenSteps)
            pane = reopened
            paneSteps = reopenSteps
            shownHeight = 0
            resized = false
            ui?.showPane(reopened, paneLife)
        } else if (tries > 0) {
            handler.postDelayed(
                object : Runnable {
                    override fun run() = reopen(tries - 1)
                },
                REOPEN_EVERY_MS,
            )
        } else {
            reopening = false
            refocus = null
            log.info("the chat pane did not reopen at its new size")
        }
    }

    // A photo takes the pane to full height (UX-2); closing it brings the room back.
    private fun viewImage(item: MessageItem) {
        val host = ui ?: return
        photo.show(item, room.name)
        val shown =
            photoPane ?: PaneBuilder(photo.view)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.5)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 1.0)
                .build()
                .also { photoPane = it }
        host.showPane(shown, null)
    }

    // A video takes the pane to full height, as a photo does (docs/features.md, Video).
    private fun viewVideo(item: MessageItem) {
        val host = ui ?: return
        video.show(item, room.name)
        val shown =
            videoPane ?: PaneBuilder(video.view)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.5)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 1.0)
                .build()
                .also { videoPane = it }
        host.showPane(shown, null)
    }

    private fun closeVideo() {
        video.clear()
        videoPane?.let { ui?.closePane(it) }
        showPane(refit = false)
    }

    private fun closeImage() {
        photo.clear()
        photoPane?.let { ui?.closePane(it) }
        showPane(refit = false)
    }

    // The notices the APK ships (docs/third-party-notices.md), read once when first shown.
    private fun showLicences() {
        if (licencesText.text.isEmpty()) {
            licencesText.text =
                context.assets
                    .open(NOTICES)
                    .bufferedReader()
                    .use { it.readText() }
        }
        showScreen(licences)
    }

    private fun inflate(layout: Int): View = PluginLayoutInflater.inflate(context, layout, null)

    private fun onClick(
        view: View,
        then: () -> Unit,
    ) = view.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )

    private companion object {
        const val TAG = "OdMatrix"
        const val NOTICES = "third-party-notices.txt"
        const val REOPEN_TRIES = 60
        const val REOPEN_EVERY_MS = 16L

        // How far below its parent a view may sit before it counts as cut off: ATAK sets the pane's height in whole pixels.
        const val CUT_PX = 2
        const val CALL_ALERTS_OFFERED = "call_alerts_offered"
        const val CALL_ALERTS_EVERY_MS = 10_000L

        // No state reported yet: the Matrix process has not answered.
        const val UNKNOWN = -1

        // IMatrixListener.onSecurity's codes.
        const val VERIFIED = 1
        const val UNVERIFIED = 2
        const val RECOVERY_DISABLED = 2
    }
}
