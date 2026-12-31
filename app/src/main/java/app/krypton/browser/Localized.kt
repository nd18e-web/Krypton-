package app.krypton.browser

import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import java.util.Locale

fun Context.localized(): Context {
    val tag = Settings(this).language
    val config = Configuration(resources.configuration)
    config.setLocale(
        if (tag.isEmpty()) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
    )
    return createConfigurationContext(config)
}

object AppLock {
    private const val GRACE = 10_000L

    var unlocked = false
    var prompting = false
    private var visible = 0
    private var leftAt = 0L

    fun started() {
        val away = SystemClock.elapsedRealtime() - leftAt
        if (visible++ == 0 && !prompting && away > GRACE) unlocked = false
    }

    fun stopped() {
        if (--visible == 0) leftAt = SystemClock.elapsedRealtime()
    }
}

open class LocalizedActivity : ComponentActivity() {

    private val credential = registerForActivityResult(StartActivityForResult()) {
        finishUnlock(it.resultCode == RESULT_OK)
    }

    private var cancellation: CancellationSignal? = null
    private var authenticating = false
    private val dialogs = mutableListOf<Dialog>()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())

    override fun onStart() {
        super.onStart()
        AppLock.started()
    }

    override fun onResume() {
        super.onResume()
        applySecure()
        val locked = Settings(this).lock && !AppLock.unlocked
        setContentVisible(!locked)
        if (locked && !AppLock.prompting) authenticate()
    }

    override fun onStop() {
        AppLock.stopped()
        if (Settings(this).lock) setContentVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        if (authenticating) {
            authenticating = false
            AppLock.prompting = false
            cancellation?.cancel()
        }
        super.onDestroy()
    }

    protected open fun secure() = Settings(this).lock

    protected open fun onUnlocked() {}

    fun applySecure() {
        if (secure()) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun guard(dialog: Dialog) {
        dialogs.removeAll { !it.isShowing }
        dialogs.add(dialog)
        if (secure()) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Settings(this).lock && !AppLock.unlocked) dialog.hide()
    }

    private fun setContentVisible(visible: Boolean) {
        findViewById<View?>(android.R.id.content)?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        dialogs.removeAll { !it.isShowing }
        dialogs.forEach { if (visible) it.show() else it.hide() }
    }

    private fun authenticate() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) {
            finishUnlock(true)
            return
        }
        AppLock.prompting = true
        authenticating = true
        if (Build.VERSION.SDK_INT >= 29) {
            val builder = BiometricPrompt.Builder(this).setTitle("Krypton")
            if (Build.VERSION.SDK_INT >= 30) {
                builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            } else {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            }
            builder.build().authenticate(
                CancellationSignal().also { cancellation = it },
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                        finishUnlock(true)

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) =
                        finishUnlock(false)
                }
            )
        } else {
            @Suppress("DEPRECATION")
            val intent = keyguard.createConfirmDeviceCredentialIntent("Krypton", null)
            if (intent == null) finishUnlock(true) else credential.launch(intent)
        }
    }

    private fun finishUnlock(success: Boolean) {
        if (isDestroyed) return
        authenticating = false
        AppLock.prompting = false
        AppLock.unlocked = success
        if (success) {
            setContentVisible(true)
            onUnlocked()
        } else {
            moveTaskToBack(true)
        }
    }
}
