package ru.openchamber.remote.ocremote.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Хранилище серверов в SharedPreferences (небольшой список, шифрование не требуется). */
class ProfileStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("servers", Context.MODE_PRIVATE)

    fun load(): List<ServerProfile> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ServerProfile(
                    id = o.optString("id", java.util.UUID.randomUUID().toString()),
                    name = o.optString("name", ""),
                    url = o.optString("url", ""),
                    password = o.optString("password", ""),
                )
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun save(list: List<ServerProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("url", p.url)
                    .put("password", p.password)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val KEY = "profiles"
    }
}
