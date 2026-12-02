package ru.openchamber.remote.ocremote.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import ru.openchamber.remote.ocremote.util.Util

/**
 * Открытие интерфейса OpenChamber во внешнем браузере с одноразовой подсказкой
 * «Добавить на главный экран».
 *
 * Браузер не даёт приложению управлять установкой PWA, поэтому в первый раз мы
 * показываем инструкцию, а затем открываем адрес. Повторно подсказка не
 * появляется (флаг в SharedPreferences).
 */
object BrowserHandoff {

    private const val PREFS = "settings"
    private const val KEY_HINT_SHOWN = "browser_home_hint_shown"

    /** Видимость диалога-подсказки; Compose читает это значение. */
    var isVisible by mutableStateOf(false)
        private set

    private var pendingUrl by mutableStateOf<String?>(null)
    private var appContext: Context? = null

    /** Открыть адрес: при первом запуске — с подсказкой, дальше сразу в браузер. */
    fun request(context: Context, url: String) {
        if (url.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_HINT_SHOWN, false)) {
            Util.openUrl(context, url)
        } else {
            appContext = context.applicationContext
            pendingUrl = url
            isVisible = true
        }
    }

    /** Пользователь подтвердил — запоминаем и открываем браузер. */
    fun confirmOpen() {
        val ctx = appContext
        val url = pendingUrl
        ctx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_HINT_SHOWN, true)?.apply()
        isVisible = false
        pendingUrl = null
        if (ctx != null && url != null) Util.openUrl(ctx, url)
    }

    /** Пользователь отказался — просто закрываем диалог. */
    fun dismiss() {
        isVisible = false
        pendingUrl = null
    }
}

/** Хостится один раз (в корне приложения) и рисует подсказку поверх любого экрана. */
@Composable
fun BrowserHandoffHost() {
    if (!BrowserHandoff.isVisible) return

    AlertDialog(
        onDismissRequest = { BrowserHandoff.dismiss() },
        title = { Text("Открыть как отдельное приложение") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Сейчас откроется браузер с интерфейсом OpenChamber.")
                Text("Чтобы он запускался отдельным окном, без адресной строки:")
                Text("1. Нажмите меню браузера (⋮).")
                Text("2. Выберите «Добавить на главный экран».")
                Text("3. Запускайте OpenChamber с рабочего стола — как обычное приложение.")
            }
        },
        confirmButton = {
            TextButton(onClick = { BrowserHandoff.confirmOpen() }) { Text("Открыть") }
        },
        dismissButton = {
            TextButton(onClick = { BrowserHandoff.dismiss() }) { Text("Отмена") }
        },
    )
}
