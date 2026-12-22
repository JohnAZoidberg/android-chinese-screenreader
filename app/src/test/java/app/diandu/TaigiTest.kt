package app.diandu

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TaigiTest {
    @get:Rule val folder = TemporaryFolder()
    private val dictionary by lazy { Taigi(File("src/main/assets/taigi.dat").inputStream()) }

    @Test fun lookup() {
        val apology = dictionary.search("不好意思").words.first { it.han == "歹勢" }
        assertEquals("pháinn-sè", apology.reading)
        assertTrue(apology.audio.endsWith(".mp3"))
        assertTrue(dictionary.search("沒關係").words.any { it.han == "無要緊" })
        assertEquals("你咧創啥物？", dictionary.search("你在做什麼？").examples.first().han)
        assertTrue(dictionary.search("？").words.isEmpty())
    }

    @Test fun invalidImportKeepsPreviousArchive() {
        val existing = folder.newFile("sutiau-mp3.zip")
        existing.writeText("previous")
        val audio = TaigiAudio(folder.root)
        assertTrue(runCatching { audio.install("bad".byteInputStream(), dictionary) }.isFailure)
        assertEquals("previous", existing.readText())
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    @Test fun officialRecordings() {
        val source = System.getenv("TAIGI_ZIP")
        org.junit.Assume.assumeNotNull(source)
        val audio = TaigiAudio(folder.root)
        File(source!!).inputStream().use { audio.install(it, dictionary) }
        assertTrue(audio.installed)
        val word = dictionary.search("不好意思").words.first { it.han == "歹勢" }
        assertTrue(audio.recording(word.audio).isNotEmpty())
        assertTrue(audio.remove())
        assertFalse(audio.installed)
    }
}
