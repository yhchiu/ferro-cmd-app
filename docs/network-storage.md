English | [繁體中文](zh-TW/network-storage.md)

# Network Storage, Credentials & Remote Streaming

Ferro Commander connects directly to **Samba (SMB 2/3)**, **SFTP**, **FTP**, and **NFSv3** servers so you can transfer, browse, edit, archive, and stream files alongside local device storage.

<p align="center">
  <img src="screenshots/locations-remote.png" alt="Storage locations and network protocols" width="280" />
</p>

## Credentials & Security

- When adding a Samba, FTP, or SFTP connection, **Remember password** is off by default. Connection profiles and bookmarks are still preserved; credentials are only stored or updated after a successful login that confirms directory listing works.
- **SFTP authentication** supports both password and private key login. Tap **Import private key** to load an OpenSSH or PEM file (up to 128 KiB) via the system file picker. RSA, ECDSA, Ed25519, and passphrase-encrypted keys are supported. Enter a passphrase if the key is encrypted; authentication failure aborts the connection.
- **Remember private key** and **Remember passphrase** can be toggled independently. When reconnecting, fields marked *"Leave blank to keep existing"* do not need to be re-entered. Uncheck an option and reconnect successfully to remove that stored credential. Private keys cannot be exported back out of the app—keep a secure backup of your original key file.
- Stored secrets are encrypted per connection using AES-GCM keys managed by **Android Keystore**. You can enable **Unlock with biometrics or screen lock** to require strong biometric or device-credential authentication when saving and accessing secrets (requires a device screen lock). If a keystore key becomes invalidated, clear saved credentials from the location's `⋮` menu and re-enter them.
- **Clear saved credentials** keeps the connection profile and active session intact. Use **Disconnect** to end an active session. **Remove connection** deletes the profile, its saved credentials, and associated bookmarks.
- **While connected, the login stays in memory**, also if it is not remembered, so that the app can connect again by itself after an interruption. It is never written to disk and is cleared when you disconnect, remove the connection, or close the app. If the server refuses it or its host key differs, the app does not try again. Playback, copies from the server, and folder listings then continue where they were, provided the file still has the same size and modification time. Uploads, renames, and deletions are not repeated and report the error. See [ADR 0005](adr/0005-connection-lifecycle.md) (Traditional Chinese).

## Samba (SMB 2 / 3)

1. Select the pane you want to use and open **Locations** → **Add Samba connection**.
2. Enter the host or IP address, port (default `445`), and share name separately. For example, to browse `smb://nas.example/Documents/Reports`, set host to `nas.example` and share to `Documents`, then navigate into `Reports` after connecting.
3. Enter your username, password, and optional domain, or enable **Guest login** if the server allows guest access. Optionally give the connection a display name, then tap **Connect**.
4. Open local storage or another share in the opposite pane to copy, move, and resolve filename conflicts in either direction. Search, text editing, ZIP creation, batch rename, and permanent deletion respect server permissions.

Both panes can share an active connection. Saved profiles store the host, port, share, display name, and login identity in app-private preferences (passwords are never saved unless opted in). From **Locations**, tap `⋮` next to a connection to edit credentials, disconnect, or remove it. Disconnected bookmarks automatically prompt you to reconnect.

- Built on [SMBJ](https://github.com/hierynomus/smbj) supporting SMB 2 and SMB 3.
- Authenticated sessions require SMB signing and never silently fall back to guest access. Guest mode uses the Guest login, and an anonymous login where an SMB 2 server does not know it.
- SMB signing protects message integrity, not transport encryption—use a trusted network or VPN. SMB 3 shares and servers that require encryption are encrypted; all others are not.
- Manual share entry is required; LAN discovery, SMB 1, DFS referrals, and Kerberos are not supported.
- Using Samba does **not** require Android's *All files access* permission.

## SFTP, FTP & NFSv3

Open **Locations** and choose the protocol to add. Enter host, port, and starting path separately using absolute paths (for example, `/data`).

| Protocol | Default TCP Port | Setup & Limitations |
| --- | --- | --- |
| **SFTP** | `22` | Password or private key login, default path `/`. On first connection, verify the SHA-256 host key fingerprint with your administrator over a trusted channel before tapping **Trust & connect**. |
| **FTP** | `21` | Passive mode, binary transfers, and UTF-8 filenames; authenticated or anonymous login. Server passive data ports must be reachable. |
| **NFSv3** | `2049` | Specify server export path, UID, and GID (default `1000`). Leave mount port blank to query `mountd` via TCP `111`, or enter it manually. |

> **Security notice:** Both **FTP** and **NFSv3** are unencrypted, and FTP sends passwords in plaintext. Use them only on trusted networks or over a VPN. NFSv3 sends numeric identity via `AUTH_SYS`; the server must allow connections from non-privileged source ports (no root required on Android).

### Protocol Implementation Details

- **SFTP** uses [SSHJ](https://github.com/hierynomus/sshj) with Bouncy Castle for private key parsing. Saved SHA-256 fingerprints are pinned per host and port; a fingerprint mismatch aborts the connection until you verify the key rotation and recreate the endpoint. Supports ECDSA, RSA SHA-2, and Ed25519 host keys with ECDH SHA-2 key exchange.
- **FTP** uses [Apache Commons Net](https://commons.apache.org/proper/commons-net/). Positional streaming and direct ZIP browsing require the server to advertise `REST STREAM`; otherwise copy the ZIP locally first. A stream keeps up to two places of a file open, for example for picture and sound. A jump to elsewhere starts a new passive data connection, so actual network traffic may exceed the bytes read. Uploads write to a temporary file on a separate data session and rename on completion. FTPS is not yet supported.
- **NFSv3** implements a TCP subset of [RFC 1813](https://www.rfc-editor.org/rfc/rfc1813) and [ONC RPC](https://www.rfc-editor.org/rfc/rfc5531). NFSv4, UDP, and Kerberos are not supported.
- In-place file overwrite is enabled on NFSv3 and SFTP servers supporting OpenSSH POSIX rename; on FTP or SFTP servers without that extension, use **Save as**.
- Avoid copying a folder into itself or a subdirectory across two connections pointing to the same underlying filesystem, and avoid concurrent renames from other clients.

## Opening Remote Files & Streaming

When opening a seekable remote file or a `Stored` entry inside a ZIP with another app, Ferro Commander streams bytes on demand over a read-only file descriptor by default. Media files and items exceeding the download warning threshold offer **Open via stream**, **Download & open**, and **Cancel**. `Deflate` ZIP entries extract only the selected file to private cache.

- **Reading ahead:** When a file is read from one place on, the next parts are requested in advance, so that a distant server does not slow playback down as much. They stay in memory only, at most **4 MiB** per file and **24 MiB** for all files together. FTP uses one or two connections per file instead.
- **Without a screen:** Playback goes on while you use other apps or after you have closed Ferro Commander. A [notification](storage-and-permissions.md#notifications--work-in-the-background) shows the file and stops it. The connections are closed once nothing is read any more and no screen is open.
- **Interruptions:** After a short interruption the app connects again and reading goes on. A read waits for up to 30 seconds, then the other app gets an error. If the file has changed in the meantime, reading stops with a message instead of mixing two versions.
- **Access ends** when you disconnect or remove the connection, tap **Stop** in the notification, or 30 minutes after the other app has read the file last. Up to 16 files can be open at once. A message gives the reason.
- **If the other app has no use for a stream**, that is, it does not open the file or closes it right away, Ferro Commander asks on your return whether to download the file and open it. You can also choose **Download & open** from the item's `⋮` menu at any time.
- Configure the threshold in **Settings → Download warning threshold** (integer MB, default **100 MB**; set to `0` to always ask). Multi-file sharing evaluates total combined size (`1 MB = 1,048,576 bytes`).
- Before downloading, available space on the cache disk is checked; if space is insufficient, downloading is disabled until you free space and tap **Check again**. Seekable streaming does not reserve full file space.
- Downloaded copies are placed in the private cache `exports` folder with a **2 GiB** cumulative cap. Incomplete copies and items older than 24 hours are cleaned automatically on startup and before new downloads, or manually via **Settings → Share cache**. Wait until the receiving app finishes reading before clearing cache manually.
- What is still open: see [TODO.md](../TODO.md).

---

Back to [README](../README.md) · Related: [ZIP Archives](zip-archives.md) · [Architecture ADR 0001](adr/0001-storage.md) · [ADR 0002](adr/0002-archive-vfs.md) · [ADR 0005](adr/0005-connection-lifecycle.md) · [ADR 0006](adr/0006-background-work.md)
