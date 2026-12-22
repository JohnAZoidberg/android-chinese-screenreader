package app.diandu

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var dictStatus: TextView
    private lateinit var dictProgress: ProgressBar
    private lateinit var serviceStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The theme's action bar isn't visibly drawn but its title node shows
        // up in the accessibility tree as a phantom tap target for our own
        // reading mode; the layout has its own title.
        actionBar?.hide()

        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
        })

        dictStatus = TextView(this).apply { textSize = 15f }
        dictProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = android.view.View.GONE
        }
        serviceStatus = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }

        val enableButton = Button(this).apply {
            text = getString(R.string.btn_open_accessibility)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        root.addView(dictStatus, lp(dp(16)))
        root.addView(dictProgress, lp(dp(4)))
        root.addView(serviceStatus, lp(dp(16)))
        root.addView(enableButton, lp(dp(12)))
        root.addView(Switch(this).apply {
            text = getString(R.string.pref_overlay)
            textSize = 15f
            isChecked = Prefs.overlayEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setOverlayEnabled(this@MainActivity, v) }
        }, lp(dp(12)))

        fun prefRow(title: String, optionA: String, optionB: String,
                    initialA: Boolean, onChange: (Boolean) -> Unit): View {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply { text = title; textSize = 15f },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val a = RadioButton(this).apply { id = View.generateViewId(); text = optionA }
            val b = RadioButton(this).apply { id = View.generateViewId(); text = optionB }
            val group = RadioGroup(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(a); addView(b)
                check(if (initialA) a.id else b.id)
                setOnCheckedChangeListener { _, checkedId -> onChange(checkedId == a.id) }
            }
            row.addView(group)
            return row
        }
        root.addView(prefRow(getString(R.string.pref_phonetic),
            getString(R.string.pref_zhuyin), getString(R.string.pref_pinyin),
            Prefs.zhuyin(this)) { Prefs.setZhuyin(this, it) }, lp(dp(20)))
        root.addView(prefRow(getString(R.string.pref_script),
            getString(R.string.pref_trad), getString(R.string.pref_simp),
            Prefs.traditional(this)) { Prefs.setTraditional(this, it) }, lp(dp(4)))
        root.addView(TextView(this).apply { text = getString(R.string.pref_deflang) }, lp(dp(12)))
        val languages = listOf(Dictionary.LANG_EN, Dictionary.LANG_DE, Dictionary.LANG_BOTH)
        root.addView(RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(R.string.pref_lang_en, R.string.pref_lang_de, R.string.pref_lang_both)
                .forEachIndexed { index, title ->
                    addView(RadioButton(context).apply {
                        id = View.generateViewId()
                        setText(title)
                        isChecked = languages[index] == Prefs.defLang(context)
                    })
                }
            setOnCheckedChangeListener { group, id ->
                Prefs.setDefLang(context, languages[group.indexOfChild(group.findViewById(id))])
                ensureDictionary()
            }
        }, lp(dp(4)))
        root.addView(Switch(this).apply {
            text = getString(R.string.pref_autorescan)
            textSize = 15f
            isChecked = Prefs.autoRescan(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setAutoRescan(this@MainActivity, v) }
        }, lp(dp(12)))
        root.addView(TextView(this).apply {
            text = getString(R.string.howto)
            textSize = 14f
        }, lp(dp(24)))
        root.addView(TextView(this).apply {
            text = getString(R.string.attribution)
            textSize = 12f
            alpha = 0.6f
        }, lp(dp(24)))

        setContentView(ScrollView(this).apply { addView(root) })

        ensureDictionary()
    }

    private fun lp(topMargin: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { this.topMargin = topMargin; gravity = Gravity.START }

    /** Builds/opens the dictionary for the enabled definition language and
     *  closes the other one — only the enabled dictionary stays open. */
    private fun ensureDictionary() {
        val lang = Prefs.defLang(this)
        if (!Dictionary.isReady(this, lang)) {
            dictProgress.visibility = android.view.View.VISIBLE
            dictStatus.text = getString(R.string.status_dict_building, 0)
        }
        executor.execute {
            try {
                val d = Dictionary.activate(this, lang) { pct ->
                    runOnUiThread {
                        dictProgress.progress = pct
                        dictStatus.text = getString(R.string.status_dict_building, pct)
                    }
                }
                runOnUiThread {
                    if (Prefs.defLang(this) != lang) return@runOnUiThread
                    dictProgress.visibility = android.view.View.GONE
                    dictStatus.text = getString(R.string.status_dict_ready, "%,d".format(d.entryCount))
                }
            } catch (t: Throwable) {
                runOnUiThread { dictStatus.text = t.message ?: "dictionary error" }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val enabled = isServiceEnabled()
        serviceStatus.text = getString(
            if (enabled) R.string.status_service_on else R.string.status_service_off)
        serviceStatus.setTextColor(if (enabled) 0xFF2E7D32.toInt() else 0xFFC62828.toInt())
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any { it.equals("$packageName/${ReaderService::class.java.name}", true) }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
