package app.diandu

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class ReaderService : AccessibilityService() {

    companion object {
        const val TAG = "DianDu"
        private const val AUTO_RESCAN_DEBOUNCE_MS = 500L
        private const val APP_SWITCH_CHECK_DELAY_MS = 250L
        private const val MESSAGE_DURATION_MS = 2000L
        private val ENTRY_PREFERENCE = compareBy<DictEntry>(
            { it.pinyin.firstOrNull()?.isUpperCase() == true },
            { -it.defs.size },
        )
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var wm: WindowManager

    private var floatingButton: View? = null
    private var buttonParams: WindowManager.LayoutParams? = null

    private var overlay: FrameLayout? = null
    private var highlightView: HighlightView? = null
    private var panelView: LinearLayout? = null
    private var panelAtTop = false
    private var tvWord: TextView? = null
    private var tvDefs: TextView? = null

    private var messageView: View? = null
    private val hideMessageRunnable = Runnable { hideMessage() }

    private var snapshot: ScreenSnapshot? = null
    private var scannedPackage: String? = null
    private var selection: CharRef? = null
    private var currentMatch: WordMatch? = null

    // Must stay a field: SharedPreferences only holds listeners weakly.
    private val prefListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == Prefs.KEY_OVERLAY_ENABLED) applyOverlayEnabled()
        }

    override fun onServiceConnected() {
        Log.i(TAG, "service connected")
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        executor.execute { loadDict(Prefs.defLang(this)) }
        showFloatingButton()
        Prefs.registerListener(this, prefListener)
        DictionaryActivity.onVisibilityChanged = ::applyOverlayEnabled
        applyOverlayEnabled()
    }

    /** The in-app toggle: hiding the overlay leaves reading mode and hides
     *  the bubble without touching the accessibility service itself. */
    private fun applyOverlayEnabled() {
        val enabled = bubbleAllowed()
        Log.i(TAG, "overlay enabled: $enabled")
        if (!enabled && overlay != null) exitReadingMode()
        setButtonVisible(enabled)
    }

    private fun bubbleAllowed() = Prefs.overlayEnabled(this) && !DictionaryActivity.isVisible

    private fun loadDict(lang: String) {
        try {
            val d = Dictionary.activate(this, lang)
            Log.i(TAG, "dictionary '$lang' ready: ${d.entryCount} entries" +
                if (d.fallback != null) " (with English fallback)" else "")
        } catch (t: Throwable) {
            Log.e(TAG, "dictionary '$lang' load failed", t)
        }
    }

    /** The dictionary for the enabled definition language. If it isn't open
     *  yet (first use, or the user just switched languages), kicks off a
     *  background build/open and returns null. English stands alone (other
     *  languages are closed); German keeps English open as its fallback. */
    private fun currentDict(): Dictionary? {
        val lang = Prefs.defLang(this)
        val d = Dictionary.loaded(lang)
        if (d != null) {
            if (lang == Dictionary.LANG_EN) {
                Dictionary.releaseOthers(lang)
            } else if (d.fallback == null) {
                // English not open yet (or was closed): wire it back in.
                val en = Dictionary.loaded(Dictionary.LANG_EN)
                if (en != null) d.fallback = en else executor.execute { loadDict(lang) }
            }
            return d
        }
        val pct = Dictionary.buildProgress
        toast(if (pct >= 0) getString(R.string.status_dict_building, pct)
              else getString(R.string.status_dict_loading))
        executor.execute { loadDict(lang) }
        return null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val autoRescanRunnable = Runnable { autoRescan() }
    private val appSwitchCheck = Runnable {
        // Reading mode belongs to the app it scanned; when the foreground
        // app changes (app closed, home pressed, switched away), leave it.
        val scanned = scannedPackage
        val active = rootInActiveWindow?.packageName?.toString()
        if (overlay != null && scanned != null && active != null &&
            active != scanned && active != packageName) {
            Log.i(TAG, "foreground app changed $scanned -> $active, exiting reading mode")
            exitReadingMode()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (overlay == null || event == null) return
        if (event.packageName == packageName) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            handler.removeCallbacks(appSwitchCheck)
            handler.postDelayed(appSwitchCheck, APP_SWITCH_CHECK_DELAY_MS)
        }
        // While reading mode is up, the app underneath may still change on
        // its own (incoming messages, animations, live content). Debounce the
        // change events and re-scan so tap targets stay in sync. Only the
        // scanned app's own events count: the status bar (clock ticks!) and
        // other system windows churn constantly without moving its text.
        if (!Prefs.autoRescan(this)) return
        if (event.packageName?.toString() != scannedPackage) return
        handler.removeCallbacks(autoRescanRunnable)
        handler.postDelayed(autoRescanRunnable, AUTO_RESCAN_DEBOUNCE_MS)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        DictionaryActivity.onVisibilityChanged = null
        Prefs.unregisterListener(this, prefListener)
        handler.removeCallbacks(autoRescanRunnable)
        handler.removeCallbacks(appSwitchCheck)
        hideMessage()
        removeOverlay()
        floatingButton?.let { runCatching { wm.removeView(it) } }
        floatingButton = null
        executor.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (overlay != null) {
            // Screen geometry changed; stale rectangles would mislead.
            exitReadingMode()
        }
    }

    // ---------------------------------------------------------------- button

    private fun showFloatingButton() {
        if (floatingButton != null) return
        val size = dp(52)
        val button = TextView(this).apply {
            text = "讀"
            setTextColor(0x33FFFFFF)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), 0x80000000.toInt())
            }
        }
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8)
            y = resources.displayMetrics.heightPixels / 3
        }

        val slop = dp(8)
        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0
        var moved = false
        button.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (moved || Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        if (!moved) Log.i(TAG, "drag started, dx=$dx dy=$dy")
                        moved = true
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // Judge the click by DOWN→UP distance rather than a flag
                    // accumulated over MOVE events: some devices deliver
                    // spurious MOVEs that would otherwise swallow the tap.
                    val dist = Math.max(Math.abs(ev.rawX - downX), Math.abs(ev.rawY - downY))
                    Log.i(TAG, "button up, moved=$moved dist=$dist")
                    if (dist <= slop) {
                        if (overlay == null) enterReadingMode() else exitReadingMode()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching { wm.addView(button, params) }.onSuccess {
            floatingButton = button
            buttonParams = params
        }
    }

    private fun setButtonVisible(visible: Boolean) {
        floatingButton?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /** In reading mode the bubble becomes a draggable ✕ that exits. */
    private fun setButtonReading(reading: Boolean) {
        (floatingButton as? TextView)?.text = if (reading) "✕" else "讀"
    }

    /** Windows of the same type stack by add order; re-add the button so it
     *  stays tappable above the fullscreen reading overlay. */
    private fun raiseButton() {
        val b = floatingButton ?: return
        val p = buttonParams ?: return
        runCatching { wm.removeView(b); wm.addView(b, p) }
    }

    // ---------------------------------------------------------- reading mode

    private fun enterReadingMode() {
        if (currentDict() == null) return
        val snap = ScreenScanner.scan(this)
        Log.i(TAG, "scan: ${snap.runs.size} runs, ${snap.order.size} tappable chars")
        if (snap.order.isEmpty()) {
            toast(getString(R.string.toast_no_text))
            return
        }
        snapshot = snap
        scannedPackage = rootInActiveWindow?.packageName?.toString()
        selection = null
        currentMatch = null
        if (overlay == null) buildOverlay()
        // No panel until a word is selected — nothing occludes the text. The
        // bubble morphs into a draggable ✕ raised above the overlay.
        panelView?.visibility = View.GONE
        highlightView?.rects = emptyList()
        setButtonReading(true)
        raiseButton()
        toast(getString(R.string.hint_tap))
    }

    private fun exitReadingMode() {
        handler.removeCallbacks(autoRescanRunnable)
        handler.removeCallbacks(appSwitchCheck)
        removeOverlay()
        snapshot = null
        scannedPackage = null
        selection = null
        setButtonReading(false)
        setButtonVisible(bubbleAllowed())
    }

    private fun autoRescan() {
        if (overlay == null) return
        val prevSel = selection
        val prevMatch = currentMatch
        val prevRunText = prevSel?.let { snapshot?.runs?.getOrNull(it.run)?.text }
        val prevRect = prevSel?.let { snapshot?.runs?.getOrNull(it.run)?.rects?.getOrNull(it.index) }
        val snap = ScreenScanner.scan(this)
        Log.i(TAG, "auto-rescan: ${snap.runs.size} runs, ${snap.order.size} tappable chars")
        snapshot = snap
        // Re-select the same character if its text run still exists on screen;
        // several runs can share the same text (duplicate title views), so
        // prefer the one closest to where the selection was. The match (incl.
        // any manual ⊖⊕ adjustment) carries over since the text is identical.
        if (prevSel != null && prevRunText != null && prevMatch != null) {
            val best = snap.runs.withIndex()
                .filter { it.value.text == prevRunText }
                .minByOrNull { (_, run) ->
                    val r = run.rects.getOrNull(prevSel.index) ?: return@minByOrNull Float.MAX_VALUE
                    val old = prevRect ?: return@minByOrNull 0f
                    val dx = r.centerX() - old.centerX()
                    val dy = r.centerY() - old.centerY()
                    dx * dx + dy * dy
                }
            if (best != null) {
                selection = CharRef(best.index, prevSel.index)
                applyMatch(best.value, prevMatch)
                return
            }
        }
        selection = null
        highlightView?.rects = emptyList()
    }

    private fun removeOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        highlightView = null
        panelView = null
        panelAtTop = false
        tvWord = null
        tvDefs = null
    }

    // ------------------------------------------------------------ overlay UI

    private fun buildOverlay() {
        val root = object : FrameLayout(this) {
            var downX = 0f; var downY = 0f
            override fun onTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY }
                    MotionEvent.ACTION_UP -> {
                        if (Math.abs(ev.rawX - downX) < dp(10) && Math.abs(ev.rawY - downY) < dp(10)) {
                            onScreenTapped(ev.rawX, ev.rawY)
                        }
                    }
                }
                return true
            }
        }

        val highlight = HighlightView(this)
        root.addView(highlight, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // ---- bottom definition panel
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0xF5222222.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(18), dp(14), dp(18), dp(10))
            elevation = dp(8).toFloat()
        }

        val word = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            // The headword doubles as the copy button.
            setOnClickListener { copySelection() }
        }
        panel.addView(word)

        val defs = TextView(this).apply {
            setTextColor(0xFFDDDDDD.toInt())
            textSize = 15f
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        val scroll = object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) {
                val cap = MeasureSpec.makeMeasureSpec(
                    resources.displayMetrics.heightPixels / 3, MeasureSpec.AT_MOST)
                super.onMeasure(w, cap)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            addView(defs)
        }
        panel.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        // ---- navigation row
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun navButton(label: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            // Padding is invisible (transparent background) but extends the tap target;
            // 48dp minimum height matches the platform accessibility guideline.
            setPadding(dp(12), dp(14), dp(12), dp(14))
            minHeight = dp(48)
            // Bounded ripple confined to a rounded rect, so a press flashes visibly.
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(0x50, 0xFF, 0xFF, 0xFF)),
                null,
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(8).toFloat()
                }
            )
            isClickable = true
            setOnClickListener { onClick() }
        }
        nav.addView(navButton("◀") { step(-1) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(navButton("⊖") { adjustSelection(-1) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(navButton("⊕") { adjustSelection(+1) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(navButton("▶") { step(+1) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(navButton("✕") { exitReadingMode() },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(nav, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        panel.addView(navButton("Open in dictionary") {
            val selected = currentMatch?.word ?: return@navButton
            exitReadingMode()
            startActivity(Intent(this, DictionaryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(DictionaryActivity.EXTRA_WORD, selected))
        }.apply { textSize = 15f })

        panel.visibility = View.GONE
        root.addView(panel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply { leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(14) })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        runCatching { wm.addView(root, params) }.onSuccess {
            overlay = root
            highlightView = highlight
            panelView = panel
            panelAtTop = false
            tvWord = word
            tvDefs = defs
        }
    }

    private fun copySelection() {
        val word = currentMatch?.word ?: run {
            toast(getString(R.string.hint_headword_copies))
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("DianDu", word))
        // Android 13+ shows its own clipboard confirmation too, but that one
        // is layered below accessibility overlays and hides behind our panel,
        // so always show our own bubble in front.
        toast(getString(R.string.toast_copied, word))
    }

    // ------------------------------------------------------------- selection

    private fun onScreenTapped(x: Float, y: Float) {
        val snap = snapshot ?: return
        val ref = snap.hitTest(x, y, dp(16).toFloat()) ?: return
        select(ref)
    }

    private fun step(delta: Int) {
        val snap = snapshot ?: return
        if (snap.order.isEmpty()) return
        val cur = selection
        if (cur == null) {
            select(snap.order[if (delta > 0) 0 else snap.order.size - 1])
            return
        }
        val match = currentMatch
        var i = snap.order.indexOf(cur).coerceAtLeast(0)
        // Skip every character still belonging to the selected word: stepping
        // onto them would re-select the same word (matchAt picks the word
        // containing the character), so one press must clear the whole word.
        repeat(snap.order.size) {
            i = (i + delta).mod(snap.order.size)
            val ref = snap.order[i]
            val inCurrentWord = match != null && ref.run == cur.run &&
                ref.index >= match.start && ref.index < match.start + match.length
            if (!inCurrentWord) {
                select(ref)
                return
            }
        }
    }

    private fun select(ref: CharRef) {
        val snap = snapshot ?: return
        val d = currentDict() ?: return
        selection = ref
        val run = snap.runs[ref.run]
        val match = d.matchAt(run.text, ref.index) ?: return
        applyMatch(run, match)
    }

    /** Grow (⊕) or shrink (⊖) the selection by one character at its right
     *  edge; the start stays anchored. Growing stops at the end of the text
     *  run and at non-Chinese characters. */
    private fun adjustSelection(delta: Int) {
        val snap = snapshot ?: return
        val d = currentDict() ?: return
        val sel = selection ?: return
        val match = currentMatch ?: return
        val run = snap.runs.getOrNull(sel.run) ?: return
        val newLen = match.length + delta
        if (newLen < 1) return
        val end = match.start + newLen
        if (end > run.text.length) return
        if (delta > 0 && !Dictionary.isChinese(run.text[end - 1])) return
        val word = run.text.substring(match.start, end)
        applyMatch(run, WordMatch(word, match.start, newLen, d.lookup(word)))
    }

    private fun applyMatch(run: TextRun, match: WordMatch) {
        currentMatch = match

        val rects = mergeLineRects(
            (match.start until match.start + match.length).mapNotNull { run.rects.getOrNull(it) })
        highlightView?.rects = rects

        renderMatch(match)

        // With a selection on screen the panel takes over from the ✕ bubble.
        setButtonVisible(false)
        panelView?.let { panel ->
            panel.visibility = View.VISIBLE
            // Dock after layout so the measured height reflects this content.
            panel.post { dockPanelAwayFrom(rects) }
        }
    }

    /** Docks the panel at the bottom unless it would cover the selection,
     *  in which case it moves to the top (staying at the bottom if the
     *  selection would collide with both positions). */
    private fun dockPanelAwayFrom(rects: List<RectF>) {
        val panel = panelView ?: return
        val root = overlay ?: return
        if (rects.isEmpty() || panel.height == 0) return
        val sel = RectF(rects[0])
        for (r in rects) sel.union(r)
        val pad = dp(20).toFloat()
        sel.inset(-pad, -pad)

        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val rootTop = loc[1].toFloat()
        val rootBottom = rootTop + root.height
        @Suppress("DEPRECATION")
        val topInset = root.rootWindowInsets?.systemWindowInsetTop ?: 0
        val h = panel.height.toFloat()

        val overlapsBottom = sel.bottom > rootBottom - dp(14) - h
        val overlapsTop = sel.top < rootTop + topInset + dp(10) + h
        val wantTop = overlapsBottom && !overlapsTop
        if (wantTop == panelAtTop) return
        panelAtTop = wantTop
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        lp.gravity = if (wantTop) Gravity.TOP else Gravity.BOTTOM
        lp.topMargin = if (wantTop) topInset + dp(10) else 0
        lp.bottomMargin = if (wantTop) 0 else dp(14)
        panel.layoutParams = lp
    }

    private fun renderMatch(match: WordMatch) {
        val word = tvWord ?: return
        val defs = tvDefs ?: return

        val entries = match.entries
        if (entries.isEmpty()) {
            if (match.length in 2..4 && Dictionary.loaded(Prefs.defLang(this)) != null) {
                renderPerCharBreakdown(match)
            } else {
                word.text = match.word
                defs.text = getString(R.string.no_entry)
            }
            return
        }

        val trad = Prefs.traditional(this)
        fun formOf(e: DictEntry) = if (trad) e.trad else e.simp

        // Headword in the preferred script, characters colored by the tones
        // of the first entry.
        val mainEntry = preferredEntry(entries) ?: entries[0]
        val primary = formOf(mainEntry)
        val firstSyllables = Prefs.renderPhonetic(this, mainEntry.pinyin)
        val head = SpannableStringBuilder(primary)
        if (firstSyllables.size == primary.length) {
            for (i in firstSyllables.indices) {
                head.setSpan(ForegroundColorSpan(toneColor(firstSyllables[i].tone)),
                    i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        word.text = head

        val sb = SpannableStringBuilder()
        for ((n, e) in entries.withIndex()) {
            if (n > 0) sb.append("\n\n")
            // Entries whose headword differs from the big one (e.g. several
            // traditional forms of the same simplified word) show their form.
            val form = formOf(e)
            if (form != primary) {
                val s = sb.length
                sb.append(form).append("  ")
                sb.setSpan(ForegroundColorSpan(Color.WHITE), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(RelativeSizeSpan(1.15f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val pStart = sb.length
            for ((i, syl) in Prefs.renderPhonetic(this, e.pinyin).withIndex()) {
                if (i > 0) sb.append(" ")
                val s = sb.length
                sb.append(syl.text)
                sb.setSpan(ForegroundColorSpan(toneColor(syl.tone)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            sb.setSpan(StyleSpan(Typeface.BOLD), pStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(1.15f), pStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            for ((i, def) in e.defs.withIndex()) {
                sb.append("\n")
                val s = sb.length
                sb.append("${i + 1}. ")
                sb.setSpan(ForegroundColorSpan(0xFF777777.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append(def)
            }
        }
        defs.text = sb
        (defs.parent as? ScrollView)?.scrollTo(0, 0)
    }

    /** A manually grown selection with no exact dictionary entry: keep the
     *  phrase readable by synthesizing the pronunciation character by
     *  character, with each character's own entries listed below. */
    private fun renderPerCharBreakdown(match: WordMatch) {
        val word = tvWord ?: return
        val defs = tvDefs ?: return
        val d = currentDict() ?: return
        val perChar = match.word.map { d.lookup(it.toString()) }

        val readings = perChar.map { entries ->
            preferredEntry(entries)?.let { Prefs.renderPhonetic(this, it.pinyin).firstOrNull() }
                ?: Pinyin.Syllable("?", 0)
        }

        val head = SpannableStringBuilder(match.word)
        for (i in readings.indices) {
            head.setSpan(ForegroundColorSpan(toneColor(readings[i].tone)),
                i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        word.text = head

        val sb = SpannableStringBuilder()
        for ((i, syl) in readings.withIndex()) {
            if (i > 0) sb.append(" ")
            val s = sb.length
            sb.append(syl.text)
            sb.setSpan(ForegroundColorSpan(toneColor(syl.tone)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.setSpan(StyleSpan(Typeface.BOLD), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(1.15f), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        sb.append("\n")
        var s = sb.length
        sb.append(getString(R.string.no_entry_breakdown))
        sb.setSpan(ForegroundColorSpan(0xFF777777.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(0.85f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        for ((i, allEntries) in perChar.withIndex()) {
            // List the preferred reading first.
            val entries = allEntries.sortedWith(ENTRY_PREFERENCE)
            sb.append("\n\n")
            s = sb.length
            sb.append(match.word[i]).append("  ")
            sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(Color.WHITE), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (entries.isEmpty()) {
                s = sb.length
                sb.append(getString(R.string.no_entry))
                sb.setSpan(ForegroundColorSpan(0xFF777777.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }
            for ((n, e) in entries.withIndex()) {
                if (n > 0) sb.append("\n     ")
                s = sb.length
                sb.append(Prefs.renderPhonetic(this, e.pinyin).joinToString(" ") { it.text })
                val tone = Prefs.renderPhonetic(this, e.pinyin).firstOrNull()?.tone ?: 0
                sb.setSpan(ForegroundColorSpan(toneColor(tone)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                s = sb.length
                sb.append(" — ").append(e.defs.joinToString("; "))
                sb.setSpan(ForegroundColorSpan(0xFFDDDDDD.toInt()), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        defs.text = sb
        (defs.parent as? ScrollView)?.scrollTo(0, 0)
    }

    /** One box around the whole word rather than per character: union
     *  consecutive character rects that sit on the same text line, starting
     *  a new box only at a line wrap. */
    private fun mergeLineRects(rects: List<RectF>): List<RectF> {
        val out = ArrayList<RectF>()
        for (r in rects) {
            val last = out.lastOrNull()
            val overlap = if (last == null) 0f else
                minOf(last.bottom, r.bottom) - maxOf(last.top, r.top)
            if (last != null && overlap > 0.5f * minOf(last.height(), r.height())) {
                last.union(r)
            } else {
                out.add(RectF(r))
            }
        }
        return out
    }

    /** For characters/words with several entries (多音字), prefer the common
     *  reading: not a capitalized proper noun, then the one with more
     *  definitions (读 dú beats the pause-mark reading dòu). */
    private fun preferredEntry(entries: List<DictEntry>): DictEntry? =
        entries.sortedWith(ENTRY_PREFERENCE).firstOrNull()

    private fun toneColor(tone: Int): Int = when (tone) {
        1 -> 0xFFEF5350.toInt() // red
        2 -> 0xFF66BB6A.toInt() // green
        3 -> 0xFF42A5F5.toInt() // blue
        4 -> 0xFFBA68C8.toInt() // purple
        5 -> 0xFFB0BEC5.toInt() // neutral gray
        else -> Color.WHITE
    }

    // ---------------------------------------------------------------- helpers

    /** Toast-like transient bubble drawn as our own overlay window: system
     *  toasts from background services are unreliably suppressed on newer
     *  Android versions, and we have overlay powers anyway. */
    private fun toast(msg: String) {
        hideMessage()
        val tv = TextView(this).apply {
            text = msg
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xF2333333.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            elevation = dp(6).toFloat()
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(140)
        }
        runCatching { wm.addView(tv, params) }.onSuccess { messageView = tv }
        handler.removeCallbacks(hideMessageRunnable)
        handler.postDelayed(hideMessageRunnable, MESSAGE_DURATION_MS)
    }

    private fun hideMessage() {
        messageView?.let { runCatching { wm.removeView(it) } }
        messageView = null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Draws the highlight boxes for the currently selected word. */
    private class HighlightView(service: ReaderService) : View(service) {
        var rects: List<RectF> = emptyList()
            set(value) { field = value; invalidate() }

        private val fill = Paint().apply { color = 0x40FFC107; style = Paint.Style.FILL }
        private val stroke = Paint().apply {
            color = 0xFFFFC107.toInt(); style = Paint.Style.STROKE
            strokeWidth = 2 * resources.displayMetrics.density; isAntiAlias = true
        }
        private val loc = IntArray(2)

        override fun onDraw(canvas: Canvas) {
            if (rects.isEmpty()) return
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
            val r = 3 * resources.displayMetrics.density
            val pad = 1.5f * resources.displayMetrics.density
            for (rect in rects) {
                val rr = RectF(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad)
                canvas.drawRoundRect(rr, r, r, fill)
                canvas.drawRoundRect(rr, r, r, stroke)
            }
            canvas.restore()
        }
    }
}
