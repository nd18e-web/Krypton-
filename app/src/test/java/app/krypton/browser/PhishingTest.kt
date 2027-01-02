package app.krypton.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class PhishingTest {

    @Before
    fun load() {
        val file = File.createTempFile("phishing", ".txt").apply { deleteOnExit() }
        file.writeText("# comment.example\n! other.example\n\n  Evil.example  \nlogin.bank.test\n")
        Phishing.use(file)
    }

    @Test
    fun blocksListedHostsAndSubdomains() {
        assertTrue(Phishing.blocks("https://evil.example/path"))
        assertTrue(Phishing.blocks("http://a.b.EVIL.example"))
        assertTrue(Phishing.blocks("https://evil.example./"))
        assertTrue(Phishing.blocks("https://user@login.bank.test:8443"))
    }

    @Test
    fun readsListLargerThanInitialBuffer() {
        val file = File.createTempFile("phishing", ".txt").apply { deleteOnExit() }
        file.writeText((1..3000).joinToString("\n") { "host$it.example" })
        Phishing.use(file)
        listOf(1, 1024, 1025, 3000).forEach { assertTrue(Phishing.blocks("https://host$it.example")) }
        assertFalse(Phishing.blocks("https://host3001.example"))
    }

    @Test
    fun allowsOtherHosts() {
        assertFalse(Phishing.blocks("https://bank.test"))
        assertFalse(Phishing.blocks("https://notevil.example"))
        assertFalse(Phishing.blocks("https://evil.example.com"))
        assertFalse(Phishing.blocks("https://comment.example"))
        assertFalse(Phishing.blocks("https://other.example"))
        assertFalse(Phishing.blocks("https://safe.test/?u=evil.example"))
        assertFalse(Phishing.blocks("data:text/plain,evil.example"))
        assertFalse(Phishing.blocks("not a url"))
    }
}
