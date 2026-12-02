# OpenChamber Remote Native

Android-пульт для сервера OpenChamber. Jetpack Compose + Kotlin.

Приложение подключается к серверу OpenChamber на планшете по локальной сети,
выполняет вход и открывает **полный веб-интерфейс** сервера во встроенном WebView
(или во внешнем браузере). Плюс — нативная функция, которой нет у браузера:
**уведомление, когда агент закончил задачу**.

## Что делает

- Поиск сервера в подсети (UDP/TCP сканирование)
- Сканирование QR-кода для быстрого подключения
- Автоматический вход по паролю (cookie помнит сессию)
- **WebView-интерфейс** OpenChamber: режим ПК/телефон, автовход, вложения, камера/микрофон
- **Открыть в браузере** — на случай, если удобнее системный браузер (например, для PWA:
  «Добавить на главный экран»)
- **Уведомления о завершении задач** — фоновый сервис опрашивает сервер и присылает
  push, когда агент закончил ответ в любой сессии
- Автообновление из GitHub Releases

## Установка

APK-файлы публикуются в [GitHub Releases](https://github.com/vladimirgorodok/openchamber-remote-native/releases).

### Сборка вручную

```bash
# Debug
./gradlew assembleDebug

# Release (нужен keystore в keystore.properties)
./gradlew assembleRelease
```

Требуется: JDK 17+, Android SDK 35, build-tools 35.0.0.

### CI

При каждом push на `main` собирается debug-APK и архивируется как артефакт.
При создании тега `v*` собирается release-APK и публикуется в GitHub Release.

## Устройство

```
ru.openchamber.remote.ocremote
├── data/          # ProfileStore, ConnectLinkParser, Discovery, OpenChamberClient,
│                  # OpenChamberApi, ActiveSessionStore, SurfaceUrl, UpdateChecker
├── notify/        # AgentWatchService — фоновое наблюдение за завершением задач
├── ui/            # AppViewModel, BrowserHandoff, Theme
├── ui/webview/    # WebViewScreen — полный интерфейс сервера
└── util/          # APK installer, URL opener
```

### Уведомления о завершении

`AgentWatchService` — foreground-сервис (`dataSync`). Раз в несколько секунд он
читает `/api/session` и последнее сообщение каждой сессии. Завершение определяется
по `time.completed > 0` у assistant-сообщения: как только ответ перешёл в
«завершён», приходит одно уведомление. Включается/выключается кнопкой в шапке
списка серверов. Нужны разрешения `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_DATA_SYNC`.

## API

Сервер OpenChamber проксирует API OpenCode + свои маршруты:

| Маршрут | Описание |
|---------|----------|
| `GET /auth/session` | Проверка авторизации (200 = true, 401 = locked) |
| `POST /auth/session` | Вход по паролю → cookie `oc_ui_session_<port>` |
| `GET /api/session` | Список сессий |
| `POST /api/session/<id>/prompt` | Отправить запрос (стриминг) |
| `GET /api/session/<id>/message` | Сообщения сессии (`time.completed` у assistant) |
| `GET /api/event` | SSE-поток всех событий |
