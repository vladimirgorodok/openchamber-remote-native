# OpenChamber Remote Native

Нативный Android-клиент для управления сервером OpenChamber. Jetpack Compose + Kotlin. Два режима: нативный чат и полный WebView-интерфейс сервера с возможностью переключения.

## Что делает

- Подключается к серверу OpenChamber по локальной сети (Wi-Fi / точка доступа)
- Автоматический вход по сохранённому паролю
- Поиск сервера в подсети (UDP/TCP сканирование)
- Сканирование QR-кода для быстрого подключения
- **Нативный чат** с историей сообщений, стримингом и markdown-рендерингом
- **WebView-режим** — полный интерфейс сервера с управлением расположением элементов, режимом ПК/телефон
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

## Архитектура (v0.3+)

Приложение работает в двух режимах, переключаемых на экране чата:
- **Нативный чат** — полный Compose UI для общения с сессиями
- **WebView** — полный интерфейс сервера OpenChamber с режимом ПК/телефон, автовходом и управлением расположением элементов

```
ru.openchamber.remote.ocremote
├── data/          # Сервисы: ProfileStore, ConnectLinkParser, Discovery, OpenChamberClient, OpenChamberApi
├── ui/            # Compose-экраны: SetupScreen, ChatView, SessionListView, WebViewScreen, Theme
├── ui/webview/    # WebViewScreen — полный интерфейс сервера
└── util/          # Утилиты: APK installer, URL opener, MarkdownRenderer
```

## API

Сервер OpenChmerce проксирует API OpenCode + свои маршруты:

| Маршрут | Описание |
|---------|----------|
| `GET /auth/session` | Проверка авторизации (200 = true, 401 = locked) |
| `POST /auth/session` | Вход по паролю → cookie `oc_ui_session_<port>` |
| `GET /api/session` | Список сессий |
| `POST /api/session/<id>/prompt` | Отправить запрос (стриминг) |
| `GET /api/event` | SSE-поток всех событий |
| `GET /api/fs/list` | Дерево файлов |
| `GET /api/pty` | Терминал (WebSocket) |

Полная документация: https://opencode.ai/docs/api

## Тестирование

Unit-тесты покрывают чистую логику без Android API:
- `SurfaceUrlTest` — работа с surface-флагами URL
- `ConnectLinkParserTest` — парсинг QR-ссылок (v2 base64, host:port, openchamber://connect)
- `UpdateCheckerTest` — сравнение версий semver
- `ServerProfileTest` — нормализация URL адресов

```bash
./gradlew testDebugUnitTest
```

## License

MIT
