package app.krypton.browser

import android.os.SystemClock
import org.mozilla.geckoview.GeckoSession

internal fun MainActivity.register(tab: Tab) {
    configure(tab.session)
    tabs.add(tab)
}

internal fun MainActivity.newTab(isPrivate: Boolean = false, parent: Tab? = null) =
    Tab(isPrivate, parent).also(::register)

internal fun MainActivity.tabOf(session: GeckoSession) = tabs.firstOrNull { it.session === session }

internal fun MainActivity.configure(session: GeckoSession) {
    session.permissionDelegate = permissions
    session.promptDelegate = prompts
    session.navigationDelegate = navigation
    session.progressDelegate = progress
    session.contentDelegate = content
}

internal fun MainActivity.select(tab: Tab, openSession: Boolean) {
    findBar.close()
    switcher.hide()
    hideKeyboard()
    current = tab
    homeAddress.setText("")
    if (attached !== tab) detach()
    if (!tab.home) {
        attach(tab, openSession)
        if (tab.pending && ready) {
            tab.pending = false
            val saved = tab.state
            if (saved != null) tab.session.restoreState(saved) else tab.session.loadUri(tab.url)
        } else if (tab.pending) {
            startUp()
        }
    }
    render()
    persist()
}

internal fun MainActivity.attach(tab: Tab, openSession: Boolean = true) {
    if (attached === tab) return
    detach()
    if (openSession && !tab.session.isOpen) tab.session.open(runtime)
    gecko.setSession(tab.session)
    runtime.webExtensionController.setTabActive(tab.session, true)
    tabs.forEach { if (it.session.isOpen) it.session.setActive(it === tab || it === tab.parent) }
    attached = tab
    tab.used = SystemClock.elapsedRealtime()
    trim(MainActivity.LIVE_TABS)
}

internal fun MainActivity.trim(keep: Int) {
    val busy = setOfNotNull(current, current.parent?.takeIf { it in tabs })
    tabs.filter { tab ->
        tab.session.isOpen && tab !in busy && tab.state != null &&
            tab.parent.let { it == null || it !in tabs } && tabs.none { it.parent === tab }
    }
        .sortedByDescending { it.used }
        .drop(maxOf(0, keep - busy.size))
        .forEach {
            it.unload()
            configure(it.session)
        }
}

internal fun MainActivity.detach() {
    val tab = attached ?: return
    if (fullScreen) tab.session.exitFullScreen()
    setFullScreen(false)
    tab.used = SystemClock.elapsedRealtime()
    gecko.releaseSession()
    runtime.webExtensionController.setTabActive(tab.session, false)
    if (current.parent !== tab && tab.session.isOpen) tab.session.setActive(false)
    attached = null
}

internal fun MainActivity.persist() {
    if (!wiping && Settings(this).restoreTabs) store.save(tabs, current)
}

internal fun MainActivity.showTabs() {
    findBar.close()
    hideKeyboard()
    switcher.show(tabs, current, closed.isNotEmpty())
    back.isEnabled = true
}

internal fun MainActivity.closeTab(tab: Tab) {
    val showing = switcher.visible
    remove(tab, true)
    tab.session.close()
    if (showing) showTabs()
}

internal fun MainActivity.reopenTab() {
    val entry = closed.removeFirstOrNull() ?: return
    val tab = if (current.home && !current.isPrivate) current else newTab()
    tab.url = entry.url
    tab.title = entry.title
    tab.home = false
    tab.pending = true
    select(tab)
}

internal fun MainActivity.closeAllTabs() {
    tabs.toList().forEach {
        remember(it)
        if (attached === it) detach()
        tabs.remove(it)
        it.session.close()
    }
    select(newTab())
}

internal fun MainActivity.openLink(link: String, isPrivate: Boolean, parent: Tab) {
    val tab = newTab(isPrivate, parent)
    tab.url = link
    tab.home = false
    tab.pending = true
    select(tab)
}

internal fun MainActivity.clearNow() {
    findBar.close()
    detach()
    tabs.forEach { it.session.close() }
    tabs.clear()
    closed.clear()
    allowedHosts.clear()
    store.clear()
    EntryList.history(this).clear()
    DownloadCenter.clear(this)
    DownloadCenter.unlist()
    current = newTab()
    select(current)
    data.clear().accept({ notify(R.string.cleared) }, { notify(R.string.clear_failed) })
}

internal fun MainActivity.remember(tab: Tab) {
    if (tab.isPrivate || !tab.url.startsWith("http")) return
    closed.addFirst(Entry(tab.title, tab.url))
    while (closed.size > 10) closed.removeLast()
}

internal fun MainActivity.remove(tab: Tab, keep: Boolean) {
    val index = tabs.indexOf(tab)
    if (index < 0) return
    if (keep) remember(tab)
    val wasCurrent = tab === current
    if (attached === tab) detach()
    tabs.removeAt(index)
    tabs.forEach { if (it.parent === tab) it.parent = null }
    if (tabs.isEmpty()) newTab()
    if (wasCurrent) {
        select(tab.parent?.takeIf { it in tabs } ?: tabs[index.coerceAtMost(tabs.lastIndex)])
    } else {
        render()
        persist()
    }
}

internal fun MainActivity.restore(dead: GeckoSession, keepState: Boolean) {
    val tab = tabOf(dead) ?: return
    if (attached === tab) {
        setFullScreen(false)
        gecko.releaseSession()
        attached = null
    }
    tab.revive(keepState)
    configure(tab.session)
    if (tab !== current) return
    val now = SystemClock.elapsedRealtime()
    val repeated = !keepState && tab.crashed > 0 && now - tab.crashed < MainActivity.CRASH_WINDOW
    if (!keepState) tab.crashed = now
    if (repeated) {
        findBar.close()
        notify(R.string.error_load)
        render()
        persist()
    } else {
        select(tab)
    }
}
