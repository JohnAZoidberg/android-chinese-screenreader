package app.diandu

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class DictionaryActivity : Activity() {
    private data class EntryPage(val word: String, var tab: Int = 0)

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val pages = mutableListOf<EntryPage>()
    private var searchVersion = 0
    private var entryVersion = 0
    private var pendingSearch: Runnable? = null
    private lateinit var root: LinearLayout
    private lateinit var searchScreen: LinearLayout
    private lateinit var query: EditText
    private lateinit var results: LinearLayout
    private lateinit var resultsScroll: ScrollView
    private var preferences: Triple<String, Boolean, Boolean>? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.hide()
        root = column().apply {
            isFocusableInTouchMode = true
            setOnApplyWindowInsetsListener { view, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val ime = insets.getInsets(WindowInsets.Type.ime())
                    view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, ime.bottom))
                }
                insets
            }
        }
        searchScreen = column()
        searchScreen.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
            addView(label("Dictionary", 26f, true), weightWidth())
            addView(button("Settings") { startActivity(Intent(this@DictionaryActivity, MainActivity::class.java)) })
        })
        query = EditText(this).apply {
            hint = "Search Chinese or pinyin"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setText(state?.getString("query").orEmpty())
            setOnEditorActionListener { _, action, _ ->
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) false
                else { hideKeyboard(); scheduleSearch(0); true }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = scheduleSearch(160)
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        searchScreen.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
            addView(query, weightWidth())
            addView(button("Clear") { query.text.clear() })
        })
        results = column()
        resultsScroll = ScrollView(this).apply { addView(results) }
        searchScreen.addView(resultsScroll, weightHeight())
        root.addView(searchScreen, weightHeight())
        setContentView(root)
        root.requestFocus()

        val tabs = state?.getIntArray("tabs")
        state?.getStringArrayList("words")?.forEachIndexed { i, word ->
            pages.add(EntryPage(word, tabs?.getOrNull(i) ?: 0))
        }
        if (state == null) readIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent) {
        intent.getStringExtra(EXTRA_WORD)?.takeIf { it.isNotBlank() && it.length <= 128 }?.let {
            pages.clear()
            openEntry(it)
        }
    }

    override fun onResume() {
        super.onResume()
        val current = Triple(Prefs.defLang(this), Prefs.traditional(this), Prefs.zhuyin(this))
        if (current != preferences) {
            preferences = current
            scheduleSearch(0)
            if (pages.isNotEmpty()) showEntry()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("query", query.text.toString())
        outState.putStringArrayList("words", ArrayList(pages.map { it.word }))
        outState.putIntArray("tabs", pages.map { it.tab }.toIntArray())
        super.onSaveInstanceState(outState)
    }

    private fun scheduleSearch(delay: Long) {
        pendingSearch?.let(handler::removeCallbacks)
        val version = ++searchVersion
        val text = query.text.toString().trim()
        results.removeAllViews()
        resultsScroll.scrollTo(0, 0)
        if (text.isEmpty()) {
            results.addView(message("Type or paste Chinese, or enter pinyin, to look up a word."))
            return
        }
        results.addView(message("Searching…"))
        val task = Runnable {
            load({ dict -> dict.search(text, Prefs.traditional(this)) }) { outcome ->
                if (version != searchVersion) return@load
                results.removeAllViews()
                outcome.fold(onSuccess = { entries ->
                    entries.forEach { entry ->
                        val word = displayWord(entry)
                        results.addView(row(word, summary(entry)) { openEntry(word) })
                    }
                    if (entries.isEmpty()) results.addView(message("No matching words"))
                }, onFailure = { results.addView(message("Could not load the dictionary")) })
            }
        }
        pendingSearch = task
        handler.postDelayed(task, delay)
    }

    private fun openEntry(word: String) {
        hideKeyboard()
        pages.add(EntryPage(word))
        showEntry()
    }

    private fun popEntry() {
        ++entryVersion
        pages.removeAt(pages.lastIndex)
        if (pages.isEmpty()) {
            if (root.childCount > 1) root.removeViewAt(1)
            searchScreen.visibility = View.VISIBLE
        } else showEntry()
    }

    @Deprecated("Back is dispatched by Activity")
    override fun onBackPressed() {
        if (pages.isEmpty()) super.onBackPressed() else popEntry()
    }

    private fun showEntry() {
        val page = pages.last()
        val version = ++entryVersion
        searchScreen.visibility = View.GONE
        if (root.childCount > 1) root.removeViewAt(1)
        val screen = column()
        screen.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(button("‹") { popEntry() }.apply {
                contentDescription = "Back"
            })
            addView(label(page.word, 30f, true), weightWidth())
        })
        val pronunciation = message("").apply { visibility = View.GONE }
        screen.addView(pronunciation)
        val tabs = LinearLayout(this)
        screen.addView(tabs)
        val body = column()
        screen.addView(body, weightHeight())
        val names = listOf("DICT", "CHARS", "GLYPHS")
        names.forEachIndexed { i, title ->
            tabs.addView(button(title) {
                if (page.tab != i) {
                    page.tab = i
                    showEntry()
                }
            }.apply {
                isSelected = page.tab == i
                isEnabled = page.tab != i
            }, weightWidth())
        }
        root.addView(screen, weightHeight())
        if (page.tab == 2) showGlyphs(body, page.word) else body.addView(message("Loading…"))
        val tab = page.tab
        load({ dict ->
            val entries = dict.lookup(page.word)
            val chars = if (tab == 1) wordCharacters(page.word).map { it to dict.lookup(it) } else emptyList()
            entries to chars
        }) { outcome ->
            if (version != entryVersion) return@load
            outcome.fold(onSuccess = { (entries, chars) ->
                val readings = entries.map { reading(it) }.distinct()
                if (readings.isNotEmpty()) {
                    pronunciation.text = readings.joinToString("  /  ")
                    pronunciation.visibility = View.VISIBLE
                }
                if (tab != 2) {
                    val content = column()
                    body.removeAllViews()
                    body.addView(ScrollView(this).apply { addView(content) }, weightHeight())
                    if (tab == 0) {
                        if (entries.isEmpty()) content.addView(message("No dictionary entry"))
                        entries.forEach { entry ->
                            content.addView(message(reading(entry) + "\n" +
                                entry.defs.mapIndexed { i, gloss -> "${i + 1}. $gloss" }.joinToString("\n")))
                        }
                    } else {
                        chars.forEach { (char, matches) ->
                            val detail = matches.firstOrNull()?.let(::summary) ?: "No standalone definition"
                            content.addView(row(char, detail, if (char != page.word) {
                                { openEntry(char) }
                            } else null))
                        }
                    }
                }
            }, onFailure = {
                if (tab != 2) {
                    body.removeAllViews()
                    body.addView(message("Could not load the dictionary"))
                }
            })
        }
    }

    private fun showGlyphs(body: LinearLayout, word: String) {
        val chars = wordCharacters(word)
        val list = column()
        val glyphs = mutableListOf<TextView>()
        chars.forEachIndexed { index, char ->
            val glyph = label(char, 100f).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            glyphs.add(glyph)
            list.addView(column().apply {
                addView(label("${index + 1} of ${chars.size}", 14f).apply {
                    gravity = Gravity.END
                    setPadding(dp(12), dp(8), dp(16), 0)
                })
                addView(glyph, weightHeight())
            })
        }
        val scroll = ScrollView(this).apply { addView(list) }
        scroll.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0 && (w != oldRight - oldLeft || h != oldBottom - oldTop)) {
                glyphs.forEachIndexed { i, glyph ->
                    list.getChildAt(i).layoutParams = LinearLayout.LayoutParams(-1, h)
                    glyph.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(w, h - dp(28)).coerceAtLeast(1) * 0.84f)
                }
            }
        }
        body.addView(scroll, weightHeight())
    }

    private fun <T> load(operation: (Dictionary) -> T, deliver: (Result<T>) -> Unit) {
        val lang = Prefs.defLang(this)
        executor.execute {
            val outcome = runCatching {
                synchronized(Dictionary) { operation(Dictionary.activate(this, lang)) }
            }
            runOnUiThread { if (!isDestroyed) deliver(outcome) }
        }
    }

    private fun displayWord(entry: DictEntry) = if (Prefs.traditional(this)) entry.trad else entry.simp
    private fun reading(entry: DictEntry) = Prefs.renderPhonetic(this, entry.pinyin).joinToString(" ") { it.text }
    private fun summary(entry: DictEntry) = reading(entry) + "\n" + entry.defs.firstOrNull().orEmpty()
    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(query.windowToken, 0)
        query.clearFocus()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun weightHeight() = LinearLayout.LayoutParams(-1, 0, 1f)
    private fun weightWidth() = LinearLayout.LayoutParams(0, -2, 1f)
    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun message(value: String) = label(value, 16f).apply {
        setPadding(dp(16), dp(10), dp(16), dp(10))
    }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        setOnClickListener { action() }
    }
    private fun row(word: String, detail: String, action: (() -> Unit)?) = column().apply {
        setPadding(dp(16), dp(8), dp(16), dp(8))
        addView(label(word, 24f, true))
        addView(label(detail, 15f).apply { maxLines = 3 })
        if (action != null) {
            val background = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, background, true)
            setBackgroundResource(background.resourceId)
            isFocusable = true
            setOnClickListener { action() }
        }
    }

    override fun onDestroy() {
        pendingSearch?.let(handler::removeCallbacks)
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_WORD = "app.diandu.WORD"
    }
}
