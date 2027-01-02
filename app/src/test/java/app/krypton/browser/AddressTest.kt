package app.krypton.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {

    @Test
    fun keepsFullAddresses() {
        assertEquals("http://example.com/a b", addressFrom("http://example.com/a b"))
        assertEquals("HTTPS://Example.com", addressFrom("HTTPS://Example.com"))
    }

    @Test
    fun addsHttpsToHosts() {
        listOf(
            "example.com", "sub.example.co.uk/path?q=1#x", "example.com.", "localhost:8080",
            "192.168.0.1", "[::1]:80/x", "user@example.com/x", "zażółć.pl", "my_host.example.com"
        ).forEach { assertEquals("https://$it", addressFrom(it)) }
    }

    @Test
    fun treatsTheRestAsSearch() {
        listOf(
            "", "kot", "example", "how to cook", "example.com is down", "user@example.com",
            "3.14", "999.1.1.1", "a..com", "example.c", "javascript:alert(1)"
        ).forEach { assertNull(it, addressFrom(it)) }
    }

    @Test
    fun findsOriginInDialogTitle() {
        assertEquals("https://example.com", originIn("The page at https://example.com says:"))
        assertEquals("http://[::1]", originIn("The page at http://[::1]:8080 says:"))
        assertEquals("https://zażółć.pl", originIn("https://zażółć.pl："))
        assertEquals("https://bank.test.evil.example", originIn("The page at https://bank.test.evil.example says:"))
        assertNull(originIn("This page says:"))
        assertNull(originIn(null))
    }
}
