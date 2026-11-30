package ru.openchamber.remote.ocremote.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Проверка обновлений и загрузка APK из GitHub Releases. */
class UpdateChecker(private val repo: String) {

    data class Info(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val releaseUrl: String,
        val publishedAt: String,
    )

    suspend fun fetchLatest(): Info? = withContext(Dispatchers.IO) {
        val conn = (URL("https://api.github.com/repos/$repo/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OpenChamberNative-Android")
            connectTimeout = 15000
            readTimeout = 20000
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            val tag = obj.optString("tag_name").trim()
            if (tag.isEmpty()) return@withContext null
            val assets = obj.optJSONArray("assets")
            var apkUrl = ""
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url")
                        break
                    }
                }
            }
            Info(
                version = tag.trimStart('v', 'V'),
                notes = obj.optString("body"),
                apkUrl = apkUrl,
                releaseUrl = obj.optString("html_url"),
                publishedAt = obj.optString("published_at"),
            )
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    suspend fun download(url: String, dest: File, onProgress: (Int) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) return@withContext false
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "OpenChamberNative-Android")
                connectTimeout = 15000
                readTimeout = 60000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext false
                val total = conn.contentLengthLong
                dest.parentFile?.mkdirs()
                conn.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read: Int
                        var done = 0L
                        while (input.read(buf).also { read = it } > 0) {
                            out.write(buf, 0, read)
                            done += read
                            if (total > 0) onProgress(((done * 100) / total).toInt())
                        }
                    }
                }
                true
            } catch (t: Throwable) {
                false
            } finally {
                runCatching { conn.disconnect() }
            }
        }

    companion object {
        /** true, если [candidate] строго новее [current]. */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.trim().trimStart('v', 'V').split('.', '-', '+')
            val b = current.trim().trimStart('v', 'V').split('.', '-', '+')
            val n = maxOf(a.size, b.size)
            for (i in 0 until n) {
                val x = a.getOrNull(i)?.toIntOrNull() ?: 0
                val y = b.getOrNull(i)?.toIntOrNull() ?: 0
                if (x != y) return x > y
            }
            return false
        }
    }
}
