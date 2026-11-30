package ru.openchamber.remote.ocremote.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import ru.openchamber.remote.ocremote.data.api.OpenChamberApi

/** Модель сессии. */
data class SessionModel(
    val id: String,
    val name: String,
    val directory: String = "",
    val archived: Boolean = false,
    val updatedAt: Long = 0,
)

fun listOfSessionsFromRaw(raw: String): List<SessionModel> {
    return try {
        val ja = JSONArray(raw)
        val list = mutableListOf<SessionModel>()
        for (i in 0 until ja.length()) {
            val obj = ja.optJSONObject(i) ?: continue
            list.add(SessionModel(
                id = obj.optString("id", ""),
                name = if (obj.has("title")) obj.optString("title", "New Chat") else obj.optString("name", "New Chat"),
                directory = obj.optString("directory", ""),
                archived = obj.optBoolean("archived", false),
                updatedAt = if (obj.has("updatedAt")) obj.optLong("updatedAt") else obj.optLong("updated_at", 0L),
            ))
        }
        list.filterNot { it.archived }
    } catch (e: JSONException) {
        emptyList()
    }
}

fun listOfMessagesFromRaw(raw: String): List<ChatMessage> {
    return try {
        val ja = JSONArray(raw)
        val list = mutableListOf<ChatMessage>()
        for (i in 0 until ja.length()) {
            val obj = ja.optJSONObject(i) ?: continue
            list.add(ChatMessage(
                id = if (obj.has("message_id")) obj.optString("message_id") else obj.optString("id", ""),
                role = if (obj.has("author")) obj.optString("author", "assistant") else obj.optString("role", "assistant"),
                content = if (obj.has("text")) obj.optString("text") else obj.optString("content", ""),
                timestamp = if (obj.has("created_at")) obj.optLong("created_at") else obj.optLong("timestamp", 0L),
                reasoning = takeIfEmpty(obj.optString("reasoning")).takeIf { it != null },
                toolCalls = parseToolCalls(obj),
            ))
        }
        list
    } catch (e: JSONException) {
        emptyList()
    }
}

private fun takeIfEmpty(s: String): String? = if (s.isEmpty()) null else s

private fun parseToolCalls(obj: JSONObject): List<ToolCall> {
    val list = mutableListOf<ToolCall>()
    val tcArr = obj.optJSONArray("tool_calls") ?: return list
    for (i in 0 until tcArr.length()) {
        val tc = tcArr.optJSONObject(i) ?: continue
        val funcName = tc.optJSONObject("function")?.optString("name") ?: tc.optString("tool_name")
        val funcInput = tc.optJSONObject("function")?.optString("arguments") ?: tc.optString("input")
        if (funcName != null) {
            list.add(ToolCall(funcName, funcInput))
        }
    }
    return list
}

/** Сообщение чата. */
data class ChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val timestamp: Long = 0,
    val reasoning: String? = null,
    val toolCalls: List<ToolCall> = emptyList(),
)

data class ToolCall(val name: String, val input: String?)

/** ViewModel нативного чата. */
class ChatViewModel(app: Application, private val serverUrl: String = "", private val sessionCookie: String = "") :
    AndroidViewModel(app) {

    private val api: OpenChamberApi? = if (serverUrl.isNotEmpty()) {
        OpenChamberApi(serverUrl, if (sessionCookie.isNotEmpty()) sessionCookie else null)
    } else {
        null
    }

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _sessionId = MutableStateFlow<String?>(null)
    val sessionId: StateFlow<String?> = _sessionId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _isLoadingHistory = MutableStateFlow(false)
    val isLoadingHistory: StateFlow<Boolean> = _isLoadingHistory.asStateFlow()

    private val _sessionsList = MutableStateFlow<List<SessionModel>>(emptyList())
    val sessionsList: StateFlow<List<SessionModel>> = _sessionsList.asStateFlow()

    init {
        loadSessionsList()
    }

    fun setError(msg: String?) {
        _error.value = msg
    }

    fun loadSessionsList() {
        viewModelScope.launch {
            val a = api ?: return@launch
            try {
                val raw = a.getRaw("/api/session")
                if (raw != null) {
                    _sessionsList.value = listOfSessionsFromRaw(raw)
                }
            } catch (e: Exception) {
            }
        }
    }

    fun selectSession(id: String) {
        _sessionId.value = id
        _messages.value = emptyList()
        loadHistory(id)
        startEventStream(id)
    }

    private fun loadHistory(sessionId: String) {
        viewModelScope.launch {
            _isLoadingHistory.value = true
            try {
                val a = api ?: return@launch
                var raw = a.getRaw("/api/session/$sessionId/history")
                if (raw == null) raw = a.getRaw("/api/session/$sessionId/messages")
                if (raw == null) raw = a.getRaw("/api/sessions/$sessionId")
                if (raw != null) {
                    _messages.value = listOfMessagesFromRaw(raw)
                }
            } catch (e: Exception) {
            }
            _isLoadingHistory.value = false
        }
    }

    fun sendPrompt(content: String, systemPrompt: String? = null) {
        val id = _sessionId.value ?: return
        viewModelScope.launch {
            val a = api ?: return@launch
            try {
                val safe = content.replace("\"", "\\\"").replace("\n", "\\n")
                val baseBody = """{"prompt":"$safe","stream":true}"""
                val body = if (systemPrompt != null) {
                    val spSafe = systemPrompt.replace("\"", "\\\"").replace("\n", "\\n")
                    baseBody + ""","system_prompt":"$spSafe""""
                } else {
                    baseBody
                }
                a.postRaw("/api/session/$id/prompt", body)
            } catch (e: Exception) {
                _error.value = "Ошибка: ${e.message}"
            }
        }
    }

    private var eventSource: okhttp3.WebSocket? = null

    private fun startEventStream(sessionId: String) {
        var closed: okhttp3.WebSocket? = null
        synchronized(this) {
            if (eventSource != null) {
                closed = eventSource
                eventSource = null
            }
        }
        if (closed != null) {
            closed.close(1000, "new session")
        }
        val a = api ?: return
        try {
            val url = "$serverUrl/api/event?session=$sessionId"
            val ws = a.client.newWebSocket(a.createSSERequest(url), object : okhttp3.WebSocketListener() {
                private var currentType: String = ""
                private var buffer: String = ""

                override fun onMessage(ws: okhttp3.WebSocket, text: String) {
                    val lines = text.split('\n')
                    for (line in lines) {
                        when {
                            line.startsWith("event: ") -> currentType = line.substringAfter(' ').trim()
                            line.startsWith("data: ") -> buffer += line.substringAfter(' ').trim()
                            line.isBlank() -> {
                                if (buffer.isNotEmpty() && currentType.isNotEmpty()) {
                                    handleSseEvent(currentType, buffer.trim())
                                }
                                buffer = ""
                                currentType = ""
                            }
                        }
                    }
                }

                override fun onFailure(ws: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                    _error.value = "Соединение потеряно"
                }

                override fun onClosed(ws: okhttp3.WebSocket, code: Int, reason: String) {
                }
            })
            synchronized(this) { eventSource = ws }
        } catch (e: Exception) {
        }
    }

    private fun handleSseEvent(type: String, data: String) {
        _isStreaming.value = type in setOf("session.text.delta", "session.reasoning.delta", "session.tool.delta")
        when (type) {
            "session.text.started", "session.assistant.started" -> {
                _messages.value = _messages.value + ChatMessage("", "assistant", data)
            }
            "session.text.delta", "session.reasoning.delta" -> {
                val list = _messages.value.toMutableList()
                if (list.isNotEmpty()) {
                    val last = list.last()
                    list[list.size - 1] = last.copy(content = last.content + data)
                    _messages.value = list
                }
            }
            "session.updated" -> {
                _error.value = null
                _isStreaming.value = false
            }
        }
    }

    fun subscribeGlobalEvents(onEvent: (type: String, rawData: String) -> Unit) {
        val a = api ?: return
        a.subscribeEvents(callback = { t, d -> if (d != null) onEvent(t, d) }, onClosed = {})
    }

    fun disconnectStream() {
        var ws: okhttp3.WebSocket? = null
        synchronized(this) {
            if (eventSource != null) {
                ws = eventSource
                eventSource = null
            }
        }
        if (ws != null) {
            ws.close(1000, "cleanup")
        }
    }

    override fun onCleared() {
        super.onCleared()
        disconnectStream()
    }
}
