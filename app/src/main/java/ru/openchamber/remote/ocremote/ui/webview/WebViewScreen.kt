package ru.openchamber.remote.ocremote.ui.webview

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
// LinearProgressIndicator is from material3
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.json.JSONObject
import ru.openchamber.remote.ocremote.BuildConfig
import ru.openchamber.remote.ocremote.data.OpenChamberClient
import ru.openchamber.remote.ocremote.data.SurfaceUrl
import ru.openchamber.remote.ocremote.ui.OpenChamberTheme
import ru.openchamber.remote.ocremote.ui.BrowserHandoff
import ru.openchamber.remote.ocremote.util.Util

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val DESKTOP_VIEWPORT_JS = """
(function () {
  var want = 'width=1280, maximum-scale=5, user-scalable=yes';
  function apply() {
    try {
      var head = document.head || document.getElementsByTagName('head')[0];
      if (!head) return false;
      var meta = head.querySelector("meta[name='viewport']");
      if (!meta) {
        meta = document.createElement('meta');
        meta.setAttribute('name', 'viewport');
        head.appendChild(meta);
      }
      if (meta.getAttribute('content') !== want) {
        meta.setAttribute('content', want);
        window.dispatchEvent(new Event('resize'));
      }
      return true;
    } catch (e) { return false; }
  }
  if (window.__ocrViewportTimer) return;
  apply();
  var tries = 0;
  window.__ocrViewportTimer = setInterval(function () {
    apply();
    if (++tries > 10) {
      clearInterval(window.__ocrViewportTimer);
      window.__ocrViewportTimer = null;
    }
  }, 400);
})();
"""

private fun userAgentFor(desktop: Boolean, defaultUa: String): String =
    (if (desktop) DESKTOP_UA else defaultUa) + " OpenChamberNative/" + BuildConfig.VERSION_NAME

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebViewScreen(
    context: Context,
    serverUrl: String,
    sessionCookie: String,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    var progress by remember { mutableStateOf(0) }
    var sessionReady by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var desktopMode by remember { mutableStateOf(false) }

    // Парольная форма
    var askPassword by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var loginBusy by remember { mutableStateOf(false) }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cb = pendingFile
        pendingFile = null
        cb?.onReceiveValue(parseFileResult(result))
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    val defaultUserAgent = remember { WebSettings.getDefaultUserAgent(context) }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = false
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                javaScriptCanOpenWindowsAutomatically = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = userAgentFor(desktopMode, defaultUserAgent)
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val host = request.url.host
                    val serverHost = runCatching { Uri.parse(serverUrl).host }.getOrNull()
                    return if (host != null && serverHost != null && host != serverHost) {
                        Util.openUrl(context, request.url.toString())
                        true
                    } else {
                        false
                    }
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (desktopMode) view.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    if (desktopMode) view.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress = newProgress
                }

                override fun onShowFileChooser(
                    view: WebView,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: WebChromeClient.FileChooserParams,
                ): Boolean {
                    pendingFile?.onReceiveValue(null)
                    pendingFile = filePathCallback
                    return try {
                        val intent = fileChooserParams.createIntent()
                        fileLauncher.launch(Intent.createChooser(intent, "Выбрать файл"))
                        true
                    } catch (t: Throwable) {
                        pendingFile = null
                        false
                    }
                }

                override fun onPermissionRequest(request: PermissionRequest) {
                    val needed = mutableListOf<String>()
                    if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                        needed.add(Manifest.permission.RECORD_AUDIO)
                    }
                    if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                        needed.add(Manifest.permission.CAMERA)
                    }
                    if (needed.isNotEmpty()) {
                        permissionLauncher.launch(needed.toTypedArray())
                    }
                    request.grant(request.resources)
                }
            }
            setDownloadListener { url, _, _, _, _ ->
                Util.openUrl(context, url)
            }
        }
    }

    // Проверка сессии: инжект cookie, проверяем валидность.
    LaunchedEffect(Unit) {
        if (sessionCookie.isNotBlank()) {
            runCatching {
                OpenChamberClient.injectCookie(serverUrl, sessionCookie)
            }
            val valid = runCatching { OpenChamberClient.hasValidSession(serverUrl) }.getOrNull() ?: false
            if (!valid) {
                askPassword = true
            }
        } else {
            askPassword = true
        }
        sessionReady = true
    }

    // Загрузка URL при готовности или смене режима ПК.
    LaunchedEffect(sessionReady, desktopMode) {
        if (!sessionReady) return@LaunchedEffect
        webView.settings.userAgentString = userAgentFor(desktopMode, defaultUserAgent)
        val currentUrl = webView.url ?: serverUrl
        webView.loadUrl(SurfaceUrl.apply(currentUrl, desktopMode))
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFile?.onReceiveValue(null)
            pendingFile = null
            webView.destroy()
        }
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onBack()
    }

    OpenChamberTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text(serverUrl) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            desktopMode = !desktopMode
                        }) {
                            Icon(
                                imageVector = if (desktopMode) Icons.Filled.DesktopWindows else Icons.Filled.Smartphone,
                                contentDescription = if (desktopMode) "Телефонный режим" else "Режим ПК",
                            )
                        }
                        IconButton(onClick = {
                            webView.loadUrl(SurfaceUrl.apply(webView.url ?: serverUrl, desktopMode))
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Обновить")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Меню")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (desktopMode) "Режим ПК: включён" else "Режим ПК: выключен") },
                                    onClick = { menuOpen = false; desktopMode = !desktopMode },
                                    leadingIcon = {
                                        Icon(
                                            if (desktopMode) Icons.Filled.DesktopWindows else Icons.Filled.Smartphone,
                                            null,
                                        )
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Открыть в браузере") },
                                    onClick = {
                                        menuOpen = false
                                        BrowserHandoff.request(
                                            context,
                                            SurfaceUrl.apply(serverUrl, desktopMode),
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Filled.OpenInNew, null) },
                                )
                            }
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
                AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                if (progress < 100) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                    )
                }
                if (!sessionReady) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }

    if (askPassword) {
        WebViewPasswordDialog(
            serverUrl = serverUrl,
            value = passwordInput,
            error = passwordError,
            busy = loginBusy,
            onValueChange = { passwordInput = it; passwordError = null },
            onSubmit = {
                if (passwordInput.isNotBlank() && !loginBusy) {
                    loginBusy = true
                    scope.launch {
                        when (val r = OpenChamberClient.login(serverUrl, passwordInput)) {
                            is OpenChamberClient.LoginResult.Success -> {
                                r.cookie?.let { OpenChamberClient.injectCookie(serverUrl, it) }
                                askPassword = false
                                sessionReady = false
                            }
                            is OpenChamberClient.LoginResult.NoPasswordNeeded -> {
                                askPassword = false
                                sessionReady = false
                            }
                            is OpenChamberClient.LoginResult.Unauthorized ->
                                passwordError = r.message ?: "Неверный пароль"
                            is OpenChamberClient.LoginResult.Failed ->
                                passwordError = r.message
                        }
                        loginBusy = false
                    }
                }
            },
            onLater = { askPassword = false; sessionReady = false },
        )
    }
}

@Composable
private fun WebViewPasswordDialog(
    serverUrl: String,
    value: String,
    error: String?,
    busy: Boolean,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onLater: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onLater() },
        title = { Text("Пароль веб-интерфейса") },
        text = {
            Column {
                Text(
                    "Сервер $serverUrl защищён паролем. Введите пароль — приложение " +
                        "сохранит его и дальше будет входить автоматически.",
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = { Text("Пароль") },
                    singleLine = true,
                    enabled = !busy,
                    isError = error != null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSubmit, enabled = !busy && value.isNotBlank()) {
                Text(if (busy) "Вход…" else "Войти")
            }
        },
        dismissButton = {
            TextButton(onClick = onLater, enabled = !busy) { Text("Позже") }
        },
    )
}

private fun parseFileResult(result: ActivityResult): Array<Uri>? {
    if (result.resultCode != Activity.RESULT_OK) return null
    val data = result.data ?: return null
    data.clipData?.let { clip ->
        return Array(clip.itemCount) { clip.getItemAt(it).uri }
    }
    data.data?.let { return arrayOf(it) }
    return null
}
