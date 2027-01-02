package app.krypton.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class UpdaterTest {

    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    private fun release(tag: String, digest: String?): String {
        val field = digest?.let { ",\"digest\":\"$it\"" }.orEmpty()
        return "{\"tag_name\":\"$tag\",\"assets\":[{\"browser_download_url\":\"https://x/notes.txt\"}," +
            "{\"browser_download_url\":\"https://x/krypton.apk\"$field}]}"
    }

    private fun apk() = File.createTempFile("update", ".apk").apply {
        deleteOnExit()
        writeText("abc")
    }

    @Test
    fun findsNewerRelease() {
        val release = Updater.parse(release("1.0.1V", "sha256:$hash"), 10000)!!
        assertEquals(10001, release.code)
        assertEquals("https://x/krypton.apk", release.apkUrl)
    }

    @Test
    fun ignoresCurrentAndOlderReleases() {
        assertNull(Updater.parse(release("1.0.0V", "sha256:$hash"), 10000))
        assertNull(Updater.parse(release("1.0.0V", "sha256:$hash"), 10001))
    }

    @Test
    fun readsVersionTags() {
        assertEquals(10000, Updater.versionCode("1.0.0V"))
        assertEquals(10203, Updater.versionCode("1.2.3V"))
        listOf("v111", "1.0.0", "v1.0.0V", "1.100.0V").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { Updater.versionCode(it) }
        }
    }

    @Test
    fun rejectsReleaseWithoutValidDigest() {
        listOf(null, "", "null", "sha256:", "sha256:abc", "sha1:$hash", hash, "sha256:${"g".repeat(64)}").forEach {
            assertThrows(it, IllegalStateException::class.java) { Updater.parse(release("1.0.1V", it), 10000) }
        }
    }

    @Test
    fun acceptsMatchingFile() {
        Updater.verify(apk(), "sha256:$hash")
        Updater.verify(apk(), "sha256:${hash.uppercase()}")
    }

    @Test
    fun rejectsOtherFile() {
        listOf("sha256:${"0".repeat(64)}", "", hash).forEach {
            assertThrows(it, IllegalStateException::class.java) { Updater.verify(apk(), it) }
        }
    }
}
