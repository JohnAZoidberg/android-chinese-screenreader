package app.diandu

import android.content.Context

/** User preferences. Defaults: zhuyin + traditional (Taiwan conventions). */
object Prefs {
    private const val PREFS = "diandu"
    private const val KEY_ZHUYIN = "zhuyin"
    private const val KEY_TRADITIONAL = "traditional"
    private const val KEY_AUTO_RESCAN = "auto_rescan"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun zhuyin(c: Context): Boolean = prefs(c).getBoolean(KEY_ZHUYIN, true)
    fun setZhuyin(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_ZHUYIN, v).apply()

    fun traditional(c: Context): Boolean = prefs(c).getBoolean(KEY_TRADITIONAL, true)
    fun setTraditional(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_TRADITIONAL, v).apply()

    fun autoRescan(c: Context): Boolean = prefs(c).getBoolean(KEY_AUTO_RESCAN, true)
    fun setAutoRescan(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_AUTO_RESCAN, v).apply()

    /** Phonetic rendering honoring the zhuyin/pinyin preference. */
    fun renderPhonetic(c: Context, numberedPinyin: String): List<Pinyin.Syllable> =
        if (zhuyin(c)) Zhuyin.render(numberedPinyin) else Pinyin.render(numberedPinyin)
}
