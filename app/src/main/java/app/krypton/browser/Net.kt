package app.krypton.browser

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

object Orbot {
    const val PACKAGE = "org.torproject.android"
    const val HOST = "127.0.0.1"
    const val PORT = 9050

    fun running() = runCatching {
        Socket().use { it.connect(InetSocketAddress(HOST, PORT), 500) }
    }.isSuccess
}

object Net {
    private val shared by lazy { OkHttpClient() }

    fun <T> get(context: Context, url: String, read: (ResponseBody) -> T): T =
        client(context).newCall(Request.Builder().url(url).build()).execute().use {
            check(it.isSuccessful) { "HTTP ${it.code}" }
            read(it.body)
        }

    private fun client(context: Context): OkHttpClient {
        val settings = Settings(context)
        val builder = shared.newBuilder()
        if (settings.tor) {
            val address = InetSocketAddress(Orbot.HOST, Orbot.PORT)
            return builder.proxy(Proxy(Proxy.Type.SOCKS, address)).build()
        }
        val url = settings.dns.url ?: return builder.build()
        val dns = DnsOverHttps.Builder().client(shared).url(url.toHttpUrl()).build()
        return builder.dns(dns).build()
    }
}
