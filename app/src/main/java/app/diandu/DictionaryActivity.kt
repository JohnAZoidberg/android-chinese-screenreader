package app.diandu

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import java.util.Locale
import java.util.concurrent.Executors

class DictionaryActivity : Activity() {
    private data class EntryPage(val word: String, var tab: Int = 0)

    private data class Palette(
        val paper: Int, val surface: Int, val ink: Int, val muted: Int,
        val accent: Int, val tint: Int, val rule: Int
    )

    private val dark by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private val colors by lazy {
        if (dark) Palette(0xff141c1a.toInt(), 0xff1d2925.toInt(), 0xffecf3ec.toInt(),
            0xffaabbb2.toInt(), 0xff91d7b6.toInt(), 0xff243d33.toInt(), 0xff32443d.toInt())
        else Palette(0xfffaf8f2.toInt(), 0xfffffdf8.toInt(), 0xff192924.toInt(),
            0xff52655c.toInt(), 0xff23664f.toInt(), 0xffe5efe7.toInt(), 0xffdbe3da.toInt())
    }

    private val glyphTypeface by lazy { resources.getFont(R.font.iansui_regular) }
    private val history by lazy { LookupHistory(this) }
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
            setBackgroundColor(colors.paper)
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
            setPadding(dp(22), dp(12), dp(16), dp(12))
            addView(column().apply {
                addView(eyebrow("DIANDU  點讀"))
                addView(label("Dictionary", 32f, true))
            }, weightWidth())
            addView(control("Settings") {
                startActivity(Intent(this@DictionaryActivity, MainActivity::class.java))
            })
        })
        query = EditText(this).apply {
            hint = "Search Chinese or pinyin"
            textSize = 16f
            setTextColor(colors.ink)
            setHintTextColor(colors.muted)
            background = null
            setPadding(dp(10), 0, dp(4), 0)
            minHeight = dp(52)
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
        val searchBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(colors.surface, 16, colors.rule)
            addView(label("⌕", 24f).apply {
                gravity = Gravity.CENTER
                setTextColor(colors.accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(36), dp(48)))
            addView(query, weightWidth())
            addView(control("×", 23f) { query.text.clear() }.apply {
                contentDescription = "Clear search"
            })
        }
        searchScreen.addView(searchBar, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(20), 0, dp(20), dp(10))
        })
        results = column().apply { setPadding(dp(20), dp(8), dp(20), dp(16)) }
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

    override fun onStart() {
        super.onStart()
        visibleInstances++
        onVisibilityChanged?.invoke()
    }

    override fun onStop() {
        stopAudio()
        visibleInstances--
        onVisibilityChanged?.invoke()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val current = Triple(Prefs.defLang(this), Prefs.traditional(this), Prefs.zhuyin(this))
        if (current != preferences) {
            preferences = current
            query.hint = if (current.first == Dictionary.LANG_EN) "Search Chinese or pinyin"
                else "Chinese, pinyin or German"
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
            showHistory()
            return
        }
        results.addView(message("Searching…"))
        val task = Runnable {
            load({ dict -> dict.searchInput(text, Prefs.traditional(this)) }) { outcome ->
                if (version != searchVersion) return@load
                results.removeAllViews()
                outcome.fold(onSuccess = { result ->
                    if (text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) {
                        results.addView(control("Look up in 台語") {
                            results.removeAllViews()
                            hideKeyboard()
                            results.addView(control("‹ Dictionary results") { scheduleSearch(0) })
                            val panel = column()
                            results.addView(panel)
                            showTaigi(panel, text)
                        })
                    }
                    if (result.words.isNotEmpty()) {
                        results.addView(sectionTitle(if (result.isSentence) "WORDS IN SENTENCE" else "RESULTS"))
                    }
                    result.words.forEach { word ->
                        results.addView(if (result.isSentence) sentenceRow(word) else {
                            val entry = word.entries.first()
                            row(toned(word.text, entry.pinyin), reading(entry), entry.defs.firstOrNull().orEmpty()) {
                                openEntry(displayWord(entry))
                            }
                        })
                        results.addView(divider())
                    }
                    if (result.words.isEmpty()) results.addView(message("No matching words"))
                }, onFailure = { results.addView(message("Could not load the dictionary")) })
            }
        }
        pendingSearch = task
        handler.postDelayed(task, delay)
    }

    private fun showHistory() {
        val words = history.words()
        if (words.isEmpty()) {
            results.addView(column().apply {
                background = shape(colors.tint, 16)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                addView(eyebrow("OFFLINE DICTIONARY"))
                addView(label("Look up a word", 22f, true).apply {
                    setPadding(0, dp(5), 0, dp(4))
                })
                addView(label("Type a word, enter pinyin, or paste a Chinese sentence.", 15f).apply {
                    setTextColor(colors.muted)
                })
            })
            return
        }

        results.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(sectionTitle("RECENT LOOKUPS").apply {
                setPadding(0, 0, 0, 0)
            }, weightWidth())
            addView(control("Clear history") {
                AlertDialog.Builder(this@DictionaryActivity)
                    .setTitle("Clear lookup history?")
                    .setMessage("This removes the recent words saved on this device.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        history.clear()
                        scheduleSearch(0)
                    }
                    .show()
            })
        })
        val rows = words.map { word ->
            row(word, "", "") { openEntry(word) }.also {
                results.addView(it)
                results.addView(divider())
            }
        }
        // History stores only the words; fill in pronunciation, tone colors
        // and gloss like a search result once the lookups finish.
        val version = searchVersion
        load({ dict -> words.map { preferredReadings(dict.lookup(it)).firstOrNull() } }) { outcome ->
            if (version != searchVersion) return@load
            outcome.getOrNull()?.forEachIndexed { i, entry ->
                if (entry == null) return@forEachIndexed
                val word = words[i]
                val index = results.indexOfChild(rows[i])
                results.removeViewAt(index)
                results.addView(row(toned(word, entry.pinyin), reading(entry),
                    entry.defs.firstOrNull().orEmpty()) { openEntry(word) }, index)
            }
        }
    }

    private fun openEntry(word: String) {
        hideKeyboard()
        history.record(word)
        pages.add(EntryPage(word))
        showEntry()
    }

    private fun popEntry() {
        ++entryVersion
        pages.removeAt(pages.lastIndex)
        if (pages.isEmpty()) {
            if (root.childCount > 1) root.removeViewAt(1)
            searchScreen.visibility = View.VISIBLE
            if (query.text.isBlank()) scheduleSearch(0)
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
        val titles = listOf("DICT", "CHARS", "GLYPHS", "台語", "WRITE")
        val screen = object : LinearLayout(this) {
            var picker: android.widget.Spinner? = null
            private var startX = 0f
            private var startY = 0f
            private var tracking = false

            // WritingPad disallows interception for gestures that start on the grid.
            override fun onInterceptTouchEvent(event: MotionEvent) = trackSwipe(event)

            private fun trackSwipe(event: MotionEvent): Boolean {
                val spinner = picker ?: return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        tracking = page.tab == titles.lastIndex
                        startX = event.x
                        startY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> if (tracking) {
                        val dy = event.y - startY
                        val dx = event.x - startX
                        if (kotlin.math.abs(dy) >= dp(48) && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                            tracking = false
                            val next = spinner.selectedItemPosition + if (dy < 0) 1 else -1
                            if (next in 0 until spinner.count) spinner.setSelection(next)
                            return true
                        }
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL,
                    MotionEvent.ACTION_UP -> tracking = false
                }
                return false
            }

            // Empty space in the header has no child touch target.
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (tracking) trackSwipe(event)
                return true
            }
        }.apply { orientation = LinearLayout.VERTICAL }
        screen.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(16), 0)
            addView(control("‹", 28f) { popEntry() }.apply { contentDescription = "Back" })
            addView(eyebrow("DICTIONARY"))
        })
        val headword = label(page.word, 46f, true).apply {
            setPadding(dp(22), 0, dp(22), 0)
            maxLines = 2
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DianDu", page.word))
                if (Build.VERSION.SDK_INT < 33) {
                    Toast.makeText(context, getString(R.string.toast_copied, page.word), Toast.LENGTH_SHORT).show()
                }
            }
        }
        screen.addView(headword)
        val pronunciation = label("", 17f).apply {
            setTextColor(colors.accent)
            setPadding(dp(22), 0, dp(22), dp(12))
            visibility = View.GONE
            maxLines = 2
        }
        screen.addView(pronunciation)
        val tabs = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), 0) }
        lateinit var selectTab: (Int, Boolean) -> Unit
        val body = SwipeTabs(this) { selectTab(it, true) }
        val buttons = mutableListOf<TextView>()
        val indicators = mutableListOf<View>()
        val panels = List(titles.size) { column().also { body.addView(it, FrameLayout.LayoutParams(-1, -1)) } }

        selectTab = { index, animate ->
            if (index == 3 && panels[index].childCount == 0)
                showTaigi(entryContent(panels[index]), page.word)
            page.tab = index
            headword.textSize = if (index == titles.lastIndex) 28f else 46f
            body.show(index, animate)
            for (i in panels.indices) {
                val active = i == index
                buttons[i].isSelected = active
                buttons[i].setTextColor(if (active) colors.accent else colors.muted)
                indicators[i].visibility = if (active) View.VISIBLE else View.INVISIBLE
            }
        }

        titles.forEachIndexed { i, title ->
            tabs.addView(FrameLayout(this).apply {
                val button = control(title, 12f) { selectTab(i, true) }.apply {
                    setPadding(0, 0, 0, 0)
                }
                val indicator = View(this@DictionaryActivity).apply {
                    background = shape(colors.accent, 2)
                }
                addView(button, FrameLayout.LayoutParams(-1, dp(48)))
                addView(indicator, FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM).apply {
                    setMargins(dp(14), 0, dp(14), 0)
                })
                buttons.add(button)
                indicators.add(indicator)
            }, weightWidth())
        }

        // Keep the header and each scroll view attached when changing or swiping tabs.
        screen.addView(tabs)
        screen.addView(divider())
        screen.addView(body, weightHeight())
        val definitions = entryContent(panels[0])
        val characters = entryContent(panels[1])
        definitions.addView(message("Loading…"))
        characters.addView(message("Loading…"))
        showGlyphs(panels[2], page.word)
        val pad = WritingPad(this, colors.ink, colors.rule, colors.surface)
        panels.last().apply {
            setPadding(dp(16), dp(12), dp(16), dp(8))
            addView(pad, weightHeight())
            addView(LinearLayout(this@DictionaryActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                val chars = wordCharacters(page.word)
                val trace = android.widget.CheckBox(context).apply {
                    text = "Trace"
                    setTextColor(colors.accent)
                    isEnabled = chars.isNotEmpty()
                }
                addView(trace)
                var selected = 0
                if (chars.size > 1) {
                    addView(android.widget.Spinner(context).apply {
                        screen.picker = this
                        contentDescription = "Character to trace"
                        adapter = android.widget.ArrayAdapter(context,
                            android.R.layout.simple_spinner_dropdown_item, chars)
                        onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                            override fun onNothingSelected(parent: android.widget.AdapterView<*>) = Unit
                            override fun onItemSelected(parent: android.widget.AdapterView<*>,
                                view: View?, position: Int, id: Long) {
                                if (selected == position) return
                                pad.clear()
                                selected = position
                                if (trace.isChecked) pad.setReference(chars[selected], glyphTypeface)
                            }
                        }
                    }, weightWidth())
                }
                trace.setOnCheckedChangeListener { _, checked ->
                    pad.setReference(if (checked) chars[selected] else null, glyphTypeface)
                }
                addView(control("Undo") { pad.undo() }, weightWidth())
                addView(control("Clear") { pad.clear() }, weightWidth())
            })
        }
        selectTab(page.tab, false)
        root.addView(screen, weightHeight())

        // Load both dictionary panels once per entry, independent of the selected tab.
        load({ dict ->
            val entries = preferredReadings(dict.lookup(page.word))
            val chars = wordCharacters(page.word).map { it to dict.lookup(it) }
            entries to chars
        }) { outcome ->
            if (version != entryVersion) return@load
            definitions.removeAllViews()
            characters.removeAllViews()
            outcome.fold(onSuccess = { (entries, chars) ->
                headword.text = toned(page.word, entries.firstOrNull()?.pinyin)
                val readings = entries.map { reading(it) }.distinct()
                if (readings.isNotEmpty()) {
                    pronunciation.text = readings.joinToString("  /  ")
                    pronunciation.visibility = View.VISIBLE
                }
                if (entries.isEmpty()) definitions.addView(message("No dictionary entry"))
                else definitions.addView(sectionTitle("DEFINITIONS"))
                entries.forEach { entry ->
                    definitions.addView(definition(entry), LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = dp(10)
                    })
                }
                characters.addView(sectionTitle("CHARACTERS"))
                chars.forEach { (char, matches) ->
                    val first = matches.firstOrNull()
                    characters.addView(row(toned(char, first?.pinyin), first?.let(::reading).orEmpty(),
                        first?.defs?.firstOrNull() ?: "No standalone definition",
                        if (char != page.word) { { openEntry(char) } } else null))
                    characters.addView(divider())
                }
            }, onFailure = {
                definitions.addView(message("Could not load the dictionary"))
                characters.addView(message("Could not load the dictionary"))
            })
        }
    }

    private val taigi by lazy { Taigi(assets.open("taigi.dat")) }
    private val audio by lazy { TaigiAudio(noBackupFilesDir) }
    private var player: android.media.MediaPlayer? = null
    private var playback = 0
    private var importing = false

    private fun notice(text: String) =
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun stopAudio() {
        playback++
        player?.release()
        player = null
    }

    private fun play(path: String) {
        stopAudio()
        val request = playback
        executor.execute {
            val clip = runCatching { audio.recording(path) }
            runOnUiThread {
                if (isDestroyed || request != playback) return@runOnUiThread
                runCatching {
                    val bytes = clip.getOrThrow()
                    val media = android.media.MediaPlayer()
                    player = media
                    media.setDataSource(object : android.media.MediaDataSource() {
                        override fun getSize() = bytes.size.toLong()
                        override fun close() = Unit
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                            if (position !in 0 until getSize()) return -1
                            val start = position.toInt()
                            val count = minOf(size, bytes.size - start)
                            bytes.copyInto(buffer, offset, start, start + count)
                            return count
                        }
                    })
                    media.setOnPreparedListener { if (it === player) it.start() }
                    media.setOnCompletionListener { if (it === player) stopAudio() }
                    media.setOnErrorListener { it, _, _ ->
                        if (it === player) {
                            stopAudio()
                            notice("Could not play recording")
                        }
                        true
                    }
                    media.prepareAsync()
                }.onFailure {
                    stopAudio()
                    notice("Could not play recording")
                }
            }
        }
    }

    private fun showTaigi(panel: LinearLayout, text: String) {
        panel.addView(message("Looking up 台語…"))
        executor.execute {
            val matches = runCatching { taigi.search(text) }
            runOnUiThread {
                if (isDestroyed || !panel.isAttachedToWindow) return@runOnUiThread
                panel.removeAllViews()
                val found = matches.getOrNull()
                if (found == null) {
                    panel.addView(message("Could not load 台語 dictionary"))
                    return@runOnUiThread
                }
                panel.addView(message("教育部《臺灣台語常用詞辭典》 · CC BY-ND 3.0 TW"))
                panel.addView(control("Word recordings") { manageAudio() })
                if (found.words.isNotEmpty()) panel.addView(sectionTitle("WORDS & DEFINITION MATCHES"))
                for (word in found.words) {
                    panel.addView(label(word.han, 23f, true))
                    panel.addView(label(word.reading, 18f).apply { setTextColor(colors.accent) })
                    word.meanings.forEach { panel.addView(label(it, 15f)) }
                    if (word.audio.isNotEmpty()) panel.addView(control("▶ Listen") {
                        if (audio.installed) play(word.audio) else manageAudio()
                    })
                    panel.addView(divider())
                }
                if (found.examples.isNotEmpty()) panel.addView(sectionTitle("EXAMPLES"))
                for (example in found.examples) {
                    panel.addView(label(example.han, 20f, true))
                    panel.addView(label(example.reading, 17f).apply { setTextColor(colors.accent) })
                    panel.addView(message(example.mandarin))
                    panel.addView(divider())
                }
                if (found.words.isEmpty() && found.examples.isEmpty())
                    panel.addView(message("No matches. Try a shorter phrase in traditional Chinese."))
            }
        }
    }

    private fun manageAudio() {
        if (importing) return notice("Importing recordings…")
        val dialog = AlertDialog.Builder(this).setTitle("台語 word recordings")
            .setNegativeButton("Cancel", null)
        if (audio.installed) {
            dialog.setMessage("Remove the offline recordings from DianDu? Your original ZIP will be kept.")
                .setPositiveButton("Remove") { _, _ ->
                    stopAudio()
                    notice(if (audio.remove()) "Recordings removed" else "Could not remove recordings")
                }
        } else {
            dialog.setMessage("Download 詞條音檔mp3 (sutiau-mp3.zip) in your browser. Then choose Import ZIP here. DianDu keeps a private copy (~292 MB).")
                .setNeutralButton("Download page") { _, _ ->
                    val url = android.net.Uri.parse("https://sutian.moe.edu.tw/zh-hant/siongkuantsuguan/")
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (_: android.content.ActivityNotFoundException) {
                        notice("No browser available")
                    }
                }
                .setPositiveButton("Import ZIP") { _, _ ->
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }, PICK_AUDIO)
                }
        }
        dialog.show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_AUDIO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importing = true
        notice("Importing recordings…")
        executor.execute {
            val result = runCatching {
                requireNotNull(contentResolver.openInputStream(uri)).use { audio.install(it, taigi) }
            }
            runOnUiThread {
                importing = false
                notice(if (result.isSuccess) "台語 recordings ready" else
                    "Import failed. Check free space and choose the complete sutiau-mp3.zip.")
            }
        }
    }

    private fun entryContent(panel: LinearLayout): LinearLayout {
        val content = column().apply { setPadding(dp(20), dp(12), dp(20), dp(20)) }
        panel.addView(ScrollView(this).apply { addView(content) }, weightHeight())
        return content
    }

    private data class StrokeRecord(val offset: Int, val size: Int)

    private val strokeIndex by lazy {
        DataInputStream(assets.open("strokes.bin").buffered()).use { input ->
            // Skip the one-line license notice before the fixed-width index.
            while (input.readByte().toInt() != 10) continue
            buildMap {
                repeat(input.readInt()) {
                    put(input.readInt(), StrokeRecord(input.readInt(), input.readInt()))
                }
            }
        }
    }

    private fun strokeData(char: String): String? {
        val record = strokeIndex[char.codePointAt(0)] ?: return null
        val bytes = ByteArray(record.size)
        DataInputStream(assets.open("strokes.bin")).use { input ->
            check(input.skipBytes(record.offset) == record.offset)
            input.readFully(bytes)
        }
        return GZIPInputStream(bytes.inputStream()).bufferedReader().use { it.readText() }
    }

    private fun showGlyphs(body: LinearLayout, word: String) {
        val chars = wordCharacters(word)
        val list = column()
        val glyphs = mutableListOf<TextView>()
        chars.forEachIndexed { index, char ->
            val glyph = label(char, 100f).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = glyphTypeface
                textLocale = if (Prefs.traditional(this@DictionaryActivity)) Locale.TAIWAN
                    else Locale.SIMPLIFIED_CHINESE
            }
            glyphs.add(glyph)
            val strokes = StrokeView(this, colors.ink, colors.accent).apply { visibility = View.GONE }
            val heading = eyebrow("CHARACTER")
            val play = control("Play strokes") {}.apply { visibility = View.GONE }
            executor.execute {
                val data = strokeData(char) ?: return@execute
                runOnUiThread {
                    play.visibility = View.VISIBLE
                    fun restore() {
                        strokes.stop()
                        glyph.visibility = View.VISIBLE
                        heading.text = "CHARACTER"
                        play.text = "Play strokes"
                    }
                    play.setOnClickListener {
                        if (strokes.visibility == View.VISIBLE) {
                            restore()
                        } else {
                            glyph.visibility = View.INVISIBLE
                            play.text = "Stop"
                            strokes.play(data, { heading.text = it }, ::restore)
                        }
                    }
                }
            }
            list.addView(column().apply {
                setPadding(dp(20), dp(12), dp(20), dp(16))
                addView(LinearLayout(this@DictionaryActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(heading, weightWidth())
                    addView(play)
                    addView(eyebrow("${index + 1} of ${chars.size}").apply {
                        background = shape(colors.tint, 20)
                        setPadding(dp(12), dp(7), dp(12), dp(7))
                    })
                })
                addView(FrameLayout(this@DictionaryActivity).apply {
                    background = shape(colors.surface, 18, colors.rule)
                    addView(GlyphGuide(), FrameLayout.LayoutParams(-1, -1))
                    addView(glyph, FrameLayout.LayoutParams(-1, -1))
                    addView(strokes, FrameLayout.LayoutParams(-1, -1))
                }, weightHeight().apply { topMargin = dp(8) })
            })
        }
        // Pages one character at a time: a swipe or fling moves at most one glyph
        // and always settles with a whole glyph filling the viewport.
        val scroll = object : ScrollView(this) {
            private var viewportWidth = 0
            private var viewportHeight = 0
            private var startPage = 0
            private var flung = false

            private fun pageAt(y: Int) = if (height > 0) Math.round(y.toFloat() / height) else 0
            private fun snapTo(page: Int) =
                smoothScrollTo(0, page.coerceIn(0, chars.size - 1) * height)

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> startPage = pageAt(scrollY)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        flung = false
                        val handled = super.onTouchEvent(event)
                        if (!flung) snapTo(pageAt(scrollY).coerceIn(startPage - 1, startPage + 1))
                        return handled
                    }
                }
                return super.onTouchEvent(event)
            }

            override fun fling(velocityY: Int) {
                flung = true
                snapTo(startPage + if (velocityY > 0) 1 else -1)
            }

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val page = if (oldh > 0) Math.round(scrollY.toFloat() / oldh) else 0
                post { scrollTo(0, page * h) }
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = MeasureSpec.getSize(widthMeasureSpec)
                val h = MeasureSpec.getSize(heightMeasureSpec)
                if (w > 0 && h > 0 && (w != viewportWidth || h != viewportHeight)) {
                    viewportWidth = w
                    viewportHeight = h
                    glyphs.forEachIndexed { i, glyph ->
                        list.getChildAt(i).layoutParams.height = h
                        glyph.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                            minOf(w - dp(56), h - dp(90)).coerceAtLeast(1) * 0.81f)
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply { addView(list) }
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
    private fun reading(entry: DictEntry) = reading(entry.pinyin)
    private fun toned(word: String, pinyin: String?) = ToneColors.colorize(word, pinyin, dark, colors.ink)
    private fun reading(pinyin: String) = Prefs.renderPhonetic(this, pinyin).joinToString(" ") { it.text }
    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(query.windowToken, 0)
        query.clearFocus()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun weightHeight() = LinearLayout.LayoutParams(-1, 0, 1f)
    private fun weightWidth() = LinearLayout.LayoutParams(0, -2, 1f)
    private fun shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }

    private fun ripple(radius: Int = 12) = RippleDrawable(
        ColorStateList.valueOf(colors.tint), null, shape(0xffffffff.toInt(), radius))

    private fun label(value: CharSequence, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(colors.ink)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun eyebrow(value: String) = label(value, 11f, true).apply {
        letterSpacing = 0.13f
        setTextColor(colors.accent)
    }

    private fun sectionTitle(value: String) = eyebrow(value).apply {
        setPadding(0, dp(4), 0, dp(10))
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(colors.rule)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    private fun message(value: String) = label(value, 15f).apply {
        setTextColor(colors.muted)
        setPadding(0, dp(12), 0, dp(12))
    }

    private fun control(value: String, size: Float = 13f, action: () -> Unit) =
        android.widget.Button(this).apply {
            text = value
            textSize = size
            isAllCaps = false
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(colors.accent)
            background = ripple()
            stateListAnimator = null
            setOnClickListener { action() }
        }

    private fun row(word: CharSequence, pronunciation: String, detail: String, action: (() -> Unit)?) =
        resultRow(action) {
            addView(LinearLayout(this@DictionaryActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(word, 25f, true), LinearLayout.LayoutParams(-2, -2).apply {
                    marginEnd = dp(10)
                })
                if (pronunciation.isNotBlank()) addView(label(pronunciation, 14f).apply {
                    setTextColor(colors.accent)
                }, weightWidth())
            })
            if (detail.isNotBlank()) addView(previewGloss(detail))
        }

    private fun sentenceRow(word: SentenceWord): View {
        if (word.entries.isEmpty()) return row(word.text, "", "No dictionary entry", null)
        val readings = readingPreviews(word.entries)
        val target = displayWord(preferredReadings(word.entries).first())
        if (readings.size == 1) {
            val preview = readings.single()
            return row(toned(word.text, preview.pinyin), reading(preview.pinyin), preview.glosses.joinToString("; ")) {
                openEntry(target)
            }
        }
        return resultRow({ openEntry(target) }) {
            addView(label(toned(word.text, readings.first().pinyin), 25f, true))
            readings.forEach { preview ->
                addView(label(reading(preview.pinyin), 14f, true).apply {
                    setPadding(0, dp(5), 0, 0)
                    setTextColor(colors.accent)
                })
                if (preview.glosses.isNotEmpty()) addView(previewGloss(preview.glosses.joinToString("; ")))
            }
        }
    }

    private fun previewGloss(value: String) = label(value, 15f).apply {
        setTextColor(colors.muted)
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun resultRow(action: (() -> Unit)?, content: LinearLayout.() -> Unit) =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(11), dp(6), dp(11))
            addView(column().apply(content), weightWidth())
            if (action != null) {
                addView(label("›", 22f).apply {
                    setPadding(dp(8), 0, dp(2), 0)
                    setTextColor(colors.muted)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                background = ripple()
                isFocusable = true
                setOnClickListener { action() }
            }
        }

    private fun definition(entry: DictEntry) = column().apply {
        background = shape(colors.surface, 14, colors.rule)
        setPadding(dp(14), dp(11), dp(14), dp(10))
        addView(label(listOfNotNull(entry.language, reading(entry)).joinToString("  "), 15f, true).apply {
            setTextColor(colors.accent)
            setPadding(0, 0, 0, dp(7))
        })
        entry.defs.forEachIndexed { i, gloss ->
            addView(label("${i + 1}.  $gloss", 16f).apply {
                setPadding(0, dp(3), 0, dp(3))
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
    }

    private inner class GlyphGuide : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.rule
            strokeWidth = dp(1).toFloat()
            style = Paint.Style.STROKE
        }

        override fun onDraw(canvas: Canvas) {
            val half = minOf(width, height) * 0.44f
            val x = width / 2f
            val y = height / 2f
            canvas.drawRect(x - half, y - half, x + half, y + half, paint)
            canvas.drawLine(x - half, y, x + half, y, paint)
            canvas.drawLine(x, y - half, x, y + half, paint)
        }
    }

    override fun onDestroy() {
        pendingSearch?.let(handler::removeCallbacks)
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val PICK_AUDIO = 41
        private var visibleInstances = 0
        internal val isVisible: Boolean get() = visibleInstances > 0
        internal var onVisibilityChanged: (() -> Unit)? = null

        const val EXTRA_WORD = "app.diandu.WORD"
    }
}
