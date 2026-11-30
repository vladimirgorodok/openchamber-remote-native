package ru.openchamber.remote.ocremote.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.openchamber.remote.ocremote.BuildConfig
import ru.openchamber.remote.ocremote.data.ConnectLink
import ru.openchamber.remote.ocremote.data.Discovery
import ru.openchamber.remote.ocremote.data.OpenChamberClient
import ru.openchamber.remote.ocremote.data.ProfileStore
import ru.openchamber.remote.ocremote.data.ServerProfile
import ru.openchamber.remote.ocremote.data.UpdateChecker
import ru.openchamber.remote.ocremote.util.Util
import java.io.File

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ProfileStore(app)
    private val updateChecker = UpdateChecker(BuildConfig.UPDATE_REPO)
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var profiles by mutableStateOf(store.load())
        private set
    var activeProfile by mutableStateOf<ServerProfile?>(null)
        private set

    /**
     * Режим ПК: интерфейс открывается как «версия для компьютера» — широкий вьюпорт
     * (1280 CSS px) и настольный User-Agent. По умолчанию включён.
     */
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

    /** Ссылка из QR-кода / deep link, ожидающая добавления в список серверов. */
    var pendingLink by mutableStateOf<ConnectLink?>(null)
        private set

    private var scanJob: Job? = null

    fun consumeMessage() {
        message = null
    }

    fun updateDesktopMode(enabled: Boolean) {
        desktopMode = enabled
        settings.edit().putBoolean(KEY_DESKTOP_MODE, enabled).apply()
    }

    fun showMessage(text: String) {
        message = text
    }

    fun submitLink(link: ConnectLink) {
        pendingLink = link
    }

    fun consumePendingLink() {
        pendingLink = null
    }

    fun connect(profile: ServerProfile) {
        activeProfile = profile
    }

    fun disconnect() {
        activeProfile = null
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
        if (activeProfile?.id == profile.id) activeProfile = null
    }

    fun startScan() {
        if (scanning) return
        scanning = true
        discovered = emptyList()
        scanProgress = 0f
        scanJob = viewModelScope.launch {
            try {
                val result = Discovery.scan(
                    onFound = { url -> toMain { if (discovered.none { it == url }) discovered = discovered + url } },
                    onProgress = { done, total -> toMain { scanProgress = if (total > 0) done.toFloat() / total else 0f } },
                )
                toMain {
                    discovered = result
                    if (result.isEmpty()) message = "Сервер не найден. Проверьте, что планшет и телефон в одной сети, и добавьте адрес вручную."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                toMain { message = "Ошибка поиска: ${t.message}" }
            } finally {
                toMain { scanning = false }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
    }

    /** Итог подготовки сессии перед показом WebView. */
    sealed interface SessionResult {
        /** Вход выполнен (или не требуется) — можно грузить интерфейс. */
        data object Ok : SessionResult
        /** Сервер просит пароль (нет сохранённого или он неверный). */
        data class NeedsPassword(val message: String?) : SessionResult
        /** Сервер недоступен / сетевая ошибка. */
        data class Error(val message: String) : SessionResult
    }

    /**
     * Готовит WebView: проверяет уже живую cookie, иначе выполняет вход по
     * сохранённому паролю и кладёт cookie.
     */
    suspend fun ensureSession(profile: ServerProfile): SessionResult {
        if (OpenChamberClient.hasValidSession(profile.url)) return SessionResult.Ok

        return when (val r = OpenChamberClient.login(profile.url, profile.password)) {
            is OpenChamberClient.LoginResult.Success -> {
                r.cookie?.let { OpenChamberClient.injectCookie(profile.url, it) }
                SessionResult.Ok
            }
            is OpenChamberClient.LoginResult.NoPasswordNeeded -> SessionResult.Ok
            is OpenChamberClient.LoginResult.Unauthorized ->
                SessionResult.NeedsPassword(if (profile.password.isBlank()) null else r.message)
            is OpenChamberClient.LoginResult.Failed ->
                SessionResult.Error("Нет соединения с сервером (${r.message})")
        }
    }

    /** Запоминает пароль, введённый в приложении, чтобы входить автоматически. */
    fun updateActiveProfile(profile: ServerProfile) {
        activeProfile = profile
        saveProfile(profile)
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
            val dest = File(
                getApplication<Application>().cacheDir,
                "updates/openchamber-native-${info.version}.apk",
            )
            val ok = updateChecker.download(info.apkUrl, dest) { p -> updateProgress = p }
            updateBusy = false
            if (ok) {
                Util.installApk(getApplication(), dest)
            } else {
                message = "Не удалось скачать обновление"
            }
        }
    }

    fun dismissUpdate() {
        updateInfo = null
    }

    private fun toMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) { block() }
    }

    private companion object {
        const val KEY_DESKTOP_MODE = "desktop_mode"
    }
}
