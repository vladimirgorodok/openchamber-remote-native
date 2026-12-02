package ru.openchamber.remote.ocremote.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * HTTP-клиент API OpenChamber.
 *
 * OpenChamber проксирует REST API OpenCode под префиксом `/api`. Авторизация —
 * cookie веб-интерфейса `oc_ui_session_<порт>` (JWT), полученная при входе.
 *
 * Ответы OpenCode 2.x приходят в «конверте»: список и запись — `{ data: ... }`,
 * страница — `{ data, cursor }`. Разбор конверта выполняет вызывающий код.
 */
class OpenChamberApi(
    val baseUrl: String,
    cookie: String? = null,
    /** Директория проекта для заголовка `x-opencode-directory` (если известна). */
    private val directory: String? = null,
) {
    companion object {
        private const val USER_AGENT = "OpenChamberNative/0.3.9"
    }

    /** Cookie только в виде `name=value` — без атрибутов `Path`/`HttpOnly`. */
    private val cookiePair: String? = cookie
        ?.substringBefore(';')
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it.contains('=') }

    val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    data class HttpResult(val code: Int, val body: String?) {
        val isSuccessful: Boolean get() = code in 200..299
    }

    private fun baseRequest(url: String): Request.Builder {
        val rb = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        cookiePair?.let { rb.header("Cookie", it) }
        directory?.takeIf { it.isNotBlank() }?.let {
            rb.header("x-opencode-directory", it)
        }
        return rb
    }

    /** Полный ответ (код + тело) — нужен для диагностики ошибок. */
    suspend fun get(path: String): HttpResult = withContext(Dispatchers.IO) {
        try {
            val req = baseRequest("$baseUrl$path").get().build()
            client.newCall(req).execute().use { resp ->
                HttpResult(resp.code, resp.body?.string())
            }
        } catch (e: Exception) {
            HttpResult(0, e.message)
        }
    }

    /** Тело успешного ответа или null. */
    suspend fun getRaw(path: String): String? {
        val r = get(path)
        return if (r.isSuccessful) r.body else null
    }

    suspend fun post(path: String, bodyString: String): HttpResult = withContext(Dispatchers.IO) {
        try {
            val mediaType = "application/json".toMediaType()
            val body = okhttp3.RequestBody.create(mediaType, bodyString)
            val req = baseRequest("$baseUrl$path")
                .header("Content-Type", "application/json")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                HttpResult(resp.code, resp.body?.string())
            }
        } catch (e: Exception) {
            HttpResult(0, e.message)
        }
    }

    suspend fun postRaw(path: String, bodyString: String): String? {
        val r = post(path, bodyString)
        return if (r.isSuccessful) r.body else null
    }

    suspend fun deleteJson(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = baseRequest("$baseUrl$path").delete().build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (e: Exception) {
            false
        }
    }

    fun subscribeEvents(callback: (type: String, properties: String?) -> Unit, onClosed: () -> Unit) {
        try {
            client.newWebSocket(createSSERequest("$baseUrl/api/event"), object : WebSocketListener() {
                private var eventType: String = ""
                private var buffer: String = ""

                override fun onMessage(ws: WebSocket, text: String) {
                    for (line in text.split('\n')) {
                        when {
                            line.startsWith("event: ") -> eventType = line.substringAfter(' ').trim()
                            line.startsWith("data: ") -> buffer += line.substringAfter(' ').trim()
                            line.isBlank() -> {
                                if (buffer.isNotEmpty()) callback(eventType, buffer.trim())
                                buffer = ""
                                eventType = ""
                            }
                        }
                    }
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) = onClosed()
                override fun onClosed(ws: WebSocket, code: Int, reason: String) {}
            })
        } catch (e: Exception) {
        }
    }

    fun createSSERequest(url: String): Request {
        return baseRequest(url)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
    }
}
