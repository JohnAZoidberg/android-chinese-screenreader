package app.diandu

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

internal class Taigi(input: InputStream) {
    data class Word(val han: String, val reading: String, val audio: String,
                    val meanings: MutableList<String> = mutableListOf())
    data class Example(val han: String, val reading: String, val mandarin: String)
    data class Matches(val words: List<Word>, val examples: List<Example>)

    private val words = mutableMapOf<String, Word>()
    private val comparisons = mutableMapOf<String, MutableSet<String>>()
    private val examples = mutableListOf<Example>()

    init {
        GZIPInputStream(input).bufferedReader().forEachLine { line ->
            val fields = line.split('\t')
            val key = fields[1]
            when (fields[0]) {
                "詞目" -> {
                    val audio = fields[4].let { if (it.isEmpty()) "" else "${key.toInt() / 1000}/$it.mp3" }
                    words[key] = Word(fields[2], fields[3], audio)
                }
                "義項" -> words.getValue(key).meanings.add(fields[2])
                "詞彙比較" -> comparisons.getOrPut(key) { mutableSetOf() }.add(fields[2])
                "例句" -> examples.add(Example(key, fields[2], fields[3]))
            }
        }
    }

    fun search(text: String): Matches {
        val query = text.trim().trimEnd('？', '！', '。', '?', '!')
        if (query.isBlank()) return Matches(emptyList(), emptyList())
        val equivalents = comparisons[query].orEmpty()
        val hits = words.values.mapNotNull { word ->
            val rank = when {
                word.han in equivalents -> 0
                word.han == query -> 1
                word.meanings.any { it.startsWith(query) } -> 2
                query.length > 1 && word.meanings.any { query in it } -> 3
                else -> return@mapNotNull null
            }
            rank to word
        }.sortedBy { it.first }.take(12).map { it.second }
        val phrases = examples.filter { query in it.mandarin || query in it.han }
            .sortedBy { it.mandarin.length }.take(12)
        return Matches(hits, phrases)
    }

    fun validate(zip: ZipFile) {
        for (word in words.values) {
            if (word.audio.isNotEmpty()) {
                require(zip.getEntry(word.audio)?.size in 1L..262144L)
            }
        }
    }
}

internal class TaigiAudio(directory: File) {
    private val archive = File(directory, "sutiau-mp3.zip")
    val installed get() = archive.exists()

    fun install(source: InputStream, dictionary: Taigi) {
        val temp = File.createTempFile("taigi", ".zip", archive.parentFile)
        try {
            temp.outputStream().buffered().use { out ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 512L * 1024 * 1024)
                    out.write(buffer, 0, count)
                }
            }
            ZipFile(temp).use(dictionary::validate)
            check(temp.renameTo(archive))
        } finally {
            temp.delete()
        }
    }

    fun remove() = archive.delete()

    fun recording(path: String): ByteArray = ZipFile(archive).use { zip ->
        val entry = requireNotNull(zip.getEntry(path))
        require(entry.size in 1L..262144L)
        val bytes = ByteArray(entry.size.toInt())
        java.io.DataInputStream(zip.getInputStream(entry)).use { it.readFully(bytes) }
        bytes
    }
}
