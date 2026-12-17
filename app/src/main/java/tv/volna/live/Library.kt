package tv.volna.live

import android.content.SharedPreferences
import org.json.JSONArray

internal class Library(private val prefs: SharedPreferences) {
    fun read(name: String): List<String> = runCatching {
        val array = JSONArray(prefs.getString("lib." + name, "[]") ?: "[]")
        List(array.length()) { array.getString(it) }.distinct()
    }.getOrDefault(emptyList())

    fun store(name: String, ids: List<String>) {
        prefs.edit().putString("lib." + name, JSONArray(ids.distinct()).toString()).apply()
    }
    fun names() = read("lists")
    fun ids(name: String) = read("playlist." + name)
    fun save(name: String, ids: List<String>) {
        store("lists", names() + name)
        store("playlist." + name, ids)
    }
    fun delete(name: String) {
        store("lists", names() - name)
        prefs.edit().remove("lib.playlist." + name).apply()
    }
}
