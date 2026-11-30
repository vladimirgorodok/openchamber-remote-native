package ru.openchamber.remote.ocremote

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.ui.AppViewModel
import ru.openchamber.remote.ocremote.ui.OpenChamberTheme
import ru.openchamber.remote.ocremote.ui.SetupScreen
import ru.openchamber.remote.ocremote.ui.WebViewScreen

/**
 * OpenChamber Native — нативный пульт с телефона к серверу OpenChamber на планшете.
 *
 * Телефон и планшет в одной сети (например, телефон раздаёт Wi-Fi). Приложение
 * подключается к серверу OpenChamber по локальной сети, автоматически выполняет вход
 * и открывает веб-интерфейс в WebView.
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleConnectIntent(intent)
        setContent {
            OpenChamberTheme {
                AppRoot(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleConnectIntent(intent)
    }

    /** Deep link вида openchamber://connect?... (если QR отсканирован сторонним приложением). */
    private fun handleConnectIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("openchamber", ignoreCase = true)) {
            ConnectLinkParser.parse(data.toString())?.let { vm.submitLink(it) }
        }
    }
}

@Composable
private fun AppRoot(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.checkUpdate()
    }

    // Показываем сообщения из ViewModel.
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Box(Modifier.fillMaxSize()) {
        val profile = vm.activeProfile
        if (profile == null) {
            SetupScreen(vm, onOpen = { vm.connect(it) })
        } else {
            WebViewScreen(vm, profile, onExit = { vm.disconnect() })
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}
