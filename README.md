# Red Queen — Umbrella Corporation AI Hub

[![Release Build](https://github.com/Metalwolf05/Red-Queen-v2/actions/workflows/release.yml/badge.svg)](https://github.com/Metalwolf05/Red-Queen-v2/actions/workflows/release.yml)

Red Queen is an Android companion app paired with a desktop AI bridge server (Hermes). It delivers the Red Queen persona as a WebView-based AI assistant with persistent bridge monitoring, customizable notifications, and a polished dark-themed UI.

## Architecture

```
┌─────────────────────────────┐     HTTP/WebView     ┌──────────────────────────┐
│   Red Queen Android App     │ ◄──────────────────► │   Hermes Desktop Bridge  │
│                             │                      │   (hermes_server.py)     │
│  • WebView AI chat          │                      │                          │
│  • Bridge monitor service   │                      │  • Anthropic / Ollama    │
│  • Quick Settings tile      │                      │  • Telegram bot (opt.)   │
│  • Hive Settings            │                      │  • Flask REST API        │
└─────────────────────────────┘                      └──────────────────────────┘
```

## Prerequisites

| Tool | Version | Notes |
|------|---------|-------|
| Android Studio | Hedgehog+ (2023.1+) | Or any IDE with AGP 8.2 support |
| JDK | 17 | Included with Android Studio |
| Gradle | 8.2+ | Wrapper included (`gradlew`) |
| Android SDK | Platform 34 | Install via SDK Manager (`compileSdk = 34`) |
| Python | 3.10+ | For the Hermes desktop bridge |
| keytool | any | Bundled with JDK (for release signing) |

## Quick Start

```bash
# Clone the repository
git clone <repo-url>
cd RedQueenApp

# Debug build & install to connected device
./gradlew installDebug

# Or open in Android Studio and click Run ▶
```

### Hermes Desktop Bridge

The Android app communicates with a companion Python server (`hermes_server.py`) running on your desktop.

```bash
# From the project root
cp env.example .env
# Edit .env with your Anthropic API key or Ollama settings

pip install -r requirements_hermes.txt
python hermes_server.py
```

The server runs on `http://localhost:5000` by default. The Android app discovers it on the local network via the WebView bridge.

## Project Structure

```
RedQueenApp/
├── app/
│   ├── build.gradle.kts           # App module config + custom Gradle tasks
│   └── src/main/
│       ├── AndroidManifest.xml     # Permissions, activities, services
│       ├── java/com/umbrella/redqueen/
│       │   ├── MainActivity.kt              # WebView + AI chat UI
│       │   ├── SettingsActivity.kt          # Hive Settings (notification level, etc.)
│       │   ├── BridgeMonitorService.kt      # Foreground service for bridge health
│       │   ├── BridgeMonitorTileService.kt  # Quick Settings tile toggle
│       │   ├── HermesClient.kt              # SharedPreferences + API helpers
│       │   └── JavaScriptBridge.kt          # WebView JS ↔ Kotlin bridge
│       └── res/
│           ├── layout/                     # Activity & notification layouts
│           ├── drawable/                   # Icons, vectors, shapes
│           ├── xml/network_security_config.xml
│           └── values/                     # Strings, themes, colors
├── build.gradle.kts               # Root build file (plugins)
├── settings.gradle.kts            # Module includes
├── gradle.properties              # JVM & AndroidX flags
├── version.properties             # versionCode + versionName (auto-incremented)
├── keystore.properties            # Release signing config (git-ignored)
├── .github/workflows/release.yml  # CI pipeline for tagged releases
├── hermes_server.py               # Desktop bridge server
├── requirements_hermes.txt        # Python dependencies
├── env.example                    # Hermes environment template
└── .gitignore
```

## Features

### AI Chat (WebView)

The main interface is a full-screen WebView loading the Red Queen UI. JavaScript ↔ Kotlin communication happens through `JavaScriptBridge`, allowing native haptic feedback, settings access, and Hermes API calls.

### Bridge Monitor Service

A foreground service (`BridgeMonitorService`) pings the Hermes server every 30 seconds via OkHttp. It shows a persistent notification with:

- **Custom branded layout** — Red Queen dark theme with hexagon icon, red monospace title, and dynamic status dot
- **Dynamic status** — green dot (#00FF41) for "Hive Online", red (#FF4444) for "Hive Connection Lost"
- **Configurable importance** — choose between Silent (Low) and Normal (Default) in Hive Settings

### Quick Settings Tile

Toggle the bridge monitor directly from the notification shade. Pull down, swipe to the tile picker, and add the Red Queen tile. The tile syncs its active/inactive state with the service.

### Release Build System

Custom Gradle tasks in the `redqueen` group:

| Task | Description |
|------|-------------|
| `buildSignedRelease` | Full release: validate keystore → build APK + AAB → copy to `releases/` |
| `assembleSignedRelease` | APK-only signed build → copy to `releases/` |
| `validateReleaseKeystore` | Checks keystore exists & passwords are set (auto-runs before release builds) |
| `incrementVersionCode` | Bumps versionCode after build (guarantees unique codes per release) |

```bash
./gradlew buildSignedRelease     # Full APK + AAB
./gradlew assembleSignedRelease  # APK only
```

## Release Signing Setup

### Local Builds

1. Generate a keystore:
   ```bash
   keytool -genkey -v \
     -keystore redqueen-release.keystore \
     -alias redqueen \
     -keyalg RSA -keysize 2048 \
     -validity 10000 -storetype JKS
   ```

2. Copy `keystore.properties` from the template and fill in your credentials:
   ```properties
   storeFile=redqueen-release.keystore
   storePassword=your_store_password
   keyAlias=redqueen
   keyPassword=your_key_password
   ```

3. Both files (`keystore.properties` + `redqueen-release.keystore`) are git-ignored.

### CI/CD (GitHub Actions)

Pushing a tag starting with `v` (e.g., `v1.0.0`) triggers the release workflow:

1. Validates keystore & builds signed APK + AAB
2. Auto-increments versionCode
3. Uploads artifacts to the workflow run
4. Creates a GitHub Release with attached APK/AAB

**Required GitHub Secrets** (set in Repo → Settings → Secrets and variables → Actions):

| Secret | Value |
|--------|-------|
| `KEYSTORE_BASE64` | `base64 -w0 redqueen-release.keystore` |
| `KEYSTORE_PASSWORD` | Your keystore password |
| `KEY_ALIAS` | Key alias (default: `redqueen`) |
| `KEY_PASSWORD` | Your key password |

You can also trigger the workflow manually via **Actions → Release Build → Run workflow** with an optional version name override.

## Versioning

Version info lives in `version.properties`:

```properties
versionCode=1
versionName=1.0.0
```

- `versionCode` — auto-incremented before each release build (each release gets a unique code)
- `versionName` — update manually before tagging a release

```bash
# Edit version name, then tag
vim version.properties   # set versionName=1.2.0
git tag v1.2.0
git push origin v1.2.0   # triggers CI
```

## Tech Stack

| Layer | Technology |
|-------|-----------|
| Language | Kotlin 1.9.20 |
| Build | AGP 8.2.0, Gradle 8.2 |
| Min/Target SDK | 26 (Android 8.0) / 34 (Android 14) |
| HTTP | OkHttp 4.12.0 |
| Async | Kotlin Coroutines 1.7.3 |
| Architecture | ViewModel + Lifecycle KTX |
| UI | Material Design 1.10.0, WebView, ConstraintLayout |
| CI/CD | GitHub Actions |
| Python Server | Flask, Anthropic SDK, Ollama |

## License

Internal Umbrella Corporation project. All rights reserved.
