package app.krypton.browser

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

class Release(val code: Int, val apkUrl: String, val digest: String)

object Updater {

    private val DIGEST = Regex("sha256:[0-9a-fA-F]{64}")

    fun newerRelease(context: Context): Release? =
        Net.get(context, "https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest") { body ->
            parse(body.string(), BuildConfig.VERSION_CODE)
        }

    private val TAG = Regex("([1-9][0-9]{0,3})\\.([0-9]{1,2})\\.([0-9]{1,2})V")

    internal fun versionCode(tag: String): Int {
        val (major, minor, patch) = requireNotNull(TAG.matchEntire(tag)) { "Bad tag: $tag" }.destructured
        return major.toInt() * 10000 + minor.toInt() * 100 + patch.toInt()
    }

    internal fun parse(text: String, current: Int): Release? {
        val json = JSONObject(text)
        val code = versionCode(json.getString("tag_name"))
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .first { it.getString("browser_download_url").endsWith(".apk") }
        if (code <= current) return null
        val digest = apk.optString("digest")
        check(DIGEST.matches(digest)) { "No SHA-256 digest" }
        return Release(code, apk.getString("browser_download_url"), digest)
    }

    fun download(context: Context, release: Release): File {
        val file = File(context.cacheDir, "update.apk")
        try {
            Net.get(context, release.apkUrl) { body ->
                file.outputStream().use { body.byteStream().copyTo(it) }
            }
            verify(file, release.digest)
            val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
            check(info?.packageName == context.packageName)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return file
    }

    internal fun verify(file: File, digest: String) {
        check(digest.equals("sha256:${sha256(file)}", true)) { "SHA-256 mismatch" }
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
