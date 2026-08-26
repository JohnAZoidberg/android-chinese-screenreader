package app.diandu

import android.content.Context

/** User preferences. Defaults: zhuyin + traditional (Taiwan conventions). */
object Prefs {
    private const val PREFS = "diandu"
    private const val KEY_ZHUYIN = "zhuyin"
    private const val KEY_TRADITIONAL = "traditional"
    private const val KEY_AUTO_RESCAN = "auto_rescan"
    private const val KEY_DEF_LANG = "def_lang"
    const val KEY_OVERLAY_ENABLED = "overlay_enabled"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun registerListener(c: Context, l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(c).registerOnSharedPreferenceChangeListener(l)
    fun unregisterListener(c: Context, l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(c).unregisterOnSharedPreferenceChangeListener(l)

    fun overlayEnabled(c: Context): Boolean = prefs(c).getBoolean(KEY_OVERLAY_ENABLED, true)
    fun setOverlayEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_OVERLAY_ENABLED, v).apply()

    fun zhuyin(c: Context): Boolean = prefs(c).getBoolean(KEY_ZHUYIN, true)
    fun setZhuyin(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_ZHUYIN, v).apply()

    fun traditional(c: Context): Boolean = prefs(c).getBoolean(KEY_TRADITIONAL, true)
    fun setTraditional(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_TRADITIONAL, v).apply()

    fun autoRescan(c: Context): Boolean = prefs(c).getBoolean(KEY_AUTO_RESCAN, true)
    fun setAutoRescan(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_AUTO_RESCAN, v).apply()

    /** Definition language: Dictionary.LANG_EN or Dictionary.LANG_DE. */
    fun defLang(c: Context): String = prefs(c).getString(KEY_DEF_LANG, Dictionary.LANG_EN)!!
    fun setDefLang(c: Context, v: String) = prefs(c).edit().putString(KEY_DEF_LANG, v).apply()

    /** Phonetic rendering honoring the zhuyin/pinyin preference. */
    fun renderPhonetic(c: Context, numberedPinyin: String): List<Pinyin.Syllable> =
        if (zhuyin(c)) Zhuyin.render(numberedPinyin) else Pinyin.render(numberedPinyin)
}
