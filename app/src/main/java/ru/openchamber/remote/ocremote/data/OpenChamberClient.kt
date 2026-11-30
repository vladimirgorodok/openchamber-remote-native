package ru.openchamber.remote.ocremote.data

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Тонкий HTTP-клиент OpenChamber: вход по паролю и работа с cookie WebView.
 *
 * Сервер OpenChamber отдаёт веб-интерфейс по обычному HTTP. Вход выполняется
 * запросом `POST /auth/session {"password": "...", "trustDevice": true}`,
 * в ответ приходит cookie `oc_ui_session_<port>` (JWT). Мы перекладываем её в
 * WebView, и дальше интерфейс открывается уже авторизованным.
 */
object OpenChamberClient {

    sealed interface LoginResult {
        /** Вход выполнен, получена cookie сессии (может быть null, если сервер её не прислал). */
        data class Success(val cookie: String?) : LoginResult
        /** На сервере не задан пароль — вход не нужен. */
        object NoPasswordNeeded : LoginResult
        /** Неверный пароль. */
        data class Unauthorized(val message: String?) : LoginResult
        /** Сервер недоступен / ошибка сети. */
        data class Failed(val message: String) : LoginResult
    }

    /** Результат проверки адреса без входа. */
    sealed interface ProbeResult {
        data class OpenChamber(val authenticated: Boolean) : ProbeResult
        object NotOpenChamber : ProbeResult
        object Unreachable : ProbeResult
    }

    /** Выполняет вход и возвращает результат. */
    suspend fun login(baseUrl: String, password: String?): LoginResult = withContext(Dispatchers.IO) {
        val endpoint = baseUrl.trimEnd('/') + "/auth/session"
        try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val payload = JSONObject()
                    .put("password", password ?: "")
                    .put("trustDevice", true)
                    .toString()
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()

                when (code) {
                    200 -> LoginResult.Success(extractSessionCookie(conn))
                    400 -> LoginResult.NoPasswordNeeded
                    401 -> LoginResult.Unauthorized(parseError(body))
                    429 -> LoginResult.Unauthorized("Слишком много попыток входа, подождите")
                    else -> LoginResult.Failed("HTTP $code: ${parseError(body) ?: "ошибка"}")
                }
            } finally {
                runCatching { conn.disconnect() }
            }
        } catch (t: Throwable) {
            LoginResult.Failed(t.message ?: "Нет соединения")
        }
    }

    /** Быстрая проверка: отвечает ли по адресу OpenChamber. */
    suspend fun probe(baseUrl: String, timeoutMs: Int = 700): ProbeResult = withContext(Dispatchers.IO) {
        val endpoint = baseUrl.trimEnd('/') + "/auth/session"
        try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (body.contains("authenticated")) {
                    ProbeResult.OpenChamber(authenticated = code == 200 && !body.contains("false"))
                } else {
                    ProbeResult.NotOpenChamber
                }
            } finally {
                runCatching { conn.disconnect() }
            }
        } catch (t: Throwable) {
            ProbeResult.Unreachable
        }
    }

    /**
     * Проверяет, действует ли уже cookie сессии, лежащая в WebView.
     *
     * Нужно, чтобы не спрашивать пароль повторно, если вход когда-то был выполнен
     * прямо на странице блокировки (cookie живёт 7 дней).
     */
    suspend fun hasValidSession(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val cookie = withContext(Dispatchers.Main) {
            runCatching { CookieManager.getInstance().getCookie(baseUrl) }.getOrNull()
        }.orEmpty()
        if (cookie.isBlank()) return@withContext false

        val endpoint = baseUrl.trimEnd('/') + "/auth/session"
        try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Cookie", cookie)
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                code == 200 &&
                    runCatching { JSONObject(body).optBoolean("authenticated") }.getOrDefault(false)
            } finally {
                runCatching { conn.disconnect() }
            }
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * Кладёт cookie сессии в общее хранилище WebView, чтобы интерфейс открылся авторизованным.
     */
    suspend fun injectCookie(baseUrl: String, cookie: String) = withContext(Dispatchers.Main) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        val pair = cookie.substringBefore(';').trim()
        if (pair.isNotEmpty()) {
            cm.setCookie(baseUrl, "$pair; Path=/")
            cm.flush()
        }
    }

    /** Убирает cookie сессии (выход из аккаунта). */
    suspend fun clearCookies() = withContext(Dispatchers.Main) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    private fun extractSessionCookie(conn: HttpURLConnection): String? {
        val cookies = conn.headerFields
            .filterKeys { it?.equals("Set-Cookie", ignoreCase = true) == true }
            .values
            .flatten()
        // Оставляем только `name=value`, без Path/HttpOnly/SameSite.
        return cookies.firstOrNull { it.startsWith("oc_ui_session") }
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun parseError(body: String): String? =
        runCatching { JSONObject(body).optString("error").ifBlank { null } }.getOrNull()

    private const val USER_AGENT = "OpenChamberNative-Android"
}
