English | [繁體中文](zh-TW/large-files.md)

# Large Files, Paged Viewer & Space Management

Ferro Commander enforces explicit memory, listing, and disk-space safeguards so large remote files, huge directories, and high-resolution images remain responsive without exhausting device RAM or storage.

## Paged Viewer (UTF-8 Text & Hex)

Tap any seekable text file larger than **1 MiB**, or choose **Paged viewer** from a file's `⋮` menu, to inspect arbitrarily large files (including multi-gigabyte files over SMB, SFTP, NFSv3, or `Stored` ZIP entries) without creating a local copy.

- Reads **16 KiB** per page in UTF-8 text mode, or **1 KiB** per page in hexadecimal mode.
- Jump directly to the beginning or end of the file, step page by page, or search forward from the current page.
- Text search is case-sensitive; hex search accepts space-separated byte values (up to **1,024 characters** per query). Tap **Stop** at any time to cancel a scan.
- Searching and copying from Samba, SFTP, and NFSv3 servers reads ahead with at most **4 MiB** of memory per file.
- If no match is found, search may scan through the remainder of the file, so remote network usage depends on the scanned range.
- `Deflate` ZIP entries and FTP servers without `REST STREAM` do not support positional reads—copy or extract them locally first.

## Directory & Search Budgets

- Each pane holds up to **10,000 items** or **1,048,576 UTF-16 path characters** at once (including queued subdirectories during recursive search).
- When a limit is reached, the pane warns that the listing is incomplete so you can narrow the folder/filter or stop loading.
- Filename-only searches do not read file contents. Recursive folder content searches skip files larger than **1 MiB**, and ZIP content searches additionally cap total scanned content at **16 MiB**.
- Operations that require an accurate complete listing (recursive copy, delete, or batch rename) refuse to proceed on truncated listings.

## Safe Writes & Interrupted Job Recovery

- Local copy, import, overwrite, and archive extraction check available disk space before starting and continue monitoring while writing, preserving a **16 MiB** safety reserve.
- Overwriting a file requires space for the complete new copy before replacement; moving within the same local volume renames directly in place.
- Copies, downloads, and extraction go on [without a screen](storage-and-permissions.md#notifications--work-in-the-background), so you can use other apps meanwhile.
- Unknown remote lengths, expanding compressed entries, or concurrent writes by other apps can still cause mid-transfer stops; remote free space relies on what the server reports.
- If the app is force-stopped during a write or rename, reconnect to the original location and open **More options → Check interrupted operations** to review each pending item and restore the original or clean up temporary output. If the original name was reused, the file changed, or the connection was removed, inspect temporary files manually before cleaning up.

## Image Preview & Thumbnail Limits

- Source size cap is **8 MiB** for full previews and local thumbnails, and **256 KiB** for remote grid thumbnails.
- At most **2 images** decode concurrently.
- Source dimensions are capped at **32,768 px** per edge, **100 megapixels** for JPEG/PNG/WebP, and **16 megapixels** for other formats.
- Each downsampled bitmap is capped at **12 MiB** (rotation may briefly hold two copies; codec and Compose surfaces allocate additional working memory).
- Batch rename EXIF capture dates and thumbnail orientation read only metadata parseable within the first **256 KiB** of a file.

---

Back to [README](../README.md) · Related: [ZIP Archives](zip-archives.md) · [Network Storage](network-storage.md) · [Testing & Benchmarks](testing.md)
