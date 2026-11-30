package ru.openchamber.remote.ocremote.ui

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
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import ru.openchamber.remote.ocremote.BuildConfig
import ru.openchamber.remote.ocremote.data.ServerProfile
import ru.openchamber.remote.ocremote.data.SurfaceUrl
import ru.openchamber.remote.ocremote.util.Util

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebViewScreen(
    vm: AppViewModel,
    profile: ServerProfile,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var progress by remember { mutableStateOf(0) }
    var sessionReady by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val fileLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result: ActivityResult ->
        val cb = pendingFile
        pendingFile = null
        cb?.onReceiveValue(parseFileResult(result))
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { /* результат применяется браузером при следующем запросе */ }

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
                userAgentString = userAgentFor(vm.desktopMode, defaultUserAgent)
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val host = request.url.host
                    val serverHost = runCatching { Uri.parse(profile.url).host }.getOrNull()
                    // Внешние ссылки открываем в системном браузере.
                    return if (host != null && serverHost != null && host != serverHost) {
                        Util.openUrl(context, request.url.toString())
                        true
                    } else {
                        false
                    }
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (vm.desktopMode) view.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    if (vm.desktopMode) view.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress = newProgress
                }

                override fun onShowFileChooser(
                    view: WebView,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams,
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

    // Готовим сессию (проверяем cookie / входим по паролю) и только потом открываем интерфейс.
    LaunchedEffect(profile.id) {
        when (val r = vm.ensureSession(profile)) {
            is AppViewModel.SessionResult.Ok -> Unit
            is AppViewModel.SessionResult.NeedsPassword -> {
                vm.showMessage("Сервер просит пароль веб-интерфейса")
            }
            is AppViewModel.SessionResult.Error -> snackbar.showSnackbar(r.message)
        }
        sessionReady = true
    }

    // Загружаем интерфейс; смена режима ПК/телефон тоже перезагружает его.
    LaunchedEffect(sessionReady, profile.id, vm.desktopMode) {
        if (!sessionReady) return@LaunchedEffect
        webView.settings.userAgentString = userAgentFor(vm.desktopMode, defaultUserAgent)
        webView.loadUrl(SurfaceUrl.apply(webView.url ?: profile.url, vm.desktopMode))
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFile?.onReceiveValue(null)
            pendingFile = null
            webView.destroy()
        }
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onExit()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(profile.name.ifBlank { profile.url }, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { if (webView.canGoBack()) webView.goBack() else onExit() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val next = !vm.desktopMode
                        vm.updateDesktopMode(next)
                        scope.launch {
                            snackbar.showSnackbar(if (next) "Режим ПК" else "Телефонный режим")
                        }
                    }) {
                        Icon(
                            imageVector = if (vm.desktopMode) Icons.Filled.Smartphone else Icons.Filled.DesktopWindows,
                            contentDescription = if (vm.desktopMode) {
                                "Включить телефонный режим"
                            } else {
                                "Включить режим ПК"
                            },
                        )
                    }
                    IconButton(onClick = {
                        webView.loadUrl(SurfaceUrl.apply(webView.url ?: profile.url, vm.desktopMode))
                    }) { Icon(Icons.Filled.Refresh, contentDescription = "Обновить") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Меню")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (vm.desktopMode) "Режим ПК: включён" else "Режим ПК: выключен") },
                                onClick = { menuOpen = false; vm.updateDesktopMode(!vm.desktopMode) },
                                leadingIcon = {
                                    Icon(
                                        if (vm.desktopMode) Icons.Filled.DesktopWindows else Icons.Filled.Smartphone,
                                        null,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Сменить сервер") },
                                onClick = { menuOpen = false; onExit() },
                                leadingIcon = { Icon(Icons.Filled.SwapHoriz, null) },
                            )
                            DropdownMenuItem(
                                text = { Text("Открыть в браузере") },
                                onClick = { menuOpen = false; Util.openUrl(context, profile.url) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                            )
                            DropdownMenuItem(
                                text = { Text("Проверить обновления") },
                                onClick = { menuOpen = false; vm.checkUpdate(manual = true) },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (!sessionReady || progress < 100) {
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

private fun parseFileResult(result: ActivityResult): Array<Uri>? {
    if (result.resultCode != Activity.RESULT_OK) return null
    val data = result.data ?: return null
    data.clipData?.let { clip ->
        return Array(clip.itemCount) { clip.getItemAt(it).uri }
    }
    data.data?.let { return arrayOf(it) }
    return null
}

/** Настольный User-Agent — как «версия для ПК» в мобильном браузере. */
private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** Подпись приложения в User-Agent (видна в журналах сервера). */
private fun userAgentFor(desktop: Boolean, defaultUa: String): String =
    (if (desktop) DESKTOP_UA else defaultUa) + " OpenChamberNative/" + BuildConfig.VERSION_NAME

/**
 * В режиме ПК растягивает вьюпорт до ширины настольного экрана и разрешает
 * масштабирование. OpenChamber выбирает раскладку по `window.innerWidth`
 * (порог ~1024 px), поэтому одного User-Agent недостаточно.
 *
 * Скрипт идемпотентен и несколько раз перепроверяет мета-тег: интерфейс может
 * перерисовать его при старте.
 */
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
    } catch (e) {
      return false;
    }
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
