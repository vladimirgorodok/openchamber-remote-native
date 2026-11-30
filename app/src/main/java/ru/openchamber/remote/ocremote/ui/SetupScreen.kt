package ru.openchamber.remote.ocremote.ui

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import ru.openchamber.remote.ocremote.BuildConfig
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.data.OpenChamberClient
import ru.openchamber.remote.ocremote.data.ServerProfile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    vm: AppViewModel,
    onOpen: (ServerProfile) -> Unit,
) {
    var editing by remember { mutableStateOf<ServerProfile?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    // Открывает диалог добавления сервера, заполненный по ссылке из QR-кода.
    fun offerLink(url: String, label: String?) {
        editing = ServerProfile(
            id = java.util.UUID.randomUUID().toString(),
            name = label?.trim().takeUnless { it.isNullOrEmpty() } ?: ServerProfile.labelOf(url),
            url = url,
            password = "",
        )
        showDialog = true
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents.isNullOrBlank()) return@rememberLauncherForActivityResult
        val link = ConnectLinkParser.parse(contents)
        if (link != null) {
            offerLink(link.serverUrl, link.label)
        } else {
            vm.showMessage("Не удалось разобрать QR-код")
        }
    }

    // Ссылка, пришедшая из deep link openchamber://connect?...
    LaunchedEffect(vm.pendingLink) {
        vm.pendingLink?.let { link ->
            offerLink(link.serverUrl, link.label)
            vm.consumePendingLink()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OpenChamber Native") },
                actions = {
                    IconButton(onClick = { vm.checkUpdate(manual = true) }) {
                        Icon(Icons.Filled.SystemUpdate, contentDescription = "Проверить обновления")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Меню")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Проверить обновления") },
                                onClick = { menuOpen = false; vm.checkUpdate(manual = true) },
                                leadingIcon = { Icon(Icons.Filled.SystemUpdate, null) },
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
                Icon(Icons.Filled.Add, contentDescription = "Добавить сервер")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Нативный клиент OpenChamber", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Приложение подключается к серверу OpenChamber на планшете по " +
                                "локальной сети и открывает родной интерфейс: чаты сессий, " +
                                "файлы, проекты. Вход по паролю выполняется автоматически.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Баннер обновления
            val update = vm.updateInfo
            if (update != null) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Доступно обновление ${update.version}", style = MaterialTheme.typography.titleMedium)
                            if (update.notes.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    update.notes.take(400),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            if (vm.updateBusy) {
                                LinearProgressIndicator(
                                    progress = { vm.updateProgress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("Загрузка… ${vm.updateProgress}%", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { vm.downloadAndInstallUpdate() }) {
                                        Icon(Icons.Filled.SystemUpdate, null); Spacer(Modifier.width(6.dp)); Text("Скачать и установить")
                                    }
                                    TextButton(onClick = { vm.dismissUpdate() }) { Text("Позже") }
                                }
                            }
                        }
                    }
                }
            }

            // Поиск сервера
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (vm.scanning) vm.stopScan() else vm.startScan() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(if (vm.scanning) Icons.Filled.Refresh else Icons.Filled.Search, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (vm.scanning) "Остановить поиск" else "Найти в сети", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            scanLauncher.launch(
                                ScanOptions().apply {
                                    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    setPrompt("Наведите камеру на QR-код с планшета")
                                    setBeepEnabled(false)
                                    setOrientationLocked(false)
                                },
                            )
                        },
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, null)
                        Spacer(Modifier.width(8.dp))
                        Text("QR", maxLines = 1)
                    }
                }
                if (vm.scanning) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { vm.scanProgress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text("Идёт поиск… ${(vm.scanProgress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
            }

            // Найденные серверы
            if (vm.discovered.isNotEmpty()) {
                item { SectionTitle("Найдено в сети") }
                items(vm.discovered, key = { it }) { url ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(12.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Dns, null)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                url,
                                modifier = Modifier.weight(1f),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = {
                                val profile = ServerProfile(name = url, url = url, password = "")
                                editing = profile
                                showDialog = true
                            }) { Text("Добавить") }
                        }
                    }
                }
            }

            // Мои серверы
            item { SectionTitle("Мои серверы") }

            if (vm.profiles.isEmpty()) {
                item {
                    Text(
                        "Пока нет сохранённых серверов. Нажмите «+» или найдите сервер в сети.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(vm.profiles, key = { it.id }) { profile ->
                    ServerCard(
                        profile = profile,
                        onOpen = { vm.saveProfile(profile); onOpen(profile) },
                        onEdit = { editing = profile; showDialog = true },
                        onDelete = { vm.deleteProfile(profile) },
                    )
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Подсказка: на планшете запустите сервер так, чтобы он был виден в сети:\n" +
                        "openchamber serve --lan --port ${BuildConfig.DEFAULT_PORT} --ui-password ваш-пароль",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }

    if (showDialog) {
        ServerDialog(
            initial = editing,
            onDismiss = { showDialog = false },
            onSave = { p ->
                vm.saveProfile(p)
                showDialog = false
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun ServerCard(
    profile: ServerProfile,
    onOpen: () -> Unit,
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
                Text(
                    profile.url,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onOpen) { Icon(Icons.Filled.PlayArrow, contentDescription = "Открыть") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Ещё") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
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
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "http://") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый сервер" else "Сервер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Адрес") },
                    placeholder = { Text("192.168.43.5:${BuildConfig.DEFAULT_PORT}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Пароль веб-интерфейса") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (testResult != null) {
                    Text(testResult!!, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val normalized = ServerProfile.normalizeUrl(url)
                    if (!ServerProfile.looksValid(normalized)) {
                        testResult = "Укажите корректный адрес"
                        return@TextButton
                    }
                    onSave(
                        ServerProfile(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            name = name.ifBlank { normalized },
                            url = normalized,
                            password = password.trim(),
                        )
                    )
                },
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    testing = true
                    testResult = "Проверка…"
                    scope.launch {
                        val normalized = ServerProfile.normalizeUrl(url)
                        val r = OpenChamberClient.probe(normalized)
                        testResult = when (r) {
                            is OpenChamberClient.ProbeResult.OpenChamber ->
                                "OpenChamber найден (${if (r.authenticated) "без пароля" else "нужен вход"})"
                            OpenChamberClient.ProbeResult.NotOpenChamber ->
                                "Ответ есть, но это не OpenChamber"
                            OpenChamberClient.ProbeResult.Unreachable ->
                                "Сервер не отвечает"
                        }
                        testing = false
                    }
                },
                enabled = !testing,
            ) { Text("Проверить") }
        },
    )
}
