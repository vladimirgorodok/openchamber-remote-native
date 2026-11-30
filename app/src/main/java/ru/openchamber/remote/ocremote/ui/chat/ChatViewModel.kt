package ru.openchamber.remote.ocremote.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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

/**
 * Достаёт массив из ответа OpenCode 2.x.
 *
 * Список сессий приходит как `{ data: [...] }` (иногда с `cursor`), а старые
 * версии отдавали просто массив. Поддерживаем оба варианта.
 */
private fun arrayFromResponse(raw: String): JSONArray? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return try {
        if (trimmed.startsWith("[")) JSONArray(trimmed)
        else JSONObject(trimmed).optJSONArray("data")
    } catch (e: JSONException) {
        null
    }
}

fun listOfSessionsFromRaw(raw: String): List<SessionModel> {
    val ja = arrayFromResponse(raw) ?: return emptyList()
    val list = mutableListOf<SessionModel>()
    for (i in 0 until ja.length()) {
        val obj = ja.optJSONObject(i) ?: continue
        val id = obj.optString("id", "")
        if (id.isBlank()) continue

        // Архивные — в `time.archived`, дочерние — с непустым `parentID`.
        val time = obj.optJSONObject("time")
        val archivedAt = time?.optLong("archived", 0L) ?: 0L
        if (archivedAt > 0L || obj.optBoolean("archived", false)) continue
        val parentID = obj.optString("parentID", "")
        if (parentID.isNotBlank()) continue

        val location = obj.optJSONObject("location")
        list.add(
            SessionModel(
                id = id,
                name = obj.optString("title").ifBlank {
                    obj.optString("name", "Новая сессия")
                },
                directory = location?.optString("directory").orEmpty()
                    .ifBlank { obj.optString("directory", "") },
                archived = false,
                updatedAt = time?.optLong("updated", 0L)
                    ?: obj.optLong("updatedAt", obj.optLong("updated_at", 0L)),
            ),
        )
    }
    return list.sortedByDescending { it.updatedAt }
}

fun listOfMessagesFromRaw(raw: String): List<ChatMessage> {
    val ja = arrayFromResponse(raw) ?: return emptyList()
    val list = mutableListOf<ChatMessage>()
    for (i in 0 until ja.length()) {
        val obj = ja.optJSONObject(i) ?: continue
        val type = obj.optString("type").ifBlank { obj.optString("role", "") }
        val created = obj.optJSONObject("time")?.optLong("created", 0L)
            ?: obj.optLong("created_at", obj.optLong("timestamp", 0L))

        when (type) {
            "user" -> list.add(
                ChatMessage(
                    id = obj.optString("id"),
                    role = "user",
                    content = obj.optString("text").ifBlank { obj.optString("content", "") },
                    timestamp = created,
                    completed = true,
                ),
            )

            "assistant" -> {
                val sb = StringBuilder()
                val reasoning = StringBuilder()
                val tools = mutableListOf<ToolCall>()
                obj.optJSONArray("content")?.let { parts ->
                    for (j in 0 until parts.length()) {
                        val part = parts.optJSONObject(j) ?: continue
                        when (part.optString("type")) {
                            "text" -> sb.append(part.optString("text"))
                            "reasoning" -> reasoning.append(part.optString("text"))
                            "tool" -> tools.add(
                                ToolCall(
                                    name = part.optString("name")
                                        .ifBlank { part.optString("tool") },
                                    input = part.optString("input").ifBlank { null },
                                ),
                            )
                        }
                    }
                }
                val content = sb.toString().ifBlank { obj.optString("text", "") }
                val completedAt = obj.optJSONObject("time")?.optLong("completed", 0L) ?: 0L
                list.add(
                    ChatMessage(
                        id = obj.optString("id"),
                        role = "assistant",
                        content = content,
                        timestamp = created,
                        reasoning = reasoning.toString().ifBlank { null },
                        toolCalls = tools,
                        completed = completedAt > 0L,
                    ),
                )
            }

            // Легаси-формат (v1): role + text/content.
            "assistant_legacy", "model" -> list.add(
                ChatMessage(
                    id = obj.optString("id"),
                    role = "assistant",
                    content = obj.optString("text").ifBlank { obj.optString("content", "") },
                    timestamp = created,
                    completed = true,
                ),
            )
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
    val completed: Boolean = true,
)

data class ToolCall(val name: String, val input: String?)

/** ViewModel нативного чата. */
class ChatViewModel(
    app: Application,
    private val serverUrl: String = "",
    private val sessionCookie: String = "",
) : AndroidViewModel(app) {

    private val api: OpenChamberApi? = if (serverUrl.isNotEmpty()) {
        OpenChamberApi(serverUrl, sessionCookie.ifEmpty { null })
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

    private val _isLoadingSessions = MutableStateFlow(false)
    val isLoadingSessions: StateFlow<Boolean> = _isLoadingSessions.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _sessionsList = MutableStateFlow<List<SessionModel>>(emptyList())
    val sessionsList: StateFlow<List<SessionModel>> = _sessionsList.asStateFlow()

    private var pollJob: Job? = null

    init {
        loadSessionsList()
    }

    fun setError(msg: String?) {
        _error.value = msg
    }

    private fun scoped(directory: String): OpenChamberApi? {
        if (serverUrl.isEmpty()) return null
        return OpenChamberApi(serverUrl, sessionCookie.ifEmpty { null }, directory)
    }

    /**
     * Загрузка списка сессий.
     *
     * Сначала без директории (сервер отвечает для проекта по умолчанию).
     * Если пусто — берём проекты через `/api/project` и суммируем сессии
     * каждого проекта, передавая директорию заголовком `x-opencode-directory`.
     */
    fun loadSessionsList() {
        viewModelScope.launch {
            val a = api ?: run {
                _error.value = "Нет подключения к серверу"
                return@launch
            }
            _isLoadingSessions.value = true
            _error.value = null
            try {
                val r = a.get("/api/session")
                var sessions = if (r.isSuccessful && r.body != null) {
                    listOfSessionsFromRaw(r.body)
                } else {
                    emptyList()
                }

                if (sessions.isEmpty()) {
                    sessions = loadSessionsAcrossProjects(a)
                }

                _sessionsList.value = sessions
                if (sessions.isEmpty() && !r.isSuccessful) {
                    _error.value = describeHttp("Не удалось загрузить сессии", r.code, r.body)
                }
            } catch (e: Exception) {
                _error.value = "Ошибка загрузки сессий: ${e.message}"
            } finally {
                _isLoadingSessions.value = false
            }
        }
    }

    private suspend fun loadSessionsAcrossProjects(a: OpenChamberApi): List<SessionModel> {
        val projectsRaw = a.getRaw("/api/project") ?: return emptyList()
        val arr = try {
            val t = projectsRaw.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data")
        } catch (e: JSONException) {
            null
        } ?: return emptyList()

        val result = LinkedHashMap<String, SessionModel>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val dir = p.optString("canonical").ifBlank { p.optString("directory") }
            if (dir.isBlank()) continue
            val scoped = scoped(dir) ?: continue
            val r = scoped.get("/api/session")
            if (r.isSuccessful && r.body != null) {
                for (s in listOfSessionsFromRaw(r.body)) {
                    result.putIfAbsent(s.id, s.copy(directory = s.directory.ifBlank { dir }))
                }
            }
        }
        return result.values.sortedByDescending { it.updatedAt }
    }

    /** Создаёт новую сессию и обновляет список. */
    fun createSessionOnServer() {
        viewModelScope.launch {
            val a = api ?: return@launch
            _isLoadingSessions.value = true
            try {
                val directory = _sessionsList.value.firstOrNull()?.directory?.takeIf { it.isNotBlank() }
                val body = JSONObject().apply {
                    if (directory != null) {
                        put("location", JSONObject().put("directory", directory))
                    }
                }
                val r = a.post("/api/session", body.toString())
                if (r.isSuccessful) {
                    loadSessionsList()
                } else {
                    _error.value = describeHttp("Не удалось создать сессию", r.code, r.body)
                }
            } catch (e: Exception) {
                _error.value = "Ошибка создания сессии: ${e.message}"
            } finally {
                _isLoadingSessions.value = false
            }
        }
    }

    fun selectSession(id: String) {
        _sessionId.value = id
        _messages.value = emptyList()
        loadHistory(id)
        startPolling()
    }

    private fun loadHistory(sessionId: String) {
        viewModelScope.launch {
            _isLoadingHistory.value = true
            try {
                if (refreshMessages(sessionId)) return@launch
                // Резервные пути для нестандартных версий сервера.
                val a = api ?: return@launch
                for (path in listOf(
                    "/api/session/$sessionId/messages",
                    "/api/session/$sessionId/history",
                )) {
                    val r = a.get(path)
                    if (r.isSuccessful && r.body != null) {
                        _messages.value = listOfMessagesFromRaw(r.body)
                        break
                    }
                }
            } catch (e: Exception) {
                _error.value = "Ошибка загрузки сообщений: ${e.message}"
            } finally {
                _isLoadingHistory.value = false
            }
        }
    }

    /** Читает сообщения сессии. Возвращает true при успехе. */
    private suspend fun refreshMessages(sessionId: String): Boolean {
        val a = api ?: return false
        val r = a.get("/api/session/$sessionId/message")
        if (!r.isSuccessful || r.body == null) return false
        val parsed = listOfMessagesFromRaw(r.body)
        _messages.value = parsed
        val last = parsed.lastOrNull()
        _isStreaming.value = last?.role == "assistant" && !last.completed
        return true
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                val id = _sessionId.value ?: break
                runCatching { refreshMessages(id) }
                delay(1500)
            }
        }
    }

    fun sendPrompt(content: String, systemPrompt: String? = null) {
        val id = _sessionId.value ?: return
        if (content.isBlank()) return
        viewModelScope.launch {
            val a = api ?: return@launch
            _isSending.value = true
            _error.value = null
            // Оптимистично показываем сообщение пользователя.
            val shown = content
            _messages.value = _messages.value + ChatMessage(
                id = "local-${System.currentTimeMillis()}",
                role = "user",
                content = shown,
            )
            try {
                val text = if (systemPrompt.isNullOrBlank()) content else "$systemPrompt\n\n$content"
                val body = JSONObject().put("text", text).toString()
                val r = a.post("/api/session/$id/prompt", body)
                if (!r.isSuccessful) {
                    _error.value = describeHttp("Не удалось отправить", r.code, r.body)
                } else {
                    _isStreaming.value = true
                    refreshMessages(id)
                    startPolling()
                }
            } catch (e: Exception) {
                _error.value = "Ошибка отправки: ${e.message}"
            } finally {
                _isSending.value = false
            }
        }
    }

    private fun describeHttp(what: String, code: Int, body: String?): String {
        val detail = body?.takeIf { it.isNotBlank() }?.take(180)
        return when {
            code == 0 -> "$what: сервер недоступен"
            code == 401 || code == 403 -> "$what: нет доступа (сессия истекла — войдите заново)"
            code == 404 -> "$what: не найдено (HTTP 404)"
            detail != null -> "$what (HTTP $code): $detail"
            else -> "$what (HTTP $code)"
        }
    }

    fun disconnectStream() {
        pollJob?.cancel()
        pollJob = null
    }

    override fun onCleared() {
        super.onCleared()
        disconnectStream()
    }
}
