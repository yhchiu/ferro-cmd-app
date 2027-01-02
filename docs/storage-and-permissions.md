English | [繁體中文](zh-TW/storage-and-permissions.md)

# Storage Scopes, Permissions & Limitations

## Private Space (No Permission Required)

Ferro Commander works out of the box without granting *All files access*:

- You can manage files in the app's **Private space**, import files via the system picker, browse ZIP archives, and connect to remote Samba, SFTP, FTP, and NFSv3 servers.
- **Important:** Android permanently deletes **Private space** when you uninstall Ferro Commander or clear its app data. Always move files you want to keep to shared storage or a remote server.

## Shared Storage & All Files Access

Tap **Allow file access** (from **Locations** or **Settings → Storage & permissions**) to open Android's system permission page and grant *All files access* (`MANAGE_EXTERNAL_STORAGE`):

- Once granted, Ferro Commander can browse and manage internal shared storage and mounted external storage volumes.
- Android continues to restrict access to other apps' private directories (`Android/data`, `Android/obb`) according to platform storage rules.
- If distributing on Google Play, note that `MANAGE_EXTERNAL_STORAGE` requires Google Play's [All files access declaration and review](https://developer.android.com/training/data-storage/manage-all-files).
- Opening or sharing a file with another app grants read-only access strictly to the selected item URI.

## Notifications & Work in the Background

- While another app reads a file through Ferro Commander, or an operation takes longer than two seconds, a notification shows what is going on and has a button to stop or cancel it. Playback, copies, and downloads then go on while you use other apps, turn the screen off, or close Ferro Commander.
- Android 13 and later ask once whether the app may show notifications, when there is something to show for the first time. Everything works the same without them; you only see less.
- If a copy has to ask something while you are in another app, a notification says so. The copy waits until you come back and decide.
- Android 15 and later let an app copy in the background for at most six hours within 24 hours. After that the operation is cancelled, unfinished files are removed, and a message gives the reason. Playback has no such limit.
- Some manufacturers end apps in the background more strictly than Android itself. If that happens, exclude Ferro Commander from battery optimization in the system settings.

| Permission | Used for |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Connections to your servers, and trying again as soon as there is a network |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Reading a file for another app, such as a video player, without a screen |
| `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK` | Finishing copies and downloads without a screen |
| `POST_NOTIFICATIONS` | The notifications above (optional) |
| `USE_BIOMETRIC` | Unlocking saved credentials (optional) |
| `MANAGE_EXTERNAL_STORAGE` | Shared storage (optional, see above) |

Google Play asks for a description of the `SPECIAL_USE` service. [The manifest](../app/src/main/AndroidManifest.xml) contains one.

## Operational Limitations

- **Permanent deletion:** Deleting local or remote items removes them immediately—there is **no recycle bin or trash**.
- **Transfers:** They can be cancelled at any time; items already copied or moved are kept. Jobs do not resume by themselves if the process is killed, for example by **Force stop** or a restart of the phone.
- **Storage abstraction:** See [ADR 0001](adr/0001-storage.md) for how local, archive, and network storage providers are structured and extended, and [ADR 0006](adr/0006-background-work.md) for work without a screen (both in Traditional Chinese).

---

Back to [README](../README.md) · Related: [Network Storage](network-storage.md) · [Large Files](large-files.md) · [Architecture ADR 0001](adr/0001-storage.md)
