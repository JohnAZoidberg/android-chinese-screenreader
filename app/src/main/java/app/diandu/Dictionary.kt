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
)

data class WordMatch(
    val word: String,
    val start: Int,
    val length: Int,
    val entries: List<DictEntry>,
)

/**
 * CC-CEDICT backed dictionary. On first use, the bundled gzipped CEDICT file is
 * parsed into a SQLite database (~125k entries, a few seconds); afterwards
 * lookups are indexed exact matches on the simplified/traditional headword.
 */
class Dictionary private constructor(private val db: SQLiteDatabase) {

    val entryCount: Long by lazy {
        db.compileStatement("SELECT COUNT(*) FROM entries").simpleQueryForLong()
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
        return out
    }

    /**
     * Finds the best dictionary word covering character [index] of [text]:
     * the longest match that contains the tapped character, ties broken in
     * favor of the word that starts at the tapped character.
     */
    fun matchAt(text: String, index: Int): WordMatch? {
        if (index !in text.indices) return null
        for (len in SEG_MAX_LEN downTo 1) {
            for (start in index downTo maxOf(0, index - len + 1)) {
                if (start + len > text.length) continue
                if (start + len <= index) break
                val word = text.substring(start, start + len)
                if (!word.all { isChinese(it) }) continue
                val entries = lookup(word)
                if (entries.isNotEmpty()) return WordMatch(word, start, len, entries)
            }
        }
        // No entry anywhere: still select the single tapped character.
        return WordMatch(text.substring(index, index + 1), index, 1, emptyList())
    }

    companion object {
        private const val SEG_MAX_LEN = 8
        private const val DB_NAME = "cedict.db"
        // Gzipped CC-CEDICT. Named .dat because AAPT silently strips a .gz
        // extension and stores the asset decompressed under the inner name.
        private const val ASSET = "cedict.dat"
        private val LINE_RE = Regex("""^(\S+) (\S+) \[([^\]]*)\] /(.+)/\s*$""")

        @Volatile private var instance: Dictionary? = null
        @Volatile var buildProgress: Int = -1 // 0..100 while building, -1 otherwise
            private set

        fun isChinese(c: Char): Boolean {
            val block = Character.UnicodeBlock.of(c)
            return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
                block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
        }

        fun hasChinese(s: CharSequence): Boolean = s.any { isChinese(it) }

        fun isReady(context: Context): Boolean = context.getDatabasePath(DB_NAME).exists()

        /**
         * Returns the dictionary, building the database from the bundled
         * CEDICT file if needed. Call from a background thread on first run.
         */
        @Synchronized
        fun get(context: Context, onProgress: ((Int) -> Unit)? = null): Dictionary {
            instance?.let { return it }
            val appContext = context.applicationContext
            val dbFile = appContext.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) {
                dbFile.parentFile?.mkdirs()
                val tmp = java.io.File(dbFile.path + ".tmp")
                tmp.delete()
                val db = SQLiteDatabase.openOrCreateDatabase(tmp, null)
                try {
                    build(appContext, db, onProgress)
                    db.close()
                    tmp.renameTo(dbFile)
                } catch (t: Throwable) {
                    db.close()
                    tmp.delete()
                    throw t
                } finally {
                    buildProgress = -1
                }
            }
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
            return Dictionary(db).also { instance = it }
        }

        private fun build(context: Context, db: SQLiteDatabase, onProgress: ((Int) -> Unit)?) {
            db.execSQL("CREATE TABLE entries (trad TEXT NOT NULL, simp TEXT NOT NULL, pinyin TEXT NOT NULL, defs TEXT NOT NULL)")
            val totalBytes = 3_970_000f // compressed size, progress approximation
            val counting = object : java.io.FilterInputStream(context.assets.open(ASSET)) {
                var read = 0L
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) read += it }
            }
            val reader = BufferedReader(InputStreamReader(GZIPInputStream(counting), Charsets.UTF_8))
            val stmt = db.compileStatement("INSERT INTO entries VALUES (?, ?, ?, ?)")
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
                    stmt.executeInsert()
                    if (++n % 2000 == 0) {
                        val pct = (counting.read / totalBytes * 100).toInt().coerceIn(0, 99)
                        buildProgress = pct
                        onProgress?.invoke(pct)
                    }
                }
                db.execSQL("CREATE INDEX idx_simp ON entries(simp)")
                db.execSQL("CREATE INDEX idx_trad ON entries(trad)")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                reader.close()
            }
            buildProgress = 100
            onProgress?.invoke(100)
        }
    }
}
