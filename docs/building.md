English | [繁體中文](zh-TW/building.md)

# Building from Source

End users are encouraged to download prebuilt APKs from [GitHub Releases](https://github.com/yhchiu/ferro-cmd-app/releases). Follow this guide if you want to compile Ferro Commander yourself.

## Prerequisites

- **JDK 17**
- **Android SDK Platform 36** (Android 16)
- **Android SDK Build-Tools 35.0.0**
- `ANDROID_HOME` configured in your environment (or open the project in Android Studio)

The included Gradle Wrapper (`./gradlew`) downloads the pinned Gradle distribution automatically.

## Clone the Repository

```sh
git clone https://github.com/yhchiu/ferro-cmd-app.git
cd ferro-cmd-app
```

## Build Variants

### Debug Build

```sh
./gradlew assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

Install onto a connected device or emulator:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Preview Build (R8 Optimized + Resource Shrinking)

```sh
./gradlew assemblePreview
```

Output APK: `app/build/outputs/apk/preview/app-preview.apk`

The `preview` build applies the same R8 minification and resource shrinking as `release`, signed with your environment's debug keystore for easy sideloading. Because debug keys differ across build machines, export any files stored in **Private space** before uninstalling an APK signed with a different key.

### Release Build

```sh
./gradlew assembleRelease
```

Provide signing credentials via environment variables (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) to generate a signed APK, or use the automated GitHub Actions workflow. See [Release Process & GitHub Actions](releasing.md) for full details.

## Build Performance & Memory Notes

`gradle.properties` uses conservative defaults (`-Xmx1024m`, single worker) so builds stay within tight memory budgets. On machines with plenty of RAM, you can override them per invocation without modifying tracked files:

```sh
./gradlew -Dorg.gradle.jvmargs=-Xmx4096m --max-workers=4 assembleDebug
```

## Verification & Architecture

- Unit tests, lint, Compose instrumented tests, and optional network/ZIP integration fixtures: see [Testing & Verification](testing.md).
- Architecture Decision Records:
  - [ADR 0001 — Storage Source Isolation](adr/0001-storage.md) (Traditional Chinese)
  - [ADR 0002 — Overlayable Storage & On-Demand Reading](adr/0002-archive-vfs.md) (Traditional Chinese)
  - [ADR 0003 — Localization, Error Codes & UiText](adr/0003-i18n-and-errors.md) (Traditional Chinese)
  - [ADR 0004 — Material 3 Theme System & Extensibility](adr/0004-theme-system.md) (Traditional Chinese)
  - [ADR 0005 — Reconnecting and Login Data in Memory](adr/0005-connection-lifecycle.md) (Traditional Chinese)
  - [ADR 0006 — Playback and Transfers Without a Screen](adr/0006-background-work.md) (Traditional Chinese)

---

Back to [README](../README.md) · Next: [Testing & Verification](testing.md)
