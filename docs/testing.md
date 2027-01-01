English | [繁體中文](zh-TW/testing.md)

# Testing & Integration Fixtures

## Unit Tests & Lint

```sh
./gradlew testDebugUnitTest lintDebug
./gradlew testPreviewUnitTest lintPreview
```

- **Unit tests** cover cross-source transfers, conflict decisions, cancellation, recursive search, advanced selection, file list export, ZIP security/boundary checks, text editing, structured `ErrorCode` mapping (`ErrorMappingTest`), localization guard checks (`LocalizationGuardTest`: zero hardcoded CJK strings in `app/src/main/java` and full key/placeholder parity across `en`, `zh-Hant`, and `zh-Hans`), Material 3 theme resolution (`ThemeEngineTest`), and JSON theme round-trip serialization (`ThemeJsonCodecTest`).
- **Lint** enforces `MissingTranslation` and `MissingDefaultResource` as build-failing errors.

## Instrumented Compose Tests

```sh
./gradlew connectedDebugAndroidTest
```

Run against a clean phone-sized emulator with **All files access left revoked** (default state) so Private space flows are exercised accurately. Compose tests cover dual-pane gestures, sorting, selection history, file list generation, cross-pane paste, filename conflicts, deletion confirmation, text editing, ZIP round-trips, settings persistence, theme/OLED switching, and live language switching without losing dual-pane state.

All instrumented tests resolve UI labels via Android string resources and core `ErrorCode` values, so the full suite passes under English (`en`), Traditional Chinese (`zh-Hant`), and Simplified Chinese (`zh-Hans`). Tests that require external protocol servers skip automatically via `Assume.assumeTrue` unless their instrumentation arguments are supplied.

## Optional Samba Integration Tests

Use isolated test shares and a clean emulator (tests create and delete files):

1. Create a writable guest share named `Public` and a writable share named `Files` accessible only to test user `tester` with a freshly generated ephemeral password.
2. Forward the emulator's loopback ports to the isolated server via `adb reverse`.
3. Install both `app-debug.apk` and `app-debug-androidTest.apk`, and forward device TCP `2625` via `adb reverse` to an isolated in-memory password fixture service. Each request sends a 1-byte length prefix followed by 1–128 printable non-whitespace ASCII password bytes (keep test passwords strictly in memory—never in files, command lines, or logs).
4. Run `SmbIntegrationTest` and `SmbBrowserTest` via `AndroidJUnitRunner` passing `-e smbPort <port>`. Coverage includes authenticated and guest login, streaming transfers, cancellation, collision guards, read-only shares, bookmark reconnection, and connection removal.
5. Also test the R8-minified `preview` APK against a real share to verify runtime-reflected SMB event handlers survive minification.

## Optional NFSv3, FTP & SFTP Integration Tests

In an isolated environment, place `Library.zip` (generated below) in a writable `/srv/storage` directory for test user `tester`. Point FTP root there (also enabling read-only anonymous login), enable OpenSSH SFTP password login, and export `/srv/storage` via NFSv3 for UID/GID `1000`. Use `adb reverse` to forward emulator ports `2121` (FTP), `2222` (SSH), `1111` (rpcbind), `2049` (shared mountd/NFS), plus all FTP passive data ports.

Provide the ephemeral `tester` password over TCP `2625`, then run each test **individually** with `-e networkFixture true`:

- `NetworkIntegrationTest#ftp`
- `NetworkIntegrationTest#sftp`
- `NetworkIntegrationTest#nfs`
- `NetworkBrowserTest#browseNetworkLocationsAndConfirmFirstSftpConnection`

When Samba (`1446`), FTP, and SFTP fixtures are all running, add `-e rememberedPasswords true` and run `NetworkBrowserTest#rememberAndForgetPasswordsOnAllThreeProtocols`. Auto-accepting host key prompts is intended strictly for isolated test servers.

All three protocols also test seeking and authorization revocation via Android proxy file descriptors. You can additionally run an anonymous FTP server without `REST`, `MLST`, or `MLSD` containing `Library.zip` and `Example.txt` (content `Ferro Commander`, no trailing newline) and run `NetworkIntegrationTest#ftpWithoutRestartOrMachineListings` with `-e basicFtpPort <port>` to verify legacy `LIST` parsing, sequential downloads, and refusal to download whole ZIP archives on open.

## Optional OpenSSH Private Key Tests

On an isolated Linux test VM with OpenSSH, OpenSSL, Python `cryptography`, and a clean emulator with Debug and AndroidTest APKs installed (requires `root`, a root-owned directory hierarchy not writable by others for `sshd` chroot, an existing `nobody` user, and `/run/sshd`):

```sh
for port in 2622 2623 2624; do adb reverse tcp:$port tcp:$port; done
python3 tools/ssh_key_fixture.py adb shell am instrument -w -e sshKeyFixture true \
  -e class dev.ferro.commander.SftpKeyTest,dev.ferro.commander.SavedLoginTest \
  dev.ferro.commander.test/androidx.test.runner.AndroidJUnitRunner
```

Two read-only SFTP servers with distinct host keys run while private keys are served strictly in memory. You can also run `SavedLoginTest` three times with `-e lockPhase create`, `-e lockPhase cancel`, and `-e lockPhase restart` (force-stopping the app between phases) on a screen-locked device to verify biometric/credential prompt completion, cancellation, and post-restart unlock.

## Large ZIP Read Measurement

Run [tools/create_zip_fixture.py](../tools/create_zip_fixture.py) in an empty directory to generate a ~512 MiB `Library.zip` (small text files first, large `Stored` payload after) and place it in the root of your test `Public` SMB share. Assuming port `1446` is forwarded:

```sh
adb shell am instrument -w -e zipPort 1446 \
  -e class dev.ferro.commander.RemoteZipTest \
  dev.ferro.commander.test/androidx.test.runner.AndroidJUnitRunner
```

`RemoteZipTest` forbids sequential full-archive reads and counts exact SMB payload bytes returned while listing and opening `Samples/Tiny.txt` (on Android 11 against a 536,879,811 B archive: 325 B for the index and 101 B to read the text file; 3,984 B total including SMB framing over loopback).

Pass the same `-e zipPort` to `ArchiveOpenTest` and `ArchiveBrowserTest` to verify non-contiguous `Stored` reads, single-entry `Deflate` staging, image previews, extraction cancellation, and pane interactions.

On a Linux filesystem supporting sparse files and 64-bit zlib, run [tools/create_big_zip.py](../tools/create_big_zip.py) directly inside the test share to create a 20 GiB sparse ZIP64 `Big.zip` containing a 5 GiB `Stored` log file (do not copy across filesystems that expand sparse files). Place it alongside `Library.zip` and pass both `-e zipPort` and `-e largeZipPort` to `ArchiveBrowserTest` and `LargeFileTest` to test jumping to EOF, backward seeks, hex mode, cross-process proxy FD sharing, revocation, and disconnect handling.

## Verification Records

- [Connections & Credentials Verification](plans/20261231_connections/verification.md)
- [Large Files & Archives Verification](plans/20261231_large-files/verification.md)
- [i18n, Themes & Settings Verification](plans/20270101_i18n/verification.md)

---

Back to [README](../README.md) · Related: [Building from Source](building.md)
