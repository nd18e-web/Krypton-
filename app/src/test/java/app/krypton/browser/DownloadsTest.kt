package app.krypton.browser

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class DownloadsTest {

    private val bytes = ByteArray(200_000) { it.toByte() }

    private fun copy(download: Download) = ByteArrayOutputStream().also {
        DownloadCenter.copy(bytes.inputStream(), it, download)
    }

    @Test
    fun copiesWholeFile() {
        val download = Download("a", "b", bytes.size.toLong())
        assertArrayEquals(bytes, copy(download).toByteArray())
        assertEquals(bytes.size.toLong(), download.done)
        copy(Download("a", "b", -1))
    }

    @Test
    fun failsOnShortFile() {
        assertThrows(IllegalStateException::class.java) { copy(Download("a", "b", bytes.size + 1L)) }
    }

    @Test
    fun stopsWhenCancelled() {
        val download = Download("a", "b", -1).apply { cancelled = true }
        assertThrows(IllegalStateException::class.java) { copy(download) }
        assertEquals(0L, download.done)
    }

    @Test
    fun readsHeaders() {
        assertEquals("text/html", contentType(mapOf("content-type" to "text/html; charset=utf-8")))
        assertNull(contentType(mapOf("Content-Type" to "application/octet-stream")))
        assertEquals(5L, contentLength(mapOf("content-length" to "5")))
        assertEquals(-1L, contentLength(mapOf("Content-Length" to "5", "Content-Encoding" to "gzip")))
        assertEquals(-1L, contentLength(emptyMap()))
    }

    @Test
    fun savesAndReadsTheList() {
        val file = DownloadCenter.decode(DownloadCenter.encode(listOf(SavedDownload("a \"b\"", "content://x", "text/plain", 7))))
            .single()
        assertEquals(listOf("a \"b\"", "content://x", "text/plain", 7L), listOf(file.name, file.uri, file.mime, file.size))
        assertEquals(0, DownloadCenter.decode("broken").size)
        assertEquals(0, DownloadCenter.decode(null).size)
    }
}
