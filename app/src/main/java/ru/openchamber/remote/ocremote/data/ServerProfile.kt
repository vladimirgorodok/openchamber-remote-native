package ru.openchamber.remote.ocremote.data

import ru.openchamber.remote.ocremote.BuildConfig
import java.util.UUID

/**
 * Сохранённый сервер OpenChamber (обычно — планшет в локальной сети).
 *
 * @param url нормализованный адрес вида http://192.168.43.5:38189
 * @param password пароль веб-интерфейса (--ui-password). Может быть пустым,
 *                 если сервер запущен без защиты.
 */
data class ServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val password: String = "",
) {
    val host: String get() = url.substringAfter("://").substringBefore('/').substringBefore(':')

    companion object {
        /** Приводит ввод пользователя к каноническому URL. */
        fun normalizeUrl(input: String): String {
            var s = input.trim()
            if (s.isEmpty()) return s
            if (!s.startsWith("http://") && !s.startsWith("https://")) {
                s = "http://$s"
            }
            s = s.trimEnd('/')
            val scheme = s.substringBefore("://")
            val hostPart = s.substringAfter("://").substringBefore('/')
            // Если порт не указан — подставляем порт OpenChamber по умолчанию
            // (для https оставляем стандартный порт 443).
            if (!hostPart.contains(':') && scheme == "http") {
                s = "$s:${BuildConfig.DEFAULT_PORT}"
            }
            return s
        }

        /** Короткая подпись сервера (host:port) для списка. */
        fun labelOf(url: String): String {
            val hostPart = url.substringAfter("://").substringBefore('/')
            return hostPart.ifBlank { url }
        }

        /** Проверка, похож ли адрес на валидный (грубо, без похода в сеть). */
        fun looksValid(input: String): Boolean {
            val s = input.trim()
            if (s.isEmpty()) return false
            val hostPart = s.substringAfter("://").substringBefore('/')
            return hostPart.isNotBlank()
        }
    }
}
