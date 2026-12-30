package app.krypton.browser

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

object Phishing {
    private const val SOURCE = "https://malware-filter.gitlab.io/phishing-filter/phishing-filter-domains.txt"
    private const val MAX_AGE = 24 * 60 * 60 * 1000L

    @Volatile
    private var hosts = LongArray(0)

    @Synchronized
    fun load(context: Context) {
        val file = File(context.filesDir, "phishing.txt")
        if (hosts.isEmpty() && file.exists()) hosts = runCatching { parse(file) }.getOrDefault(hosts)
    }

    @Synchronized
    fun refresh(context: Context) {
        val file = File(context.filesDir, "phishing.txt")
        load(context)
        if (hosts.isNotEmpty() && System.currentTimeMillis() - file.lastModified() < MAX_AGE) return
        val temp = File(context.filesDir, "phishing.tmp")
        runCatching {
            Net.get(context, SOURCE) { body ->
                temp.outputStream().use { body.byteStream().copyTo(it) }
            }
            val fresh = parse(temp)
            check(fresh.size > 100)
            temp.renameTo(file)
            hosts = fresh
        }
        temp.delete()
    }

    fun blocks(url: String): Boolean {
        var host = url.toHttpUrlOrNull()?.host?.removeSuffix(".") ?: return false
        val list = hosts
        while ('.' in host) {
            if (list.binarySearch(hash(host)) >= 0) return true
            host = host.substringAfter('.')
        }
        return false
    }

    private fun parse(file: File): LongArray {
        val result = file.useLines { lines ->
            lines.map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && it[0] != '#' && it[0] != '!' }
                .map(::hash)
                .toList()
                .toLongArray()
        }
        result.sort()
        return result
    }

    private fun hash(text: String) =
        text.fold(-3750763034362895579L) { value, char -> (value xor char.code.toLong()) * 1099511628211L }
}
