package app.diandu

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

data class DictEntry(
    val trad: String,
    val simp: String,
    val pinyin: String,
    val defs: List<String>,
    val language: String? = null,
)

internal fun bilingualEntries(english: List<DictEntry>, german: List<DictEntry>) =
    english.map { it.copy(language = "EN") } + german.map { it.copy(language = "DE") }

data class WordMatch(
    val word: String,
    val start: Int,
    val length: Int,
    val entries: List<DictEntry>,
)

/**
 * One dictionary in CEDICT format: CC-CEDICT (Chinese-English, "en") or
 * HanDeDict (Chinese-German, "de"). Each language is its own SQLite database,
 * built lazily from the bundled gzipped file the first time that language is
 * used — only the enabled dictionary ever costs build time or disk space.
 */
class Dictionary private constructor(
    private val db: SQLiteDatabase,
    private val secondary: Dictionary? = null,
    private val bilingual: Boolean = false,
) {
    val entryCount: Long by lazy {
        db.compileStatement("SELECT COUNT(*) FROM entries").simpleQueryForLong() +
            if (bilingual) secondary!!.entryCount else 0L
    }

    fun lookup(word: String): List<DictEntry> {
        val out = ArrayList<DictEntry>(2)
        db.rawQuery(
            "SELECT trad, simp, pinyin, defs FROM entries WHERE simp = ? OR trad = ?",
            arrayOf(word, word)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(DictEntry(c.getString(0), c.getString(1), c.getString(2), c.getString(3).split('/')))
            }
        }
        if (bilingual) return bilingualEntries(out, secondary!!.lookup(word))
        if (out.isEmpty()) secondary?.let { return it.lookup(word) }
        return out
    }

    fun search(query: String, traditional: Boolean, limit: Int = 60): List<DictEntry> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val phonetic = text.all {
            it in 'a'..'z' || it in 'A'..'Z' || it in '1'..'5' ||
                it.isWhitespace() || it in "'’:-" ||
                Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN ||
                Character.getType(it) == Character.NON_SPACING_MARK.toInt()
        }
        val key = if (phonetic) pinyinSearchKey(text) else text
        if (key.isEmpty()) return emptyList()
        val headword = if (traditional) "trad" else "simp"
        val columns = if (phonetic) listOf("search_pinyin") else listOf("trad", "simp")
        val upper = key + String(Character.toChars(Character.MAX_CODE_POINT))
        val where = columns.joinToString(" OR ") { "($it >= ? AND $it < ?)" }
        val exact = columns.joinToString(" OR ") { "$it = ?" }
        val args = columns.map { key } + columns.flatMap { listOf(key, upper) } + limit.toString()
        val results = db.rawQuery(
            """SELECT trad, simp, pinyin, defs, MIN(CASE WHEN $exact THEN 0 ELSE 1 END) AS rank
                FROM entries WHERE $where GROUP BY $headword
                ORDER BY rank, length($headword), $headword LIMIT ?""",
            args.toTypedArray()
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getInt(4) to DictEntry(cursor.getString(0), cursor.getString(1),
                        cursor.getString(2), cursor.getString(3).split('/')))
                }
            }
        }
        val extra = secondary?.search(text, traditional, limit).orEmpty()
        fun word(e: DictEntry) = if (traditional) e.trad else e.simp
        return (results.map { it.second } + extra).distinctBy(::word)
            .sortedWith(compareBy<DictEntry> {
                if (phonetic) pinyinSearchKey(it.pinyin) != key else it.trad != key && it.simp != key
            }.thenBy { word(it).length }.thenBy(::word))
            .take(limit)
    }

    private fun searchGerman(key: String, traditional: Boolean): List<DictEntry> {
        val word = if (traditional) "trad" else "simp"
        return db.rawQuery(
            """SELECT trad, simp, pinyin, gloss, MIN(rank) AS best
               FROM terms JOIN entries ON entries.rowid = terms.entry
               WHERE term = ? GROUP BY $word
               ORDER BY best, length($word), $word LIMIT 60""", arrayOf(key)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(DictEntry(cursor.getString(0), cursor.getString(1), cursor.getString(2),
                        listOf(cursor.getString(3))))
                }
            }
        }
    }

    internal fun searchInput(text: String, traditional: Boolean): SearchResult {
        val matches = search(text, traditional)
        val german = if (bilingual) secondary else if (secondary != null) this else null
        val translations = if (german != null && text.length >= 2 && text.all { it.isLetter() && it.code < 256 })
            german.searchGerman(germanKey(text), traditional) else emptyList()
        val direct = if (translations.isEmpty()) matches else {
            val key = pinyinSearchKey(text)
            val (exact, prefixes) = matches.partition { pinyinSearchKey(it.pinyin) == key }
            (exact + translations + prefixes).distinctBy { if (traditional) it.trad else it.simp }.take(60)
        }
        if (direct.isNotEmpty()) {
            return SearchResult(false, direct.map {
                SentenceWord(if (traditional) it.trad else it.simp, listOf(it))
            })
        }
        val words = sentenceWords(text, SEG_MAX_LEN, ::lookup)
        return if (words.size > 1 || words.singleOrNull()?.entries?.isNotEmpty() == true) SearchResult(true, words)
        else SearchResult(false, emptyList())
    }

    /**
     * Finds the best dictionary word covering character [index] of [text]:
     * the longest match that contains the tapped character, ties broken in
     * favor of the word that starts at the tapped character.
     */
    fun matchAt(text: String, index: Int, startsHere: Boolean = false): WordMatch? =
        findWord(text, index, startsHere, ::lookup)

    private class Source(val asset: String, val dbName: String, val gzBytes: Long)

    companion object {
        const val LANG_EN = "en"
        const val LANG_DE = "de"
        const val LANG_BOTH = "both"

        private const val SEG_MAX_LEN = 8

        internal fun findWord(
            text: String, index: Int, startsHere: Boolean, lookup: (String) -> List<DictEntry>,
        ): WordMatch? {
            if (index !in text.indices) return null
            for (len in SEG_MAX_LEN downTo 1) {
                val earliest = if (startsHere) index else maxOf(0, index - len + 1)
                for (start in index downTo earliest) {
                    if (start + len > text.length) continue
                    val word = text.substring(start, start + len)
                    if (!word.all { isChinese(it) }) continue
                    val entries = lookup(word)
                    if (entries.isNotEmpty()) return WordMatch(word, start, len, entries)
                }
            }
            // No entry anywhere: still select the single tapped character.
            return WordMatch(text.substring(index, index + 1), index, 1, emptyList())
        }

        private val SOURCES = mapOf(
            // v2 includes the normalized pinyin search index.
            LANG_EN to Source("cedict.dat", "cedict-v2.db", 3_970_000L),
            LANG_DE to Source("handedict.dat", "handedict-v3.db", 6_141_000L),
        )

        private val LINE_RE = Regex("""^(\S+) (\S+) \[([^\]]*)\] /(.+)/\s*$""")

        private val instances = HashMap<String, Dictionary>()
        @Volatile var buildProgress: Int = -1 // 0..100 while building, -1 otherwise
            private set

        fun isChinese(c: Char): Boolean {
            val block = Character.UnicodeBlock.of(c)
            return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
                block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
        }

        fun hasChinese(s: CharSequence): Boolean = s.any { isChinese(it) }

        fun isReady(context: Context, lang: String): Boolean =
            if (lang == LANG_BOTH) isReady(context, LANG_EN) && isReady(context, LANG_DE)
            else context.getDatabasePath(SOURCES.getValue(lang).dbName).exists()

        /** The dictionary for [lang] if it is already open, without building. */
        @Synchronized
        fun loaded(lang: String): Dictionary? {
            val en = instances[LANG_EN] ?: return null
            if (lang == LANG_EN) return en
            val de = instances[LANG_DE] ?: return null
            return if (lang == LANG_BOTH) Dictionary(en.db, de, bilingual = true)
            else Dictionary(de.db, en)
        }

        /** Closes and drops every open dictionary except [keep], releasing
         *  its connection and page cache — only the enabled language stays. */
        @Synchronized
        fun releaseOthers(keep: String) {
            instances.keys.filter { it != keep }.forEach { lang ->
                instances.remove(lang)?.db?.close()
            }
        }

        /** Compose views over the two cached databases without changing either source. */
        @Synchronized
        fun activate(context: Context, lang: String, onProgress: ((Int) -> Unit)? = null): Dictionary {
            get(context, LANG_EN, onProgress)
            if (lang == LANG_EN) releaseOthers(LANG_EN)
            else get(context, LANG_DE, onProgress)
            return loaded(lang)!!
        }

        /**
         * Returns the dictionary for [lang], building its database from the
         * bundled file if needed. Call from a background thread on first run.
         */
        @Synchronized
        private fun get(context: Context, lang: String, onProgress: ((Int) -> Unit)? = null): Dictionary {
            instances[lang]?.let { return it }
            val source = SOURCES.getValue(lang)
            val appContext = context.applicationContext
            val dbFile = appContext.getDatabasePath(source.dbName)
            if (!dbFile.exists()) {
                dbFile.parentFile?.mkdirs()
                val tmp = java.io.File(dbFile.path + ".tmp")
                tmp.delete()
                val db = SQLiteDatabase.openOrCreateDatabase(tmp, null)
                try {
                    build(appContext, db, source, onProgress)
                    db.close()
                    check(tmp.renameTo(dbFile))
                    if (lang == LANG_DE) appContext.deleteDatabase("handedict-v2.db")
                } catch (t: Throwable) {
                    db.close()
                    tmp.delete()
                    throw t
                } finally {
                    buildProgress = -1
                }
            }
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            return Dictionary(db).also { instances[lang] = it }
        }

        private fun build(context: Context, db: SQLiteDatabase, source: Source, onProgress: ((Int) -> Unit)?) {
            db.execSQL("CREATE TABLE entries (trad TEXT NOT NULL, simp TEXT NOT NULL, pinyin TEXT NOT NULL, defs TEXT NOT NULL, search_pinyin TEXT NOT NULL)")
            val counting = object : java.io.FilterInputStream(context.assets.open(source.asset)) {
                var read = 0L
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) read += it }
            }
            val reader = BufferedReader(InputStreamReader(GZIPInputStream(counting), Charsets.UTF_8))
            val stmt = db.compileStatement("INSERT INTO entries VALUES (?, ?, ?, ?, ?)")
            val termInsert = if (source == SOURCES[LANG_DE]) {
                db.execSQL("CREATE TABLE terms(term TEXT, entry INTEGER, rank INTEGER, gloss TEXT)")
                db.compileStatement("INSERT INTO terms VALUES (?, ?, ?, ?)")
            } else null
            db.beginTransaction()
            try {
                var line: String?
                var n = 0
                while (reader.readLine().also { line = it } != null) {
                    val l = line ?: break
                    if (l.startsWith("#")) continue
                    val m = LINE_RE.matchEntire(l) ?: continue
                    stmt.bindString(1, m.groupValues[1])
                    stmt.bindString(2, m.groupValues[2])
                    stmt.bindString(3, m.groupValues[3])
                    stmt.bindString(4, m.groupValues[4])
                    stmt.bindString(5, pinyinSearchKey(m.groupValues[3]))
                    val id = stmt.executeInsert()
                    if (termInsert != null) {
                        for ((term, hit) in germanTerms(m.groupValues[4])) {
                            termInsert.bindString(1, term)
                            termInsert.bindLong(2, id)
                            termInsert.bindLong(3, hit.first.toLong())
                            termInsert.bindString(4, hit.second)
                            termInsert.executeInsert()
                        }
                    }
                    if (++n % 2000 == 0) {
                        val pct = (counting.read / source.gzBytes.toFloat() * 100).toInt().coerceIn(0, 99)
                        buildProgress = pct
                        onProgress?.invoke(pct)
                    }
                }
                db.execSQL("CREATE INDEX idx_simp ON entries(simp)")
                db.execSQL("CREATE INDEX idx_trad ON entries(trad)")
                db.execSQL("CREATE INDEX idx_pinyin ON entries(search_pinyin)")
                if (termInsert != null) db.execSQL("CREATE INDEX idx_term ON terms(term)")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                termInsert?.close()
                stmt.close()
                reader.close()
            }
            buildProgress = 100
            onProgress?.invoke(100)
        }
    }
}
