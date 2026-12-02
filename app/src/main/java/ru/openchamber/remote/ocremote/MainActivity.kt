package ru.openchamber.remote.ocremote

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.ui.AppViewModel
import ru.openchamber.remote.ocremote.ui.BrowserHandoff
import ru.openchamber.remote.ocremote.ui.BrowserHandoffHost
import ru.openchamber.remote.ocremote.ui.OpenChamberTheme
import ru.openchamber.remote.ocremote.ui.chat.ChatMessage
import ru.openchamber.remote.ocremote.ui.chat.SessionModel
import ru.openchamber.remote.ocremote.ui.chat.ChatViewModel
import ru.openchamber.remote.ocremote.ui.webview.WebViewScreen
import ru.openchamber.remote.ocremote.util.FragType
import ru.openchamber.remote.ocremote.util.MdFence
import ru.openchamber.remote.ocremote.util.MdFragment
import ru.openchamber.remote.ocremote.util.parseInlineMarkdown
import ru.openchamber.remote.ocremote.util.splitFences

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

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
                        activeProfile == null -> ServerListScreen(vm, snackbar, onOpen = ::onServerOpen)

                        sessionCookie != null -> ChatFlow(
                            application, activeProfile!!.url, sessionCookie!!, snackbar,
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
    }

    /** Пользователь нажал «Открыть» сервер — запускаем логин. */
    private fun onServerOpen(profile: ru.openchamber.remote.ocremote.data.ServerProfile) {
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
// Server List Screen
// =============================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerListScreen(
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onOpen: (ru.openchamber.remote.ocremote.data.ServerProfile) -> Unit,
) {
    val profiles = vm.profiles
    var showDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ru.openchamber.remote.ocremote.data.ServerProfile?>(null) }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { c ->
            ConnectLinkParser.parse(c)?.let { link ->
                val p = ru.openchamber.remote.ocremote.data.ServerProfile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = link.label?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: ru.openchamber.remote.ocremote.data.ServerProfile.labelOf(link.serverUrl),
                    url = link.serverUrl,
                    password = "",
                )
                editing = p; showDialog = true
            }
        }
    }

    // Обработка deep link (openchamber://connect?...)
    LaunchedEffect(vm.pendingLink) {
        vm.pendingLink?.let { link ->
            val p = ru.openchamber.remote.ocremote.data.ServerProfile(
                id = java.util.UUID.randomUUID().toString(),
                name = link.label?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: ru.openchamber.remote.ocremote.data.ServerProfile.labelOf(link.serverUrl),
                url = link.serverUrl,
                password = "",
            )
            editing = p
            showDialog = true
            vm.consumePendingLink()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenChamber Native") },
                actions = {
                    IconButton(onClick = { vm.checkUpdate(manual = true) }) {
                        Icon(Icons.Filled.Refresh, "Проверить обновления")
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
            // Баннер с инструкцией
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Подключитесь к серверу OpenChamber на планшете",
                             style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text("openchamber serve --lan --port ${BuildConfig.DEFAULT_PORT} --ui-password пароль",
                             style = MaterialTheme.typography.bodySmall,
                             color = MaterialTheme.colorScheme.onSurfaceVariant,
                             fontFamily = FontFamily.Monospace)
                    }
                }
            }

            // Кнопки поиска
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

            // Прогресс сканирования
            if (vm.scanning) {
                item {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        LinearProgressIndicator(progress = { vm.scanProgress }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text("Поиск… ${(vm.scanProgress * 100).toInt()}%",
                             style = MaterialTheme.typography.bodySmall,
                             color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Найденные в сети серверы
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
                                val p = ru.openchamber.remote.ocremote.data.ServerProfile(
                                    id = java.util.UUID.randomUUID().toString(),
                                    name = url, url = url, password = "")
                                editing = p; showDialog = true
                            }) { Text("Добавить") }
                        }
                    }
                }
            }

            // Список серверов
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
    profile: ru.openchamber.remote.ocremote.data.ServerProfile,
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
    initial: ru.openchamber.remote.ocremote.data.ServerProfile?,
    onDismiss: () -> Unit,
    onSave: (ru.openchamber.remote.ocremote.data.ServerProfile) -> Unit,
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
                val n = ru.openchamber.remote.ocremote.data.ServerProfile.normalizeUrl(url)
                if (ru.openchamber.remote.ocremote.data.ServerProfile.looksValid(n)) {
                    onSave(ru.openchamber.remote.ocremote.data.ServerProfile(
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

// =============================================
// Chat Flow — единый экран сессий и чата
// =============================================

@Composable
fun ChatFlow(appRef: Application, serverUrl: String, sessionCookie: String, snackbar: SnackbarHostState) {
    val chatVm = remember(serverUrl, sessionCookie) {
        ChatViewModel(appRef, serverUrl, sessionCookie)
    }
    val sessionId by chatVm.sessionId.collectAsStateWithLifecycle()
    var showChat by remember(sessionId) { mutableStateOf(sessionId != null) }
    var showWebView by remember { mutableStateOf(false) }

    if (showWebView) {
        WebViewScreen(
            context = appRef,
            serverUrl = serverUrl,
            sessionCookie = sessionCookie,
            snackbar = snackbar,
            onBack = { showWebView = false },
        )
    } else if (showChat && sessionId != null) {
        ChatView(
            chatVm, snackbar,
            onBack = { showChat = false },
            onOpenWebView = { showWebView = true },
            onOpenBrowser = {
                BrowserHandoff.request(
                    appRef,
                    ru.openchamber.remote.ocremote.data.SurfaceUrl.apply(serverUrl, true),
                )
            },
        )
    } else {
        SessionListView(chatVm, snackbar)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionListView(viewModel: ChatViewModel, snackbar: SnackbarHostState) {
    val sessions by viewModel.sessionsList.collectAsStateWithLifecycle()
    val loading by viewModel.isLoadingSessions.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it)
            viewModel.setError(null)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Сессии") }, actions = {
                IconButton(onClick = { viewModel.loadSessionsList() }) {
                    Icon(Icons.Filled.Refresh, "Обновить")
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.createSessionOnServer() }) {
                Icon(Icons.Filled.Add, "Новая сессия")
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading && sessions.isEmpty() -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }

                sessions.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Сессий пока нет",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Нажмите «+», чтобы создать сессию.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(sessions) { s ->
                            SessionItem(s, onClick = { viewModel.selectSession(s.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionItem(session: SessionModel, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(session.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (session.directory.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(session.directory, style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatView(viewModel: ChatViewModel, snackbar: SnackbarHostState, onBack: () -> Unit, onOpenWebView: () -> Unit, onOpenBrowser: () -> Unit) {
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streaming by viewModel.isStreaming.collectAsStateWithLifecycle()
    val loading by viewModel.isLoadingHistory.collectAsStateWithLifecycle()
    val sending by viewModel.isSending.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Автоскролл к последнему сообщению при изменении списка.
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    LaunchedEffect(viewModel.error.value) {
        viewModel.error.value?.let { msg ->
            snackbar.showSnackbar(msg)
            viewModel.setError(null)
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Чат") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        }, actions = {
            IconButton(onClick = onOpenBrowser) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, "Открыть в браузере")
            }
            IconButton(onClick = onOpenWebView) {
                Icon(Icons.Filled.SwapHoriz, "Открыть в WebView")
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isEmpty() && !loading) {
                    item {
                        Box(Modifier.fillMaxWidth(), Alignment.Center) {
                            Text("Отправьте сообщение", style = MaterialTheme.typography.bodyMedium,
                                 color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(messages) { msg -> MessageBubble(msg, isUser = msg.role == "user") }
                if (loading) item { CircularProgressIndicator(Modifier.padding(16.dp)) }
            }
            if (streaming) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(it, color = MaterialTheme.colorScheme.onErrorContainer,
                         modifier = Modifier.padding(8.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Сообщение...") },
                    maxLines = 4,
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (input.isNotBlank()) {
                        viewModel.sendPrompt(input)
                        input = ""
                    }
                }, enabled = input.isNotBlank() && !sending) {
                    Icon(Icons.Filled.Send, "Отправить")
                }
            }
        }
    }
}

// =============================================
// Message Bubble
// =============================================

@Composable
private fun MessageBubble(msg: ChatMessage, isUser: Boolean) {
    val content = msg.content.ifEmpty { "(пустое)" }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                              else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                if (isUser) "Вы" else "Ассистент",
                style = MaterialTheme.typography.labelSmall,
                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                          else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )

            // Разделяем на код-блоки и текст, рендерим последовательно
            val fences = splitFences(content)
            for (fence in fences) {
                if (fence.isCode) {
                    renderCodeBlock(fence)
                } else {
                    renderInlineContent(fence.content)
                }
            }

            msg.reasoning?.let {
                Spacer(Modifier.height(4.dp))
                Text(reasoningEmoji + " $it", style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant, fontStyle = FontStyle.Italic)
            }
            if (msg.toolCalls.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    msg.toolCalls.map { it.name }.joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

// Текстовый эмодзи, чтобы не сломать компиляцию
private val reasoningEmoji by lazy { "\uD83D\uDCAD" }

@Composable
private fun renderCodeBlock(fence: MdFence) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(8.dp)) {
            if (fence.lang.isNotBlank()) {
                Text(fence.lang, style = MaterialTheme.typography.labelSmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant,
                     modifier = Modifier.padding(bottom = 2.dp))
            }
            Text(fence.content, style = MaterialTheme.typography.bodyMedium,
                 fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun renderInlineContent(text: String) {
    val fragments = parseInlineMarkdown(text)
    for (frag in fragments) {
        when (frag.type) {
            FragType.TEXT -> Text(frag.content, style = MaterialTheme.typography.bodyMedium)
            FragType.BOLD -> Text(frag.content, style = MaterialTheme.typography.bodyMedium,
                                  fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            FragType.ITALIC -> Text(frag.content, style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic)
            FragType.CODE -> Text(frag.content, style = MaterialTheme.typography.bodyMedium,
                                  fontFamily = FontFamily.Monospace)
            FragType.STRIKETHROUGH -> Text(frag.content, style = MaterialTheme.typography.bodyMedium,
                                           color = androidx.compose.ui.graphics.Color(0xFF888888))
            else -> Text(frag.content, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
