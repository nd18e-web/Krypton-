package app.krypton.browser

import android.content.Context
import org.json.JSONObject
import java.io.File

class Release(val code: Int, val apkUrl: String)

object Updater {

    fun newerRelease(context: Context): Release? =
        Net.get(context, "https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest") { body ->
            val json = JSONObject(body.string())
            val code = json.getString("tag_name").removePrefix("v").toInt()
            val assets = json.getJSONArray("assets")
            val url = (0 until assets.length())
                .map { assets.getJSONObject(it).getString("browser_download_url") }
                .first { it.endsWith(".apk") }
            Release(code, url).takeIf { code > BuildConfig.VERSION_CODE }
        }

    fun download(context: Context, release: Release): File =
        Net.get(context, release.apkUrl) { body ->
            File(context.cacheDir, "update.apk").also { file ->
                file.outputStream().use { body.byteStream().copyTo(it) }
            }
        }
}
