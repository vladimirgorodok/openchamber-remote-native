package ru.openchamber.remote.ocremote

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.data.ServerProfile
import ru.openchamber.remote.ocremote.ui.AppViewModel
import ru.openchamber.remote.ocremote.ui.BrowserHandoff
import ru.openchamber.remote.ocremote.ui.BrowserHandoffHost
import ru.openchamber.remote.ocremote.ui.OpenChamberTheme
import ru.openchamber.remote.ocremote.ui.webview.WebViewScreen

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* не блокируем */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleConnectIntent(intent)
        setContent {
            OpenChamberTheme {
                val snackbar = remember { SnackbarHostState() }

                LaunchedEffect(Unit) { vm.checkUpdate() }

                LaunchedEffect(vm.message) {
                    vm.message?.let { msg ->
                        snackbar.showSnackbar(msg)
                        vm.consumeMessage()
                    }
                }

                val activeProfile by vm.activeProfile.collectAsStateWithLifecycle()
                val sessionCookie by vm.sessionCookie.collectAsStateWithLifecycle()

                Box(Modifier.fillMaxSize()) {
                    when {
                        activeProfile == null ->
                            ServerListScreen(vm, snackbar, onOpen = ::onServerOpen)

                        sessionCookie != null -> WebViewScreen(
                            context = application,
                            serverUrl = activeProfile!!.url,
                            sessionCookie = sessionCookie!!,
                            snackbar = snackbar,
                            onBack = { vm.disconnect() },
                        )

                        else -> PasswordDialog(
                            serverName = activeProfile!!.name.ifBlank { activeProfile!!.url },
                            initial = activeProfile!!.password,
                            onCancel = { vm.disconnect() },
                            onSubmit = { vm.doLogin(it) },
                        )
                    }
                    SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
                }
                BrowserHandoffHost()
            }
        }
        maybeRequestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        // Повторно запрашиваем разрешение, если пользователь включил уведомления.
        maybeRequestNotificationPermission()
    }

    private fun maybeRequestNotificationPermission() {
        if (!vm.agentNotifications) return
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val granted = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    /** Пользователь нажал «Открыть» сервер — запускаем логин. */
    private fun onServerOpen(profile: ServerProfile) {
        vm.connect(profile)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.handleIntent(intent)
    }

    private fun handleConnectIntent(intent: Intent?) {
        intent?.data?.let { uri ->
            if (uri.scheme.equals("openchamber", ignoreCase = true)) {
                ConnectLinkParser.parse(uri.toString())?.let(vm::submitLink)
            }
        }
    }
}

// =============================================
// Server List Screen (лаунчер)
// =============================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerListScreen(
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onOpen: (ServerProfile) -> Unit,
) {
    val profiles = vm.profiles
    var showDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerProfile?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { c ->
            ConnectLinkParser.parse(c)?.let { link ->
                editing = ServerProfile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = link.label?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: ServerProfile.labelOf(link.serverUrl),
                    url = link.serverUrl,
                    password = "",
                )
                showDialog = true
            }
        }
    }

    // Обработка deep link (openchamber://connect?...)
    LaunchedEffect(vm.pendingLink) {
        vm.pendingLink?.let { link ->
            editing = ServerProfile(
                id = java.util.UUID.randomUUID().toString(),
                name = link.label?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: ServerProfile.labelOf(link.serverUrl),
                url = link.serverUrl,
                password = "",
            )
            showDialog = true
            vm.consumePendingLink()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenChamber Native") },
                actions = {
                    IconButton(onClick = {
                        vm.updateAgentNotifications(!vm.agentNotifications)
                    }) {
                        Icon(
                            if (vm.agentNotifications) Icons.Filled.NotificationsActive
                            else Icons.Filled.NotificationsOff,
                            contentDescription = if (vm.agentNotifications)
                                "Уведомления включены" else "Уведомления выключены",
                        )
                    }
                    IconButton(onClick = { vm.checkUpdate(manual = true) }) {
                        Icon(Icons.Filled.Refresh, "Проверить обновления")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, "Меню")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (vm.agentNotifications)
                                            "Уведомления о завершении: вкл"
                                        else "Уведомления о завершении: выкл"
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    vm.updateAgentNotifications(!vm.agentNotifications)
                                },
                                leadingIcon = {
                                    Icon(
                                        if (vm.agentNotifications) Icons.Filled.NotificationsActive
                                        else Icons.Filled.NotificationsOff,
                                        null,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Версия ${BuildConfig.VERSION_NAME}") },
                                onClick = { menuOpen = false },
                                enabled = false,
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = null; showDialog = true }) {
                Icon(Icons.Filled.Add, "Добавить сервер")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Пульт для планшета", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Подключается к серверу OpenChamber и открывает его интерфейс — " +
                                "с автоматическим входом. Включите уведомления, чтобы узнать, " +
                                "когда агент закончит задачу.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "openchamber serve --lan --port ${BuildConfig.DEFAULT_PORT} --ui-password пароль",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (vm.scanning) vm.stopScan() else vm.startScan() }, modifier = Modifier.weight(1f)) {
                        Icon(if (vm.scanning) Icons.Filled.Refresh else Icons.Filled.Search, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (vm.scanning) "Остановить" else "В сети")
                    }
                    OutlinedButton(onClick = {
                        scanLauncher.launch(ScanOptions().apply {
                            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            setPrompt("QR-код с планшета")
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                        })
                    }) {
                        Icon(Icons.Filled.QrCodeScanner, null)
                        Spacer(Modifier.width(8.dp))
                        Text("QR")
                    }
                }
            }

            if (vm.scanning) {
                item {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        LinearProgressIndicator(progress = { vm.scanProgress }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Поиск… ${(vm.scanProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (vm.discovered.isNotEmpty()) {
                item {
                    Text("Найдено в сети",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp))
                }
                items(vm.discovered) { url ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(url, modifier = Modifier.weight(1f),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = {
                                editing = ServerProfile(
                                    id = java.util.UUID.randomUUID().toString(),
                                    name = url, url = url, password = "")
                                showDialog = true
                            }) { Text("Добавить") }
                        }
                    }
                }
            }

            if (profiles.isEmpty()) {
                item {
                    Text("Нет сохранённых серверов.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(profiles) { p ->
                    ServerCardItem(
                        p,
                        onOpen = { onOpen(p) },
                        onOpenBrowser = {
                            BrowserHandoff.request(
                                vm.getApplication<Application>(),
                                ru.openchamber.remote.ocremote.data.SurfaceUrl.apply(p.url, true),
                            )
                        },
                        onEdit = { editing = p; showDialog = true },
                        onDelete = { vm.deleteProfile(p) },
                    )
                }
            }
        }
    }

    if (showDialog) {
        ServerDialog(
            editing,
            onDismiss = { showDialog = false },
            onSave = { vm.saveProfile(it); showDialog = false },
        )
    }
}

@Composable
private fun ServerCardItem(
    profile: ServerProfile,
    onOpen: () -> Unit,
    onOpenBrowser: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(profile.name.ifBlank { profile.url }, style = MaterialTheme.typography.titleMedium)
                Text(profile.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onOpen) { Icon(Icons.Filled.PlayArrow, "Открыть") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Открыть в браузере") },
                        onClick = { menu = false; onOpenBrowser() },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Изменить") },
                        onClick = { menu = false; onEdit() },
                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Удалить") },
                        onClick = { menu = false; onDelete() },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerDialog(
    initial: ServerProfile?,
    onDismiss: () -> Unit,
    onSave: (ServerProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url ?: "http://") }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый сервер" else "Сервер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text("Название") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Адрес") },
                    placeholder = { Text("${BuildConfig.DEFAULT_PORT}") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = password, onValueChange = { password = it },
                    label = { Text("Пароль веб-интерфейса") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = ServerProfile.normalizeUrl(url)
                if (ServerProfile.looksValid(n)) {
                    onSave(ServerProfile(
                        id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.ifBlank { n },
                        url = n,
                        password = password.trim(),
                    ))
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

// =============================================
// Password Dialog
// =============================================

@Composable
fun PasswordDialog(
    serverName: String,
    initial: String,
    onCancel: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var pw by remember { mutableStateOf(initial) }
    var submitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Вход на $serverName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Введите пароль веб-интерфейса OpenChamber.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pw,
                    onValueChange = { if (!submitting) pw = it },
                    label = { Text("Пароль") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !submitting,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (pw.isNotBlank() && !submitting) { submitting = true; onSubmit(pw) } },
                enabled = pw.isNotBlank() && !submitting,
            ) { Text("Войти") }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !submitting) { Text("Отмена") } },
    )
}
