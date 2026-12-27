package app.krypton.browser

import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.provider.Settings as SystemSettings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import kotlin.concurrent.thread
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

class SettingsActivity : LocalizedActivity() {

    private lateinit var settings: Settings
    private lateinit var root: LinearLayout

    private val role = registerForActivityResult(StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) toast(R.string.default_thanks)
    }

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)!!.use { input ->
                File(filesDir, "wallpaper").outputStream().use { input.copyTo(it) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        val tabs: List<Pair<Int, (LinearLayout) -> Unit>> = listOf(
            R.string.tab_browser to ::browserPage,
            R.string.tab_language to ::languagePage,
            R.string.tab_downloads to ::downloadsPage,
            R.string.tab_theme to ::themePage,
            R.string.tab_update to ::updatePage
        )
        val tab = tabs.getOrNull(intent.getIntExtra(TAB, -1))
        if (tab == null) {
            tabs.forEachIndexed { index, (title, _) ->
                row("${getString(title)}  ›") {
                    startActivity(Intent(this, SettingsActivity::class.java).putExtra(TAB, index))
                }
            }
        } else {
            row("‹  ${getString(tab.first)}") { finish() }
            tab.second(root)
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (!intent.hasExtra(TAB)) recreate()
    }

    private fun row(title: String, action: () -> Unit) {
        root.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = title
            textSize = 18f
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener { action() }
        })
    }

    private fun permission(page: LinearLayout, title: Int, value: Boolean, save: (Boolean) -> Unit) {
        page.addView(Switch(this).apply {
            setText(title)
            isChecked = value
            setOnCheckedChangeListener { _, checked ->
                save(checked)
                if (!checked) {
                    (application as KryptonApp).runtime.storageController
                        .clearData(StorageController.ClearFlags.PERMISSIONS)
                }
            }
        })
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

        fun <T> run(message: Int, work: () -> T, done: (T) -> Unit) {
            action.isEnabled = false
            spinner.visibility = View.VISIBLE
            status.setText(message)
            thread {
                val result = runCatching(work)
                runOnUiThread {
                    action.isEnabled = true
                    spinner.visibility = View.GONE
                    result.onSuccess(done).onFailure { status.setText(R.string.update_failed) }
                }
            }
        }

        action.setOnClickListener {
            val found = release
            if (found == null) {
                run(R.string.checking, { Updater.newerRelease() }) {
                    release = it
                    status.setText(if (it == null) R.string.up_to_date else R.string.update_available)
                    if (it != null) action.setText(R.string.update)
                }
            } else {
                run(R.string.downloading, { Updater.download(applicationContext, found) }) {
                    status.setText(R.string.update_available)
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
            setOnClickListener { action() }
        })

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

    private companion object {
        const val TAB = "tab"
    }
}
