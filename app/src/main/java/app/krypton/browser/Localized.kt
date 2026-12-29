package app.krypton.browser

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.ComponentActivity
import java.util.Locale

fun Context.localized(): Context {
    val tag = Settings(this).language
    val config = Configuration(resources.configuration)
    config.setLocale(
        if (tag.isEmpty()) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
    )
    return createConfigurationContext(config)
}

open class LocalizedActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())
}
