package ru.openchamber.remote.ocremote.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ru.openchamber.remote.ocremote.MainActivity
import ru.openchamber.remote.ocremote.R
import ru.openchamber.remote.ocremote.data.ActiveSessionStore
import ru.openchamber.remote.ocremote.data.api.OpenChamberApi

/**
 * Фоновая служба: опрашивает сервер и присылает уведомление, когда агент
 * завершил ответ в любой сессии.
 *
 * Завершение определяем по `time.completed > 0` у последнего assistant-сообщения.
 * Как только видим завершённый ответ, которого раньше не было, — уведомляем.
 */
class AgentWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** id сессий, по которым уже уведомили (чтобы не повторять). */
    private val notified = HashSet<String>()

    /** id сессий, где последний ответ ещё шёл (чтобы поймать переход в завершённый). */
    private val pending = HashSet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(FOREGROUND_ID, buildOngoing())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (job == null) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        var consecutiveErrors = 0
        while (job?.isActive == true) {
            val url = ActiveSessionStore.serverUrl(this)
            val cookie = ActiveSessionStore.cookie(this)
            if (url.isNullOrBlank() || cookie.isNullOrBlank()) {
                delay(POLL_IDLE_MS)
                continue
            }
            val api = OpenChamberApi(url, cookie.ifBlank { null })
            try {
                poll(api)
                consecutiveErrors = 0
                delay(POLL_MS)
            } catch (t: Throwable) {
                consecutiveErrors++
                // При потере сети ждём дольше, но не сдаёмся.
                delay(if (consecutiveErrors > 3) POLL_IDLE_MS else POLL_MS)
            }
        }
    }

    private suspend fun poll(api: OpenChamberApi) {
        val raw = api.getRaw("/api/session") ?: return
        val sessions = parseSessions(raw)
        for (s in sessions) {
            val last = lastAssistant(api, s.id) ?: continue
            if (!last.completed) {
                pending.add(s.id)
                notified.remove(s.id)
            } else if (s.id in pending || s.id !in notified) {
                // Переход в завершённое состояние — уведомляем один раз.
                notifyDone(s.id, s.title)
                notified.add(s.id)
                pending.remove(s.id)
            }
        }
    }

    private suspend fun lastAssistant(api: OpenChamberApi, sessionId: String): LastAssistant? {
        val raw = api.getRaw("/api/session/$sessionId/message") ?: return null
        val arr = arrayFrom(raw) ?: return null
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            val type = o.optString("type").ifBlank { o.optString("role") }
            if (type != "assistant" && type != "model") continue
            val completed = (o.optJSONObject("time")?.optLong("completed", 0L) ?: 0L) > 0L
            return LastAssistant(completed)
        }
        return null
    }

    private fun parseSessions(raw: String): List<SessionLite> {
        val arr = arrayFrom(raw) ?: return emptyList()
        val out = mutableListOf<SessionLite>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            val time = o.optJSONObject("time")
            if ((time?.optLong("archived", 0L) ?: 0L) > 0L) continue
            if (o.optString("parentID").isNotBlank()) continue
            val title = o.optString("title").ifBlank { o.optString("name", "Сессия") }
            out.add(SessionLite(id, title))
        }
        return out
    }

    private fun arrayFrom(raw: String): JSONArray? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return runCatching {
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data")
        }.getOrNull()
    }

    private fun notifyDone(sessionId: String, title: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val pi = PendingIntent.getActivity(
            this, sessionId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Агент закончил")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(sessionId.hashCode(), n)
    }

    private fun buildOngoing(): Notification =
        NotificationCompat.Builder(this, CHANNEL_RUN)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("OpenChamber")
            .setContentText("Слежу за завершением задач агента")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Завершение задач", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RUN, "Фоновое наблюдение", NotificationManager.IMPORTANCE_MIN)
        )
    }

    override fun onDestroy() {
        scope.coroutineContext[Job]?.cancel()
        job = null
        super.onDestroy()
    }

    private data class SessionLite(val id: String, val title: String)
    private data class LastAssistant(val completed: Boolean)

    companion object {
        private const val CHANNEL_DONE = "agent_done"
        private const val CHANNEL_RUN = "agent_watch"
        private const val FOREGROUND_ID = 1001
        private const val POLL_MS = 4000L
        private const val POLL_IDLE_MS = 15000L
        const val EXTRA_SESSION_ID = "session_id"

        fun start(context: Context, serverUrl: String, cookie: String) {
            ActiveSessionStore.save(context, serverUrl, cookie)
            val i = Intent(context, AgentWatchService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            ActiveSessionStore.clear(context)
            context.stopService(Intent(context, AgentWatchService::class.java))
        }
    }
}
