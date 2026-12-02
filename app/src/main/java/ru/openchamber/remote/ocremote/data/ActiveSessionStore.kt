package ru.openchamber.remote.ocremote.data

import android.content.Context

/**
 * Последняя активная сессия (сервер + cookie), доступная фоновому сервису.
 *
 * Хранится отдельно от профилей, потому что cookie живёт только на время входа
 * и нужна службе уведомлений, даже когда приложение свёрнуто.
 */
object ActiveSessionStore {

    private const val PREFS = "active_session"
    private const val KEY_URL = "url"
    private const val KEY_COOKIE = "cookie"

    fun save(context: Context, serverUrl: String, cookie: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URL, serverUrl)
            .putString(KEY_COOKIE, cookie)
            .apply()
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    fun serverUrl(context: Context): String? = prefs(context).getString(KEY_URL, null)

    fun cookie(context: Context): String? = prefs(context).getString(KEY_COOKIE, null)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
