package fi.opendefence.atak.matrix

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.core.Polls

/**
 * Dialogs over ATAK's map, for what the pane does not hold: a choice, a confirmation, a line to type. They run in
 * ATAK's context, so every label is text: an id would resolve in ATAK's resources. [context] is the plugin's.
 */
internal object Dialogs {
    /** Offers [choices] under [title]; a tap runs that choice. */
    fun choose(
        context: Context,
        title: String,
        choices: List<Pair<String, () -> Unit>>,
    ) {
        val atak = MapView.getMapView()?.context ?: return
        builder(atak)
            .setTitle(title)
            .setItems(
                choices.map { it.first }.toTypedArray(),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = choices[which].second()
                },
            ).setNegativeButton(context.getString(R.string.action_cancel), null)
            .show()
            .dress(context)
    }

    /** A second step for what cannot be undone from the pane, as Delete has: [then] runs on [action]. */
    fun confirm(
        context: Context,
        question: String,
        action: String,
        then: () -> Unit,
    ) {
        val atak = MapView.getMapView()?.context ?: return
        builder(atak)
            .setMessage(question)
            .setPositiveButton(
                action,
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = then()
                },
            ).setNegativeButton(context.getString(R.string.action_cancel), null)
            .show()
            .dress(context)
    }

    /**
     * A new poll (docs/features.md, Polls): a question, an answer a line, and whether results show before the end.
     * [then] gets them as typed; the caller checks them.
     */
    fun poll(
        context: Context,
        then: (question: String, answers: List<String>, disclosed: Boolean) -> Unit,
    ) {
        val atak = MapView.getMapView()?.context ?: return
        val pad = (16 * atak.resources.displayMetrics.density).toInt()
        val question =
            EditText(themed(atak)).apply {
                hint = context.getString(R.string.poll_question)
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                filters = arrayOf(InputFilter.LengthFilter(Polls.MAX_TEXT))
            }
        val answers =
            EditText(themed(atak)).apply {
                hint = context.getString(R.string.poll_answers)
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 3
            }
        val disclosed = CheckBox(themed(atak)).apply { text = context.getString(R.string.poll_disclosed) }.also { it.isChecked = true }
        val form =
            LinearLayout(themed(atak)).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                addView(question)
                addView(answers)
                addView(disclosed)
            }
        builder(atak)
            .setTitle(context.getString(R.string.attach_poll))
            .setView(form)
            .setPositiveButton(
                context.getString(R.string.action_send),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = then(question.text.toString(), answers.text.lines(), disclosed.isChecked)
                },
            ).setNegativeButton(context.getString(R.string.action_cancel), null)
            .show()
            .dress(context)
    }

    /** Asks for text up to [max] characters, starting from [value], with [hint] in an empty field; one line unless [multiline]. */
    fun ask(
        context: Context,
        title: String,
        value: String,
        max: Int,
        multiline: Boolean,
        hint: String? = null,
        then: (String) -> Unit,
    ) {
        val atak = MapView.getMapView()?.context ?: return
        val field =
            EditText(themed(atak)).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
                filters = arrayOf(InputFilter.LengthFilter(max))
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                setText(value)
                setSelection(text.length)
                this.hint = hint
            }
        builder(atak)
            .setTitle(title)
            .setView(field)
            .setPositiveButton(
                context.getString(R.string.action_save),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = then(field.text.toString())
                },
            ).setNegativeButton(context.getString(R.string.action_cancel), null)
            .show()
            .dress(context)
    }

    // The pane's look (docs/ux.md): ATAK's Holo dialogs carry a blue title bar the pane does not have. Material's dark
    // dialog, on the pane's colours, with buttons in its accent.
    internal fun builder(atak: Context) = AlertDialog.Builder(atak, THEME)

    internal fun themed(atak: Context): Context = ContextThemeWrapper(atak, THEME)

    internal fun AlertDialog.dress(context: Context): AlertDialog {
        val radius = CORNER_DP * context.resources.displayMetrics.density
        window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(context.getColor(R.color.pane))
                cornerRadius = radius
            },
        )
        val accent = context.getColor(R.color.accent)
        getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(accent)
        getButton(DialogInterface.BUTTON_NEGATIVE)?.setTextColor(accent)
        return this
    }

    private const val THEME = android.R.style.Theme_Material_Dialog_Alert
    private const val CORNER_DP = 12
}
