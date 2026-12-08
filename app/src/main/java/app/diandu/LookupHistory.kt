package app.diandu

import android.content.Context
import org.json.JSONArray

internal const val LOOKUP_HISTORY_LIMIT = 100

internal fun recentLookups(words: List<String>, opened: String): List<String> =
    (sequenceOf(opened) + words.asSequence()).distinct().take(LOOKUP_HISTORY_LIMIT).toList()

/** Stores only the headwords of opened dictionary entries, newest first. */
internal class LookupHistory(context: Context) {
    private val prefs = context.getSharedPreferences("dictionary_history", Context.MODE_PRIVATE)

    fun words(): List<String> {
        val stored = prefs.getString(KEY_WORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(stored)
            List(minOf(array.length(), LOOKUP_HISTORY_LIMIT)) { array.getString(it) }
        }.getOrDefault(emptyList())
    }

    fun record(word: String) {
        val updated = recentLookups(words(), word)
        prefs.edit().putString(KEY_WORDS, JSONArray(updated).toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_WORDS).apply()
    }

    private companion object {
        const val KEY_WORDS = "words"
    }
}
