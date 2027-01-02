English | [繁體中文](zh-TW/testing.md)

# Testing & Integration Fixtures

## What Runs Automatically

[`check.yml`](../.github/workflows/check.yml) runs all of this for every push to `master`, every pull request and every branch named `check/…`, unless only documents have changed. A newer push to the same branch stops the older run.

| Job | Commands |
| --- | --- |
| Unit tests and lint | `./gradlew testDebugUnitTest testPreviewUnitTest lintDebug` |
| Large files and servers | `tools/with-test-servers.sh ./gradlew serverTest largeFileTest` |
| Android 30 and Android 36 | `tools/with-test-servers.sh tools/device-tests.sh` |
| Minified app | `tools/with-test-servers.sh tools/preview-tests.sh` |

The [release workflow](releasing.md) tries the minified app as well and publishes only if that works.

## Unit Tests & Lint

```sh
./gradlew testDebugUnitTest lintDebug
```

- **Unit tests** need neither a network nor a device. They cover cross-source transfers, conflict decisions, cancellation, recursive search, advanced selection, file list export, ZIP security/boundary checks, text editing, offsets beyond 4 GiB, limits of memory and storage, files that change while they are read, stream grants, reading ahead, reconnecting, structured `ErrorCode` mapping (`ErrorMappingTest`), localization guard checks (`LocalizationGuardTest`: zero hardcoded CJK strings in `app/src/main/java` and full key/placeholder parity across `en`, `zh-Hant`, and `zh-Hans`), Material 3 theme resolution (`ThemeEngineTest`), and JSON theme round-trip serialization (`ThemeJsonCodecTest`).
- **Lint** enforces `MissingTranslation` and `MissingDefaultResource` as build-failing errors.

## Test Servers

`tools/with-test-servers.sh COMMAND` needs Docker. It starts [a container](../tools/test-servers) with the servers below, runs the command and removes the container again. The servers listen on `127.0.0.1` only. The account `tester` and its password are public test values.

| Server | Ports |
| --- | --- |
| Samba: SMB 3, at most SMB 2.1, everything encrypted | 1446, 1447, 1448 |
| OpenSSH with a password, with private keys | 2222, 2622 to 2624 |
| FTP with and without `REST`, `MLST` and `MLSD` | 2121 and 2122, 2120. Data: 23000 to 23029, 23100 to 23129, 24000 to 24029 |
| FTP without `MLST` and `MLSD` that allows a client only two connections | 2123. Data: 25000 to 25029 |
| FTP that sends only one file at a time | 2124. Data: 26000 to 26029 |
| NFSv3: rpcbind, NFS, mountd | 1111, 2049, 20048 |
| Password of `tester` for device tests | 2625 |

They share sparse files that take almost no room: a film of 5 GiB whose second half stands behind 4 GiB, a ZIP of 20 GiB with a log of 5 GiB, a file of 6 GiB that says at some places where they are, and a folder with 200,000 long names. [fixtures.py](../tools/test-servers/fixtures.py) describes them.

## Large Files and Servers

```sh
tools/with-test-servers.sh ./gradlew serverTest largeFileTest
```

- **`serverTest`** reads, sends and plays back against the real servers: places on both sides of 2, 4 and 5 GiB, jumps, several readers at once, interrupted connections that have to come back, and files that change meanwhile. It counts the bytes, requests and connections that a stream takes.
- **`largeFileTest`** copies, searches, verifies, extracts and views files of several GiB with a heap of 64 MiB.

Without the servers these tests are skipped, except in CI, where they fail.

## Device Tests

```sh
tools/with-test-servers.sh tools/device-tests.sh
```

Use a clean phone-sized emulator with **All files access left revoked** (default state) so Private space flows are exercised accurately. The tests create and delete files. The script forwards the ports with `adb reverse`, installs the app, and fails if a test is skipped that should run.

- Compose tests cover dual-pane gestures, sorting, selection history, file list generation, cross-pane paste, filename conflicts, deletion confirmation, text editing, ZIP round-trips, settings persistence, theme/OLED switching, live language switching without losing dual-pane state, and logins, bookmarks and removal of connections.
- `PlaybackTest` opens a film of each kind of server, and one inside a ZIP, from the file list in [a small player](../player) that uses Android's `MediaPlayer`. It checks that pictures appear, jumps to three places, pauses, counts what is transferred, takes the network away for five seconds, and disconnects while the film plays. One film goes on after the app has been closed. A file that the player cannot use has to be offered as a download. The player is no part of the app.
- `BackgroundTest` checks when the service for streams starts and ends, and that the app finds its connections again after its screen was closed.
- `TransferTest` copies the film of 5 GiB from Samba while the screen is turned, sent to the background and closed, and compares the checksum. It also cancels from the notification, leaves a question open while the app is in the background, and lets the time run out that Android 15 and later allow. Nothing unfinished may be left. It needs 5.5 GB of free space.
- `StreamFilesTest` opens and closes streams many times and checks that no thread or descriptor is left.

`./gradlew :app:connectedDebugAndroidTest` runs only what needs no server. All device tests resolve UI labels via Android string resources and core `ErrorCode` values, so they pass under English (`en`), Traditional Chinese (`zh-Hant`), and Simplified Chinese (`zh-Hans`).

To run one class, add its name:

```sh
tools/with-test-servers.sh tools/device-tests.sh \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.ferro.commander.PlaybackTest
```

`SavedLoginTest` also has three parts that need a screen lock and a person. Run them one after another with `-e lockPhase create`, `-e lockPhase cancel`, and `-e lockPhase restart` (force-stopping the app between phases) to verify biometric/credential prompt completion, cancellation, and post-restart unlock.

## Minified App

```sh
tools/with-test-servers.sh tools/preview-tests.sh
```

This operates the `preview` build from outside, which is a release apart from its signature. R8 removes and renames code there, and the libraries for Samba and SSH look some of theirs up by name. The test connects to Samba and SFTP, views the end of the log in the ZIP of 20 GiB, plays the film, also in the background for longer than Android waits before it freezes an app, disconnects, and signs in with an encrypted Ed25519 key. The device has to be in English and, for the key, without a file picker of its own, as in the `aosp_atd` system images. The script clears everything the app has saved on it.

## Reading a ZIP on a Server

`RemoteZipTest` forbids sequential full-archive reads and counts exact SMB payload bytes returned while listing and opening `Samples/Tiny.txt` in the ~512 MiB `Library.zip` (on Android 11 against a 536,879,811 B archive: 325 B for the index and 101 B to read the text file; 3,984 B total including SMB framing over loopback).

## What Is Not Tested

Physical phones, third-party players such as VLC, real NAS devices, Wi-Fi and mobile networks, and hours of playback with the screen off. [A list for a phone](plans/20270102_streaming-reliability/device-trial.md) (Traditional Chinese) covers these.

## Verification Records

- [Connections & Credentials Verification](plans/20261231_connections/verification.md)
- [Large Files & Archives Verification](plans/20261231_large-files/verification.md)
- [Large Files & Streaming Tests](plans/20270102_large-file-tests/verification.md)
- [Streaming & Background Transfers](plans/20270102_streaming-reliability/verification.md)
- [i18n, Themes & Settings Verification](plans/20270101_i18n/verification.md)

---

Back to [README](../README.md) · Related: [Building from Source](building.md)
