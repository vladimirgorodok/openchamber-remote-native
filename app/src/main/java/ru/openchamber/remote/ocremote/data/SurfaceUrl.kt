package ru.openchamber.remote.ocremote.data

/**
 * Режим отображения интерфейса OpenChamber.
 *
 * OpenChamber выбирает раскладку по `window.innerWidth` (порог ~1024 px) и умеет
 * принудительно включаться флагом `?surface=desktop|mobile`. Приложению этого мало:
 * на телефоне `window.screen.width` остаётся маленьким, поэтому одного широкого
 * вьюпорта недостаточно — нужен ещё и явный флаг в адресе.
 *
 * Здесь — чистая обработка адреса (без Android API), покрыта юнит-тестами.
 */
object SurfaceUrl {

    const val PARAM = "surface"
    const val DESKTOP = "desktop"
    const val MOBILE = "mobile"

    /** Проставляет `surface=desktop|mobile` в адресе, сохраняя прочие параметры и фрагмент. */
    fun apply(url: String, desktop: Boolean): String {
        if (url.isBlank()) return url

        val hashIndex = url.indexOf('#')
        val base = if (hashIndex >= 0) url.substring(0, hashIndex) else url
        val fragment = if (hashIndex >= 0) url.substring(hashIndex) else ""

        val qIndex = base.indexOf('?')
        val path = if (qIndex >= 0) base.substring(0, qIndex) else base
        val query = if (qIndex >= 0) base.substring(qIndex + 1) else ""

        val kept = query.split('&')
            .filter { it.isNotEmpty() }
            .filter { it.substringBefore('=') != PARAM }

        val value = if (desktop) DESKTOP else MOBILE
        val newQuery = (kept + "$PARAM=$value").joinToString("&")
        return "$path?$newQuery$fragment"
    }
}
