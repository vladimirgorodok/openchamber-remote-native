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

class OpenChamberApi(
    val baseUrl: String,
    private val cookie: String? = null,
) {
    companion object {
        private const val USER_AGENT = "OpenChamberNative/0.2.0"
    }

    val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun baseRequest(url: String): Request.Builder {
        val rb = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        if (cookie != null) {
            rb.header("Cookie", cookie)
        }
        return rb
    }

    suspend fun getRaw(path: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val req = baseRequest("$baseUrl$path").get().build()
                val resp = client.newCall(req).execute()
                val bodyStr = resp.body?.string()
                resp.close()
                if (resp.isSuccessful && bodyStr != null) {
                    bodyStr
                } else {
                    null
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    suspend fun postRaw(path: String, bodyString: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val mediaType = "application/json".toMediaType()
                val body = okhttp3.RequestBody.create(mediaType, bodyString)
                val req = baseRequest("$baseUrl$path")
                    .header("Content-Type", "application/json")
                    .post(body)
                    .build()
                val resp = client.newCall(req).execute()
                val responseBodyStr = resp.body?.string()
                resp.close()
                if (resp.isSuccessful && responseBodyStr != null) {
                    responseBodyStr
                } else {
                    null
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    suspend fun deleteJson(path: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val req = baseRequest("$baseUrl$path").delete().build()
                client.newCall(req).execute().use { it.isSuccessful }
            } catch (e: Exception) {
                false
            }
        }
    }

    fun subscribeEvents(callback: (type: String, properties: String?) -> Unit, onClosed: () -> Unit) {
        try {
            val request = baseRequest("$baseUrl/api/event")
                .header("Accept", "text/event-stream")
                .build()
            client.newWebSocket(request, object : WebSocketListener() {
                private var eventType: String = ""
                private var buffer: String = ""

                override fun onMessage(ws: WebSocket, text: String) {
                    val lines = text.split('\n')
                    for (line in lines) {
                        if (line.startsWith("event: ")) {
                            eventType = line.substringAfter(' ').trim()
                        } else if (line.startsWith("data: ")) {
                            buffer += line.substringAfter(' ').trim()
                        } else if (line.isBlank()) {
                            if (buffer.isNotEmpty()) {
                                callback(eventType, buffer.trim())
                            }
                            buffer = ""
                            eventType = ""
                        }
                    }
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    onClosed()
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                }
            })
        } catch (e: Exception) {
        }
    }

    fun createSSERequest(url: String): Request {
        return baseRequest(url)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .header("Host", url.substringAfter("://").substringBefore('/'))
            .get()
            .build()
    }
}
