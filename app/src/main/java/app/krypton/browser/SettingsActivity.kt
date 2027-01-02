package app.krypton.browser

import android.app.role.RoleManager
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import java.io.File
import org.mozilla.geckoview.StorageController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope

class SettingsActivity : LocalizedActivity() {

    private lateinit var settings: Settings
    private lateinit var root: LinearLayout

    private val role = registerForActivityResult(StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) toast(R.string.default_thanks)
    }

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        uri ?: return@registerForActivityResult
        (application as KryptonApp).scope.launch(Dispatchers.IO) {
            val temp = File(filesDir, "wallpaper.tmp")
            runCatching {
                contentResolver.openInputStream(uri)!!.use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                temp.renameTo(File(filesDir, "wallpaper"))
            }.onFailure { temp.delete() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        val tabs: List<Pair<Int, (LinearLayout) -> Unit>> = listOf(
            R.string.tab_browser to ::browserPage,
            R.string.tab_privacy to ::privacyPage,
            R.string.tab_language to ::languagePage,
            R.string.tab_downloads to ::downloadsPage,
            R.string.tab_theme to ::themePage,
            R.string.tab_update to ::updatePage
        )
        val tab = tabs.getOrNull(intent.getIntExtra(TAB, -1))
        if (tab == null) {
            root.addView(heading("Krypton"))
            tabs.forEachIndexed { index, (title, _) ->
                row(getString(title)) {
                    startActivity(Intent(this, SettingsActivity::class.java).putExtra(TAB, index))
                }
            }
        } else {
            root.addView(heading("‹  ${getString(tab.first)}").apply { setOnClickListener { finish() } })
            tab.second(root)
            decorate()
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (!intent.hasExtra(TAB)) recreate()
    }

    private fun heading(title: String) = TextView(this).apply {
        text = title
        textSize = 26f
        setTextColor(Color.WHITE)
        setPadding(dp(8), dp(12), dp(8), dp(16))
    }

    private fun decorate() {
        for (index in 1 until root.childCount) {
            val child = root.getChildAt(index)
            if (child is Button) child.isAllCaps = false
            if (child is Button || child is RadioGroup) {
                child.setBackgroundResource(R.drawable.bg_card)
                child.setPadding(dp(16), dp(14), dp(16), dp(14))
                child.layoutParams = spaced()
            }
        }
    }

    private fun row(title: String, action: () -> Unit) {
        val line = LinearLayout(this).apply {
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setOnClickListener { action() }
        }
        val label = TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(Color.WHITE)
        }
        line.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(TextView(this).apply {
            text = "›"
            textSize = 20f
        })
        root.addView(line, spaced())
    }

    private fun option(page: LinearLayout, title: Int, value: Boolean, save: (Boolean) -> Unit) {
        page.addView(Switch(this).apply {
            setText(title)
            isChecked = value
            setOnCheckedChangeListener { _, checked -> save(checked) }
        })
    }

    private fun permission(page: LinearLayout, title: Int, value: Boolean, save: (Boolean) -> Unit) {
        page.addView(Switch(this).apply {
            setText(title)
            isChecked = value
            setOnCheckedChangeListener { _, checked ->
                save(checked)
                (application as KryptonApp).runtime.storageController
                    .clearData(StorageController.ClearFlags.PERMISSIONS)
            }
        })
    }

    private fun privacyPage(page: LinearLayout) {
        val app = application as KryptonApp
        restartSwitch(page, R.string.tor, settings.tor) {
            settings.tor = it
            TabStore(this).clear()
        }
        page.label(R.string.tor_note)
        restartSwitch(page, R.string.block_webrtc, settings.blockWebRtc) { settings.blockWebRtc = it }
        page.label(R.string.dns)
        val providers = DnsProvider.entries.map {
            it to it.title.ifEmpty { getString(R.string.dns_system) }
        }
        page.choices(providers, settings.dns) {
            settings.dns = it
            app.applyDns()
        }
        page.addView(Switch(this).apply {
            setText(R.string.lock_app)
            isChecked = settings.lock
            setOnCheckedChangeListener { button, checked ->
                val secure = getSystemService(KeyguardManager::class.java).isDeviceSecure
                if (checked && !secure) {
                    toast(R.string.lock_unavailable)
                    button.isChecked = false
                } else {
                    AppLock.unlocked = true
                    settings.lock = checked
                    applySecure()
                }
            }
        })
        option(page, R.string.phishing, settings.phishing) {
            settings.phishing = it
            val context = applicationContext
            if (it) app.scope.launch(Dispatchers.IO) { Phishing.refresh(context) }
        }
        page.label(R.string.phishing_note)
        option(page, R.string.auto_update, settings.autoUpdate) { settings.autoUpdate = it }
    }

    private fun restartSwitch(page: LinearLayout, title: Int, value: Boolean, save: (Boolean) -> Unit) {
        page.addView(Switch(this).apply {
            setText(title)
            isChecked = value
            setOnCheckedChangeListener { button, checked ->
                if (checked == value) return@setOnCheckedChangeListener
                val missing = title == R.string.tor && checked &&
                    packageManager.getLaunchIntentForPackage(Orbot.PACKAGE) == null
                if (missing) {
                    toast(R.string.orbot_missing)
                    button.isChecked = value
                    return@setOnCheckedChangeListener
                }
                AlertDialog.Builder(this@SettingsActivity)
                    .setMessage(R.string.restart_needed)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        save(checked)
                        restart()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .setOnDismissListener { button.isChecked = value }
                    .show()
                    .also(this@SettingsActivity::guard)
            }
        })
    }

    private fun restart() {
        startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }

    private fun languagePage(page: LinearLayout) {
        val languages = listOf("" to getString(R.string.system_language), "en" to "English", "pl" to "Polski",
            "de" to "Deutsch", "es" to "Español", "fr" to "Français",
            "it" to "Italiano", "pt" to "Português", "ru" to "Русский", "uk" to "Українська", "ja" to "日本語")
        page.choices(languages, settings.language) {
            settings.language = it
            recreate()
        }
    }

    private fun downloadsPage(page: LinearLayout) {
        page.addView(Switch(this).apply {
            setText(R.string.allow_downloads)
            isChecked = settings.downloads
            setOnCheckedChangeListener { _, checked -> settings.downloads = checked }
        })
        page.button(R.string.download_manager) {
            startActivity(
                Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.MODE, LibraryActivity.DOWNLOADS)
            )
        }
    }

    private fun themePage(page: LinearLayout) {
        val colors = listOf(
            0xFF121212.toInt() to R.string.color_dark, 0xFF000000.toInt() to R.string.color_black,
            0xFF14182B.toInt() to R.string.color_navy, 0xFF10261C.toInt() to R.string.color_green
        )
        page.choices(colors.map { it.first to getString(it.second) }, settings.homeColor) { settings.homeColor = it }
        page.button(R.string.pick_wallpaper) {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        page.button(R.string.remove_wallpaper) { File(filesDir, "wallpaper").delete() }
    }

    private fun browserPage(page: LinearLayout) {
        val engines = listOf(SearchEngine.BRAVE to "Brave Search", SearchEngine.DUCKDUCKGO to "DuckDuckGo")
        page.choices(engines, settings.searchEngine) { settings.searchEngine = it }
        page.button(R.string.ublock_settings) {
            val url = (application as KryptonApp).ublock?.metaData?.optionsPageUrl ?: return@button
            startActivity(Intent(this, ExtensionActivity::class.java).setData(Uri.parse(url)))
        }
        page.button(R.string.set_default) { setDefault() }
        option(page, R.string.restore_tabs, settings.restoreTabs) {
            settings.restoreTabs = it
            if (!it) TabStore(this).clear()
        }
        option(page, R.string.save_history, settings.history) {
            settings.history = it
            if (!it) EntryList.history(this).clear()
        }
        permission(page, R.string.allow_camera, settings.camera) { settings.camera = it }
        permission(page, R.string.allow_microphone, settings.microphone) { settings.microphone = it }
        permission(page, R.string.allow_location, settings.location) { settings.location = it }
        page.label(R.string.permissions_blocked)
        page.label(R.string.cookie_exceptions)
        val data = BrowsingData(this, (application as KryptonApp).runtime.storageController)
        val input = EditText(this).apply {
            hint = "example.com"
            isSingleLine = true
        }
        page.addView(input)
        page.button(R.string.add) {
            val domain = data.domainOf("https://" + input.text.toString().trim().substringAfter("://")) ?: return@button
            if (!data.isTrusted(domain)) data.toggleTrusted(domain)
            recreate()
        }
        data.trusted().forEach { domain ->
            page.addView(Button(this).apply {
                text = "$domain  ✕"
                isAllCaps = false
                setOnClickListener {
                    data.toggleTrusted(domain)
                    page.removeView(this)
                }
            })
        }
    }

    private fun updatePage(page: LinearLayout) {
        val spinner = ProgressBar(this).apply { visibility = View.GONE }
        val status = TextView(this)
        val action = Button(this).apply { setText(R.string.check_updates) }
        var release: Release? = null
        var downloaded: File? = null

        fun <T> run(message: Int, work: () -> T, done: (T) -> Unit) {
            action.isEnabled = false
            spinner.visibility = View.VISIBLE
            status.setText(message)
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching(work) }
                action.isEnabled = true
                spinner.visibility = View.GONE
                result.onSuccess(done).onFailure { status.setText(R.string.update_failed) }
            }
        }

        action.setOnClickListener {
            val found = release
            val apk = downloaded?.takeIf { it.exists() }
            if (apk != null) {
                install(apk)
            } else if (found == null) {
                run(R.string.checking, { Updater.newerRelease(applicationContext) }) {
                    release = it
                    status.setText(if (it == null) R.string.up_to_date else R.string.update_available)
                    if (it != null) action.setText(R.string.update)
                }
            } else {
                run(R.string.downloading, { Updater.download(applicationContext, found) }) {
                    status.setText(R.string.update_available)
                    downloaded = it
                    install(it)
                }
            }
        }
        listOf(spinner, status, action).forEach { page.addView(it) }
        page.label(R.string.about)
    }

    private fun install(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            startActivity(
                Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    private fun setDefault() {
        if (Build.VERSION.SDK_INT < 29) {
            startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            return
        }
        val manager = getSystemService(RoleManager::class.java)
        if (manager.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            toast(R.string.default_thanks)
        } else {
            role.launch(manager.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
        }
    }

    private fun LinearLayout.button(title: Int, action: () -> Unit) =
        addView(Button(context).apply {
            setText(title)
            isAllCaps = false
            setBackgroundResource(R.drawable.bg_card)
            setOnClickListener { action() }
        }, spaced())

    private fun LinearLayout.label(value: Int) = addView(TextView(context).apply {
        setText(value)
        setPadding(0, 24, 0, 8)
    })

    private fun <T> LinearLayout.choices(items: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
        val group = RadioGroup(context)
        items.forEach { (value, title) ->
            val option = RadioButton(context).apply {
                id = View.generateViewId()
                text = title
            }
            group.addView(option)
            if (value == selected) group.check(option.id)
            option.setOnClickListener { onSelect(value) }
        }
        addView(group)
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        const val TAB = "tab"
        const val UPDATE_TAB = 5
    }
}
