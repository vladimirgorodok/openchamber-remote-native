package ru.openchamber.remote.ocremote.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/**
 * Ссылка подключения OpenChamber, закодированная в QR-коде.
 *
 * @param serverUrl адрес сервера (http://ip:port)
 * @param label человекочитаемое имя (обычно hostname планшета)
 */
data class ConnectLink(
    val serverUrl: String,
    val label: String? = null,
)

/**
 * Разбор ссылки из QR-кода. Поддерживает:
 *  - `openchamber://connect?v=2&p=<base64url(JSON)>` — формат `openchamber connect-url --qr`;
 *  - `openchamber://connect?server=...&port=...` и старые варианты с `host`/`url`;
 *  - обычный `http(s)://host:port/...`;
 *  - короткий `host:port` или `host`.
 *
 * Не использует Android API, поэтому покрыта обычными юнит-тестами.
 */
object ConnectLinkParser {

    fun parse(raw: String): ConnectLink? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        if (text.startsWith("openchamber://", ignoreCase = true)) {
            return parseOpenChamber(text)
        }

        // Обычный http/https URL внутри произвольного текста.
        val httpUrl = HTTP_URL.find(text)?.value
        if (httpUrl != null) {
            val url = ServerProfile.normalizeUrl(httpUrl)
            return ConnectLink(url, ServerProfile.labelOf(url))
        }

        // Короткая запись: host или host:port.
        if (HOST_PORT.matches(text)) {
            val url = ServerProfile.normalizeUrl(text)
            return ConnectLink(url, ServerProfile.labelOf(url))
        }

        return null
    }

    private fun parseOpenChamber(text: String): ConnectLink? {
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val params = parseQuery(uri.rawQuery)

        // Формат v2: единственный параметр p = base64url(JSON).
        val payload = params["p"]
        if (!payload.isNullOrBlank()) {
            decodePayload(payload)?.let { return it }
        }

        // Запасные варианты: явные параметры в query.
        val server = params["server"] ?: params["url"]
        if (!server.isNullOrBlank()) {
            val url = ServerProfile.normalizeUrl(server)
            return ConnectLink(url, cleanLabel(params["label"]) ?: ServerProfile.labelOf(url))
        }

        val host = params["host"]
        if (!host.isNullOrBlank()) {
            val port = params["port"]
            val base = if (!port.isNullOrBlank()) "$host:$port" else host
            val url = ServerProfile.normalizeUrl(base)
            return ConnectLink(url, cleanLabel(params["label"]) ?: ServerProfile.labelOf(url))
        }

        return null
    }

    private fun decodePayload(payload: String): ConnectLink? {
        val json = decodeBase64UrlJson(payload) ?: return null

        val url = pickCandidateUrl(json.optJSONArray("candidates"))
            ?: json.optString("serverUrl").ifBlank { null }
            ?: return null

        val normalized = ServerProfile.normalizeUrl(url)
        val label = cleanLabel(json.optString("label")) ?: ServerProfile.labelOf(normalized)
        return ConnectLink(normalized, label)
    }

    /** Предпочитает прямую LAN-кандидатуру, затем туннель, затем первую попавшуюся. */
    private fun pickCandidateUrl(candidates: JSONArray?): String? {
        if (candidates == null || candidates.length() == 0) return null
        val list = (0 until candidates.length()).mapNotNull { i ->
            runCatching { candidates.getJSONObject(i) }.getOrNull()
        }
        val preferred = list.firstOrNull { it.optString("type") == "lan" }
            ?: list.firstOrNull { it.optString("type") == "tunnel" }
            ?: list.firstOrNull()
        return preferred?.optString("url")?.ifBlank { null }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[decode(key)] = decode(value)
        }
        return result
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun decodeBase64UrlJson(value: String): JSONObject? = runCatching {
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        val bytes = Base64.getDecoder().decode(padded)
        JSONObject(String(bytes, Charsets.UTF_8))
    }.getOrNull()

    private fun cleanLabel(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    private val HTTP_URL = Regex("""https?://[^\s"']+""", RegexOption.IGNORE_CASE)
    private val HOST_PORT = Regex("""^[A-Za-z0-9.\-]+(:\d{2,5})?$""")
}
