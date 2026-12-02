package ru.openchamber.remote.ocremote.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ru.openchamber.remote.ocremote.BuildConfig
import ru.openchamber.remote.ocremote.data.ConnectLink
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.data.Discovery
import ru.openchamber.remote.ocremote.data.OpenChamberClient
import ru.openchamber.remote.ocremote.data.ProfileStore
import ru.openchamber.remote.ocremote.data.ServerProfile
import ru.openchamber.remote.ocremote.data.UpdateChecker
import ru.openchamber.remote.ocremote.notify.AgentWatchService
import ru.openchamber.remote.ocremote.util.Util
import java.io.File

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ProfileStore(app)
    private val updateChecker = UpdateChecker(BuildConfig.UPDATE_REPO)
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // --- StateFlow для реактивных свойств (отслеживается Compose) ---
    private val _activeProfile = MutableStateFlow<ServerProfile?>(null)
    val activeProfile: StateFlow<ServerProfile?> = _activeProfile.asStateFlow()

    private val _sessionCookie = MutableStateFlow<String?>(null)
    val sessionCookie: StateFlow<String?> = _sessionCookie.asStateFlow()

    var agentNotifications by mutableStateOf(settings.getBoolean(KEY_AGENT_NOTIF, false))
        private set

    init {
        // Следим за активной сессией и включаем/выключаем фоновое наблюдение.
        viewModelScope.launch {
            combine(_activeProfile, _sessionCookie) { p, c -> p to c }
                .collect { (p, c) -> syncWatcher(p?.url, c) }
        }
    }

    /** Запускает или останавливает фоновую службу уведомлений под текущее состояние. */
    private fun syncWatcher(serverUrl: String?, cookie: String?) {
        val ctx = getApplication<Application>()
        val ready = !serverUrl.isNullOrBlank() && !cookie.isNullOrBlank()
        if (agentNotifications && ready) {
            AgentWatchService.start(ctx, serverUrl!!, cookie!!)
        } else {
            AgentWatchService.stop(ctx)
        }
    }
    // --- mutableStateOf для локальных/нереактивных свойств ---
    var profiles by mutableStateOf(store.load())
        private set
    var pendingLink by mutableStateOf<ConnectLink?>(null)
        private set

    private var scanJob: Job? = null

    fun consumeMessage() { message = null }
    fun showMessage(text: String) { message = text }

    fun handleIntent(intent: Intent?) {
        intent?.data?.let { uri ->
            if (uri.scheme.equals("openchamber", ignoreCase = true)) {
                ConnectLinkParser.parse(uri.toString())?.let { submitLink(it) }
            }
        }
    }

    fun submitLink(link: ConnectLink) { pendingLink = link }
    fun consumePendingLink() { pendingLink = null }

    fun updateDesktopMode(enabled: Boolean) {
        desktopMode = enabled
        settings.edit().putBoolean(KEY_DESKTOP_MODE, enabled).apply()
    }

    /** Включение/выключение фонового наблюдения за завершением задач агента. */
    fun updateAgentNotifications(enabled: Boolean) {
        agentNotifications = enabled
        settings.edit().putBoolean(KEY_AGENT_NOTIF, enabled).apply()
        syncWatcher(_activeProfile.value?.url, _sessionCookie.value)
    }

    /** Подключение к серверу: запускает асинхронный логин. */
    fun connect(profile: ServerProfile) {
        viewModelScope.launch {
            _activeProfile.value = profile
            val result = ensureSession(profile)
            if (result is SessionResult.Error) {
                _activeProfile.value = null
                _sessionCookie.value = null
                message = result.message
            }
            // Если NeedsPassword — _sessionCookie остаётся null,
            // Compose показывает PasswordDialog.
            // Если Ok — _sessionCookie уже установлен в ensureSession.
        }
    }

    /** Сброс подключения: возвращает к экрану списка серверов. */
    fun disconnect() {
        _activeProfile.value = null
        _sessionCookie.value = null
    }

    /** Вход по паролю из диалога. */
    fun doLogin(password: String) {
        val p = _activeProfile.value ?: return
        viewModelScope.launch {
            val result = OpenChamberClient.login(p.url, password)
            when (result) {
                is OpenChamberClient.LoginResult.Success -> {
                    _sessionCookie.value = result.cookie
                    saveProfile(p.copy(password = password.trim()))
                }
                OpenChamberClient.LoginResult.NoPasswordNeeded -> _sessionCookie.value = ""
                is OpenChamberClient.LoginResult.Unauthorized -> message = "Неверный пароль"
                is OpenChamberClient.LoginResult.Failed -> message = result.message
            }
        }
    }

    fun saveProfile(profile: ServerProfile) {
        val list = profiles.toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(profile)
        profiles = list
        store.save(list)
    }

    fun deleteProfile(profile: ServerProfile) {
        profiles = profiles.filterNot { it.id == profile.id }
        store.save(profiles)
        if (_activeProfile.value?.id == profile.id) _activeProfile.value = null
    }

    fun startScan() {
        if (scanning) return
        scanning = true
        discovered = emptyList()
        scanProgress = 0f
        scanJob = viewModelScope.launch {
            try {
                val result = Discovery.scan(
                    onFound = { url ->
                        toMain { if (discovered.none { it == url }) discovered = discovered + url }
                    },
                    onProgress = { done, total ->
                        toMain { scanProgress = if (total > 0) done.toFloat() / total else 0f }
                    },
                )
                toMain {
                    discovered = result
                    if (result.isEmpty())
                        message = "Сервер не найден. Проверьте, что планшет и телефон в одной сети."
                }
            } catch (e: CancellationException) { throw e }
            catch (t: Throwable) { toMain { message = "Ошибка поиска: ${t.message}" } }
            finally { toMain { scanning = false } }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
    }

    sealed interface SessionResult {
        data object Ok : SessionResult
        data class NeedsPassword(val message: String?) : SessionResult
        data class Error(val message: String) : SessionResult
    }

    /** Пытается войти: сначала без пароля, потом с сохранённым. */
    private suspend fun ensureSession(profile: ServerProfile): SessionResult {
        return when (val r = OpenChamberClient.login(profile.url, null)) {
            is OpenChamberClient.LoginResult.Success -> {
                _sessionCookie.value = r.cookie
                r.cookie?.let { OpenChamberClient.injectCookie(profile.url, it) }
                SessionResult.Ok
            }
            OpenChamberClient.LoginResult.NoPasswordNeeded -> {
                _sessionCookie.value = ""
                SessionResult.Ok
            }
            is OpenChamberClient.LoginResult.Unauthorized -> {
                // Пробуем с сохранённым паролем
                if (profile.password.isNotBlank()) {
                    when (val r2 = OpenChamberClient.login(profile.url, profile.password)) {
                        is OpenChamberClient.LoginResult.Success -> {
                            _sessionCookie.value = r2.cookie
                            r2.cookie?.let { OpenChamberClient.injectCookie(profile.url, it) }
                            SessionResult.Ok
                        }
                        OpenChamberClient.LoginResult.NoPasswordNeeded -> {
                            _sessionCookie.value = ""
                            SessionResult.Ok
                        }
                        is OpenChamberClient.LoginResult.Unauthorized ->
                            SessionResult.NeedsPassword("Неверный сохранённый пароль")
                        is OpenChamberClient.LoginResult.Failed ->
                            SessionResult.Error("Нет соединения с сервером (${r2.message})")
                    }
                } else {
                    SessionResult.NeedsPassword(null)
                }
            }
            is OpenChamberClient.LoginResult.Failed ->
                SessionResult.Error("Нет соединения с сервером (${r.message})")
        }
    }

    fun checkUpdate(manual: Boolean = false) {
        viewModelScope.launch {
            val info = updateChecker.fetchLatest()
            if (info == null) {
                if (manual) message = "Не удалось проверить обновления"
                return@launch
            }
            if (UpdateChecker.isNewer(info.version, BuildConfig.VERSION_NAME)) {
                updateInfo = info
            } else if (manual) {
                message = "Установлена последняя версия (${BuildConfig.VERSION_NAME})"
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val info = updateInfo ?: return
        if (updateBusy) return
        updateBusy = true
        updateProgress = 0
        viewModelScope.launch {
            val dest = File(getApplication<Application>().cacheDir,
                "updates/openchamber-native-${info.version}.apk")
            val ok = updateChecker.download(info.apkUrl, dest) { p -> updateProgress = p }
            updateBusy = false
            if (ok) Util.installApk(getApplication(), dest)
            else message = "Не удалось скачать обновление"
        }
    }

    fun dismissUpdate() { updateInfo = null }

    private fun toMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) { block() }
    }

    // --- UI State (legacy, для обратной совместимости) ---
    var desktopMode by mutableStateOf(settings.getBoolean(KEY_DESKTOP_MODE, true))
        private set
    var scanning by mutableStateOf(false)
        private set
    var scanProgress by mutableStateOf(0f)
        private set
    var discovered by mutableStateOf<List<String>>(emptyList())
        private set
    var updateInfo by mutableStateOf<UpdateChecker.Info?>(null)
        private set
    var updateBusy by mutableStateOf(false)
        private set
    var updateProgress by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private companion object {
        const val KEY_DESKTOP_MODE = "desktop_mode"
        const val KEY_AGENT_NOTIF = "agent_notifications"
    }
}
