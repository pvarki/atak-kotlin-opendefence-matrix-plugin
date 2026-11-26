package fi.opendefence.atak.matrix.service

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fi.opendefence.atak.matrix.service.Security.Stage
import org.matrix.rustcomponents.sdk.RecoveryState
import org.matrix.rustcomponents.sdk.VerificationState

/**
 * Everything that shows or takes a recovery key, and emoji verification (docs/decisions.md B4; docs/security.md, JM).
 * It runs in the Matrix process, is not exported, and ATAK opens it only through the PendingIntent MatrixService hands
 * out. FLAG_SECURE keeps it out of screenshots and the recent-apps preview. Its theme floats it over the map as a card
 * in the chat pane's colours, under an OD Matrix header, so it does not read as a screen of ATAK's.
 */
class SecurityActivity : Activity() {
    private var shownKey: String? = null
    private var enteringKey = false
    private var keyRejected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        title = getString(R.string.matrix_security_title)
        Matrix.init(this)
    }

    override fun onResume() {
        super.onResume()
        Security.onChange = { runOnUiThread(::render) }
        render()
    }

    override fun onPause() {
        Security.onChange = null
        super.onPause()
    }

    private fun render() {
        val page = Page()
        val flow = Security.flow
        val key = shownKey
        when {
            key != null -> {
                showKey(page, key)
            }

            flow.stage == Stage.COMPARING -> {
                compare(page, flow.emojis)
            }

            flow.stage == Stage.INCOMING -> {
                page.text(getString(R.string.matrix_security_incoming, flow.from))
                page.button(R.string.matrix_security_accept) { Security.acceptIncoming() }
                page.button(R.string.matrix_security_decline) { Security.cancel() }
            }

            flow.stage == Stage.REQUESTED -> {
                waiting(page, R.string.matrix_security_requested)
            }

            flow.stage == Stage.STARTING -> {
                waiting(page, R.string.matrix_security_starting)
            }

            flow.stage == Stage.DONE -> {
                finished(page, R.string.matrix_security_done)
            }

            flow.stage == Stage.CANCELLED -> {
                finished(page, R.string.matrix_security_cancelled)
            }

            flow.stage == Stage.FAILED -> {
                finished(page, R.string.matrix_security_failed)
            }

            Security.verification == VerificationState.UNVERIFIED -> {
                unverified(page)
            }

            Security.recovery != RecoveryState.ENABLED && Security.verification == VerificationState.VERIFIED -> {
                page.text(getString(R.string.matrix_security_no_recovery))
                page.button(R.string.matrix_security_create_key) {
                    Security.createRecoveryKey { created -> runOnUiThread { shownKey = created.also { render() } } }
                }
                page.button(R.string.matrix_security_close) { finish() }
            }

            else -> {
                finished(page, R.string.matrix_security_all_good)
            }
        }
        setContentView(page.scroll)
    }

    private fun unverified(page: Page) {
        page.text(getString(R.string.matrix_security_unverified))
        if (!enteringKey) {
            page.button(R.string.matrix_security_with_device) { Security.requestVerification() }
            page.button(R.string.matrix_security_with_key) {
                enteringKey = true
                render()
            }
            page.button(R.string.matrix_security_close) { finish() }
            return
        }
        val field =
            EditText(this).apply {
                hint = getString(R.string.matrix_security_key_hint)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_PASSWORD
                typeface = Typeface.MONOSPACE
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                isSaveEnabled = false // a typed recovery key never goes into saved instance state
            }
        page.add(field)
        if (keyRejected) page.text(getString(R.string.matrix_security_key_wrong))
        page.button(R.string.matrix_security_unlock) {
            keyRejected = false
            Security.recover(field.text.toString()) { runOnUiThread { keyRejected = true.also { render() } } }
        }
        page.button(R.string.matrix_security_close) { finish() }
    }

    private fun compare(
        page: Page,
        emojis: List<Pair<String, String>>,
    ) {
        page.text(getString(R.string.matrix_security_compare))
        emojis.forEach { (symbol, name) -> page.text("$symbol  $name", size = 24f) }
        page.button(R.string.matrix_security_match) { Security.confirm(true) }
        page.button(R.string.matrix_security_no_match) { Security.confirm(false) }
    }

    private fun showKey(
        page: Page,
        key: String,
    ) {
        page.text(getString(R.string.matrix_security_key_shown))
        page.text(key, size = 22f, mono = true)
        page.button(R.string.matrix_security_copy) {
            val clip = ClipData.newPlainText(getString(R.string.matrix_security_key_hint), key)
            if (Build.VERSION.SDK_INT >=
                33
            ) {
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
            }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        }
        page.button(R.string.matrix_security_saved) {
            shownKey = null
            render()
        }
    }

    private fun waiting(
        page: Page,
        message: Int,
    ) {
        page.text(getString(message))
        page.button(R.string.matrix_security_cancel) { Security.cancel() }
    }

    private fun finished(
        page: Page,
        message: Int,
    ) {
        page.text(getString(message))
        page.button(R.string.matrix_security_close) {
            Security.reset()
            finish()
        }
    }

    // One column of large text and full-width buttons: one hand, gloves (docs/ux.md).
    private inner class Page {
        private val column = LinearLayout(this@SecurityActivity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this@SecurityActivity).apply { addView(column) }
        private val pad = (16 * resources.displayMetrics.density).toInt()

        init {
            column.setPadding(pad, pad, pad, pad)
            add(
                TextView(this@SecurityActivity).apply {
                    setText(R.string.matrix_security_brand)
                    textSize = 13f
                    setTextColor(getColor(R.color.matrix_accent))
                    typeface = Typeface.DEFAULT_BOLD
                },
            )
            add(
                TextView(this@SecurityActivity).apply {
                    setText(R.string.matrix_security_title)
                    textSize = 22f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, 0, 0, pad / 2)
                },
            )
        }

        fun add(view: View) = column.addView(view)

        fun text(
            value: String,
            size: Float = 18f,
            mono: Boolean = false,
        ) = add(
            TextView(this@SecurityActivity).apply {
                text = value
                textSize = size
                setPadding(0, pad / 2, 0, pad / 2)
                if (mono) typeface = Typeface.MONOSPACE
                setTextIsSelectable(mono)
            },
        )

        fun button(
            label: Int,
            action: () -> Unit,
        ) = add(
            Button(this@SecurityActivity).apply {
                setText(label)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                setOnClickListener(
                    object : View.OnClickListener {
                        override fun onClick(v: View) = action()
                    },
                )
            },
        )
    }
}
