package fi.opendefence.atak.matrix

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.Person

/** People found in the server's directory, as rows like a direct chat's: their name, and their user id beneath it. */
internal class PeopleAdapter(
    private val context: Context,
) : BaseAdapter() {
    var people: List<Person> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getCount() = people.size

    override fun getItem(position: Int) = people[position]

    override fun getItemId(position: Int) = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val person = people[position]
        val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
        row.findViewById<TextView>(R.id.avatar).apply {
            text = initials(person.name)
            background = avatar(context, person.userId, round = true)
        }
        row.findViewById<TextView>(R.id.name).text = person.name
        row.findViewById<TextView>(R.id.preview).text = person.userId
        return row
    }
}
