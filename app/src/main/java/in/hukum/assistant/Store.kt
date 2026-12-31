package `in`.hukum.assistant

import android.content.Context
import org.json.JSONObject

/** Saved people and shortcuts. Everything stays in the app's private storage on this phone. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("hukum", Context.MODE_PRIVATE)

    /** Nickname to phone number. */
    var people: Map<String, String>
        get() = read("people")
        set(value) = write("people", value)

    /** Phrase to the command it stands for. */
    var shortcuts: Map<String, String>
        get() = read("shortcuts")
        set(value) = write("shortcuts", value)

    var micExplained: Boolean
        get() = prefs.getBoolean("micExplained", false)
        set(value) = prefs.edit().putBoolean("micExplained", value).apply()

    fun findPerson(name: String): Pair<String, String>? {
        val all = people.entries.toList()
        val i = NameMatcher.best(name, all.map { it.key })
        return if (i >= 0) all[i].key.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } to all[i].value else null
    }

    private fun read(key: String): Map<String, String> {
        val json = JSONObject(prefs.getString(key, null) ?: "{}")
        return json.keys().asSequence().associateWith { json.getString(it) }.toSortedMap()
    }

    private fun write(key: String, value: Map<String, String>) =
        prefs.edit().putString(key, JSONObject(value).toString()).apply()
}
