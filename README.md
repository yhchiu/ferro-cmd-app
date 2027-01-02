English | [繁體中文](README.zh-TW.md)

# Ferro Commander

A dual-pane Android file manager built with Kotlin and Jetpack Compose. Stream videos, open large files, and browse ZIP archives directly over **Samba (SMB 2/3), SFTP, NFSv3, and FTP** without downloading them to your phone—paired with batch rename, multi-language UI, and a customizable Material 3 theme system.

Requires **Android 11 (API 30)** or later (targets Android 16 / API 36).

## Screenshots

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/browser-light.png" alt="Dual-pane file browser in Light Ferro Green theme" width="220" /><br />
      <sub>Dual-pane browser (Light · Ferro Green)</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/browser-dark-zh-tw.png" alt="File browser in Dark Ocean Blue theme (Traditional Chinese)" width="220" /><br />
      <sub>Dark mode · Ocean Blue (繁體中文)</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/settings-theme-light.png" alt="Settings with live theme preview" width="220" /><br />
      <sub>Settings &amp; live theme preview</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/settings-oled-zh-tw.png" alt="OLED Pure Black Violet theme in Settings" width="220" /><br />
      <sub>OLED Pure Black · Violet</sub>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/browser-dual-pane-wide.png" alt="Side-by-side dual-pane layout on wide screens (680dp+)" width="760" /><br />
  <sub>Side-by-side dual-pane layout on tablets and landscape screens (680 dp+)</sub>
</p>

## Features

### Zero-Download Network & Archive Streaming

Unlike most Android file managers that copy remote files into temporary local storage or spin up a local HTTP server, Ferro Commander streams remote files directly through **Android's native seekable proxy file descriptors (`openProxyFileDescriptor`)**:

- **Play & Open Directly Over the Network:** Open videos, audio, documents, and multi-gigabyte files from **Samba (SMB 2/3)**, **SFTP**, **NFSv3**, **`REST STREAM` FTP**, and even uncompressed (`Stored`) entries inside remote **ZIP / ZIP64** archives—feeling just like local files with no waiting for a full download.
- **True 64-Bit Random-Access Seeking:** Jump forward or backward on video timelines in external players, jump straight to the end of multi-gigabyte logs in the built-in paged UTF-8/Hex viewer, and read files inside massive remote ZIPs while transferring only the index and requested byte ranges.
- **Zero Local Space Overhead:** Streaming does not reserve local storage—even if your phone is too full to download a large video, **Open via stream** stays available. When an external app requires a local copy, **Download & open** is one tap away with a configurable size warning threshold.
- **Scoped, Revocable Access:** Each opened stream uses a short-lived, single-file, read-only URI that contains no credentials or server paths and is revoked immediately when you disconnect.
- **Goes On in the Background:** Read-ahead keeps playback smooth on slower links, short interruptions are bridged by connecting again, and playback, copies, and downloads continue while you use other apps—with a notification to stop them.

### Core Capabilities

- **Dual-Pane Browsing:** Independent A / B panes with swipe gestures on phones and automatic side-by-side split view on screens 680 dp and wider, each with its own navigation history and bookmarks.
- **Native Network Protocols:** Built-in **Samba (SMB 2/3)**, **SFTP** (password & OpenSSH/PEM private key), **FTP**, and **NFSv3** clients with Android Keystore AES-GCM credential encryption and optional biometric/screen-lock protection—no root or extra plugins required.
- **On-Demand ZIP Archives:** Browse ZIP and ZIP64 archives directly (including up to 3 nested `Stored` layers over network shares) without extracting first. Supports selective extraction, full extraction, ZIP creation, in-memory preview, and CRC integrity verification.
- **Power File Tools:** Multi-select with wildcard filtering and selection history, smart conflict resolution, file list export, built-in UTF-8 text editor (up to 1 MiB), paged UTF-8/Hex viewer for multi-gigabyte files, and a full-featured **Batch Rename** tool with live preview, EXIF dates, regex replace, presets, and undo.
- **Material 3 Theme System:** Independent appearance modes (**Follow system**, **Light**, **Dark**, **OLED pure black**) and color palettes (**Ferro Green**, **Ocean Blue**, **Graphite Gray**, **Violet**, **Amber Orange**, plus **Material You** dynamic colors on Android 12+) with live preview.
- **Multi-Language UI:** Supports **English**, **Traditional Chinese**, and **Simplified Chinese** with follow-system or independent per-app switching and locale-aware date, time, and size formatting.
- **Privacy First:** Works immediately in app-private space and over network shares without granting *All files access*; optional permission unlocks shared internal storage and mounted volumes.

## Installation

### Download from GitHub Releases (Recommended)

1. Open the [**GitHub Releases**](https://github.com/yhchiu/ferro-cmd-app/releases) page.
2. Download the latest signed `.apk` asset on your Android device (Android 11 / API 30 or newer).
3. Tap the downloaded APK and allow installation from your browser or files app when prompted.

> Want to compile from source instead? See [Building from Source](docs/building.md).

## Usage

- **Switch Panes & Locations:** Tap **A** or **B** at the top—or swipe horizontally across the file list on phones—to switch between panes. Pull down to refresh. Tap the active pane header or **Locations** in the bottom bar to switch between local storage, mounted volumes, or network shares.
- **Navigate & Bookmark:** Tap a folder to enter it and tap any breadcrumb segment to jump back. Tap the star icon to bookmark the current directory.
- **Select & Transfer:** Long-press an item or tap its leading icon to enter multi-select mode. Tap **Select all** to toggle selection, or open **Advanced selection** to match substrings or `*` wildcards (for example, `*.txt`, `IMG*2027*`) restricted to files, folders, or both. Choose **Copy** or **Move** to switch to the opposite pane, navigate to your destination, and tap **Paste here** (tap `×` to cancel and return).
- **Open & Stream Remote Files:** Tap a video, audio, or document on a connected Samba, SFTP, NFSv3, seekable FTP share, or `Stored` ZIP entry to open it directly via **Open via stream** in your favorite player or viewer without downloading the file first (or choose **Download & open** from the item's `⋮` menu if the receiving app needs a local copy).
- **Create, Edit & Compress:** Tap `+` to create a folder, create a blank file, or import via the system picker. Tap UTF-8 text files (up to 1 MiB) to edit in place or save as a new file. Multi-select items and open **More** to compress into a ZIP, generate a file list, or launch **Batch rename**. **Deleting items is permanent—there is no recycle bin.**
- **Views, Search & Settings:** Switch between list and grid views, sort by name/date/size/type, and run recursive filename or text-content searches. Open **More options (⋮) → Settings** to customize appearance mode, color theme, app language, hidden files, filename display lines (1–5), download warning threshold, share cache, and storage permissions.

## Documentation

Detailed user guides, developer references, and architecture notes are organized by topic under `docs/`:

| Topic | English | 繁體中文 |
| --- | --- | --- |
| Network Storage, Credentials & Streaming | [docs/network-storage.md](docs/network-storage.md) | [docs/zh-TW/network-storage.md](docs/zh-TW/network-storage.md) |
| ZIP Archives | [docs/zip-archives.md](docs/zip-archives.md) | [docs/zh-TW/zip-archives.md](docs/zh-TW/zip-archives.md) |
| Large Files, Paged Viewer & Space Management | [docs/large-files.md](docs/large-files.md) | [docs/zh-TW/large-files.md](docs/zh-TW/large-files.md) |
| Batch Rename | [docs/batch-rename.md](docs/batch-rename.md) | [docs/zh-TW/batch-rename.md](docs/zh-TW/batch-rename.md) |
| Themes & Localization | [docs/themes-and-localization.md](docs/themes-and-localization.md) | [docs/zh-TW/themes-and-localization.md](docs/zh-TW/themes-and-localization.md) |
| Storage Scopes, Permissions & Limitations | [docs/storage-and-permissions.md](docs/storage-and-permissions.md) | [docs/zh-TW/storage-and-permissions.md](docs/zh-TW/storage-and-permissions.md) |
| Building from Source | [docs/building.md](docs/building.md) | [docs/zh-TW/building.md](docs/zh-TW/building.md) |
| Testing & Integration Fixtures | [docs/testing.md](docs/testing.md) | [docs/zh-TW/testing.md](docs/zh-TW/testing.md) |
| Release Process & GitHub Actions | [docs/releasing.md](docs/releasing.md) | [docs/zh-TW/releasing.md](docs/zh-TW/releasing.md) |

- **Architecture Decision Records (ADRs):** [0001 Storage](docs/adr/0001-storage.md) · [0002 Archive VFS](docs/adr/0002-archive-vfs.md) · [0003 i18n & Errors](docs/adr/0003-i18n-and-errors.md) · [0004 Theme System](docs/adr/0004-theme-system.md)
- **Roadmap / Streaming TODO:** [TODO.md](TODO.md)

## License

Copyright (C) Yu-Hsiung Chiu

Ferro Commander is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License** as published by the Free Software Foundation, either **version 3** of the License, or (at your option) any later version.

See [LICENSE](LICENSE) for the full license text.
