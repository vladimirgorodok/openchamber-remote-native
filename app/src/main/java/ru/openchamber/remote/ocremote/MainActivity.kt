package ru.openchamber.remote.ocremote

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.openchamber.remote.ocremote.data.ConnectLinkParser
import ru.openchamber.remote.ocremote.ui.AppViewModel
import ru.openchamber.remote.ocremote.ui.OpenChamberTheme
import ru.openchamber.remote.ocremote.ui.SetupScreen
import ru.openchamber.remote.ocremote.ui.chat.ChatMessage
import ru.openchamber.remote.ocremote.ui.chat.SessionModel
import ru.openchamber.remote.ocremote.ui.chat.ChatViewModel

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    // Храним URL текущего сервера для передачи в ChatViewModel при recreation.
    private var currentServerUrl = ""
    private var currentVmKey = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleConnectIntent(intent)
        setContent {
            OpenChamberTheme {
                val profile = vm.activeProfile
                val snackbar = remember { SnackbarHostState() }

                LaunchedEffect(Unit) { vm.checkUpdate() }

                LaunchedEffect(vm.message) {
                    vm.message?.let { msg ->
                        snackbar.showSnackbar(msg)
                        vm.consumeMessage()
                    }
                }

                Box(Modifier.fillMaxSize()) {
                    if (profile == null) {
                        SetupScreen(vm, onOpen = { vm.connect(it) })
                    } else {
                        LaunchedEffect(profile.id) {
                            currentServerUrl = profile.url
                            currentVmKey++
                        }
                        val chatVm = remember(currentVmKey) {
                            ChatViewModel(application, currentServerUrl, "")
                        }
                        SessionListScreen(
                            viewModel = chatVm,
                            onSessionClick = { s -> chatVm.selectSession(s.id) },
                            onCreateNew = { chatVm.loadSessionsList() },
                        )
                    }
                    SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleConnectIntent(intent)
    }

    private fun handleConnectIntent(intent: Intent?) {
        intent?.data?.let { data ->
            if (data.scheme.equals("openchamber", ignoreCase = true)) {
                ConnectLinkParser.parse(data.toString())?.let(vm::submitLink)
            }
        }
    }
}

// =============================================
// Session List Screen
// =============================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionListScreen(viewModel: ChatViewModel,
                      onSessionClick: (SessionModel) -> Unit,
                      onCreateNew: () -> Unit) {
    val sessions by viewModel.sessionsList.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Сессии") },
                actions = {
                    IconButton(onClick = onCreateNew) {
                        Icon(Icons.Filled.Add, "Новая сессия")
                    }
                },
            )
        },
    ) { padding ->
        if (sessions.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Нет сессий", style = MaterialTheme.typography.bodyLarge,
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding),
                       contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                       verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sessions) { session ->
                    SessionCard(session, onClick = { onSessionClick(session) })
                }
            }
        }
    }
}

@Composable
private fun SessionCard(session: SessionModel, onClick: () -> Unit) {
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

// =============================================
// Chat Screen
// =============================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel, onBack: () -> Unit) {
    val sessionId by viewModel.sessionId.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streaming by viewModel.isStreaming.collectAsStateWithLifecycle()
    val loading by viewModel.isLoadingHistory.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var inputText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = sessionId?.let { "Чат #$it" } ?: "Чат") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(modifier = Modifier.weight(1f),
                       contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                       verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (messages.isEmpty() && !loading) {
                    item {
                        Box(Modifier.fillMaxWidth(), Alignment.Center) {
                            Text("Отправьте сообщение", style = MaterialTheme.typography.bodyMedium,
                                 color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(messages) { msg ->
                    MessageBubble(msg, isUser = msg.role == "user")
                }
                if (loading) {
                    item {
                        Box(Modifier.fillMaxWidth(), Alignment.Center) {
                            CircularProgressIndicator(Modifier.padding(16.dp))
                        }
                    }
                }
            }

            if (streaming) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (error != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(error!!, color = MaterialTheme.colorScheme.onErrorContainer,
                         modifier = Modifier.padding(8.dp))
                }
            }

            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = inputText, onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Сообщение...") }, maxLines = 4,
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { if (inputText.isNotBlank()) { viewModel.sendPrompt(inputText); inputText = "" } },
                    enabled = inputText.isNotBlank(),
                ) { Icon(Icons.Filled.Send, "Отправить") }
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage, isUser: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                             else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(if (isUser) "Вы" else "Ассистент",
                 style = MaterialTheme.typography.labelSmall,
                 color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                          else MaterialTheme.colorScheme.onSurfaceVariant,
                 modifier = Modifier.padding(bottom = 4.dp))
            Text(msg.content.ifEmpty { "(пустое)" },
                 style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
            if (!msg.reasoning.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("💭 ${msg.reasoning}", style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant, fontStyle = FontStyle.Italic)
            }
            if (msg.toolCalls.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(msg.toolCalls.map { it.name }.joinToString(", "),
                     style = MaterialTheme.typography.labelSmall,
                     color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}
