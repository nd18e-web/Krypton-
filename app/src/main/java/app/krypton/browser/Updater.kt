package app.krypton.browser

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

class Release(val code: Int, val apkUrl: String, val digest: String)

object Updater {

    fun newerRelease(context: Context): Release? =
        Net.get(context, "https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest") { body ->
            val json = JSONObject(body.string())
            val code = json.getString("tag_name").removePrefix("v").toInt()
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length())
                .map { assets.getJSONObject(it) }
                .first { it.getString("browser_download_url").endsWith(".apk") }
            Release(code, apk.getString("browser_download_url"), apk.optString("digest")).takeIf { code > BuildConfig.VERSION_CODE }
        }

    fun download(context: Context, release: Release): File {
        val file = File(context.cacheDir, "update.apk")
        try {
            Net.get(context, release.apkUrl) { body ->
                file.outputStream().use { body.byteStream().copyTo(it) }
            }
            if (release.digest.startsWith("sha256:")) {
                check(release.digest.removePrefix("sha256:").equals(sha256(file), true))
            }
            val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
            check(info?.packageName == context.packageName)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return file
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), digest).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (input.read(buffer) >= 0) Unit
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
