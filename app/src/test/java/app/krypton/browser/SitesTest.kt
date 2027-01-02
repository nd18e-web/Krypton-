package app.krypton.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class SitesTest {

    private val prefs = Preferences()
    private val sites = Sites(prefs)

    @Test
    fun clearsEverythingButTrustedSites() {
        listOf("a.test", "b.test", "bank.test", "a.test").forEach(sites::visit)
        sites.toggleTrusted("bank.test")
        val cleared = sites.startClear()
        assertEquals(setOf("a.test", "b.test"), cleared)
        sites.finishClear(cleared)
        assertEquals(emptySet<String>(), sites.startClear())
        sites.toggleTrusted("bank.test")
        assertEquals(setOf("bank.test"), sites.startClear())
    }

    @Test
    fun retriesSitesWhenClearingDidNotFinish() {
        sites.visit("a.test")
        sites.startClear()
        sites.visit("b.test")
        assertEquals(setOf("a.test", "b.test"), Sites(prefs).startClear())
    }

    @Test
    fun keepsSiteVisitedWhileClearing() {
        sites.visit("a.test")
        val cleared = sites.startClear()
        sites.visit("b.test")
        sites.finishClear(cleared)
        assertEquals(setOf("b.test"), sites.startClear())
    }
}
