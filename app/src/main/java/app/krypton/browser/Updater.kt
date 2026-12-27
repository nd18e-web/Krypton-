package app.krypton.browser

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import org.json.JSONObject
import java.io.File

class Release(val code: Int, val apkUrl: String)

object Updater {

    private val client by lazy {
        val base = OkHttpClient()
        val dns = DnsOverHttps.Builder()
            .client(base)
            .url("https://dns.quad9.net/dns-query".toHttpUrl())
            .build()
        base.newBuilder().dns(dns).build()
    }

    fun newerRelease(): Release? =
        get("https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest") { body ->
            val json = JSONObject(body.string())
            val code = json.getString("tag_name").removePrefix("v").toInt()
            val assets = json.getJSONArray("assets")
            val url = (0 until assets.length())
                .map { assets.getJSONObject(it).getString("browser_download_url") }
                .first { it.endsWith(".apk") }
            Release(code, url).takeIf { code > BuildConfig.VERSION_CODE }
        }

    fun download(context: Context, release: Release): File =
        get(release.apkUrl) { body ->
            File(context.cacheDir, "update.apk").also { file ->
                file.outputStream().use { body.byteStream().copyTo(it) }
            }
        }

    private fun <T> get(url: String, read: (okhttp3.ResponseBody) -> T): T =
        client.newCall(Request.Builder().url(url).build()).execute().use {
            check(it.isSuccessful) { "HTTP ${it.code}" }
            read(it.body!!)
        }
}
