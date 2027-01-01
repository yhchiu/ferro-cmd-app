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

## Operational Limitations

- **Permanent deletion:** Deleting local or remote items removes them immediately—there is **no recycle bin or trash**.
- **Foreground transfers:** Keep Ferro Commander in the foreground during long-running transfers. Transfers can be cancelled at any time; items already copied or moved are kept, and jobs do not resume automatically if the process is killed.
- **Storage abstraction:** See [ADR 0001](adr/0001-storage.md) for how local, archive, and network storage providers are structured and extended.

---

Back to [README](../README.md) · Related: [Network Storage](network-storage.md) · [Large Files](large-files.md) · [Architecture ADR 0001](adr/0001-storage.md)
