English | [繁體中文](zh-TW/zip-archives.md)

# ZIP Archives

Tap any `.zip` file in a local, Samba, NFSv3, SFTP, or seekable FTP pane to mount and browse it in place as a read-only virtual folder. You can navigate subdirectories, sort, search, preview, and multi-select entries directly without extracting the entire archive. Press **Up** or the system Back button at the archive root to return to the enclosing folder.

<p align="center">
  <img src="screenshots/zip-archive.png" alt="Browsing inside a ZIP archive" width="280" />
</p>

## Selective & Full Extraction

- **Selective extraction:** Select files or folders inside the archive, tap **Copy**, switch to a writable pane, and tap **Paste here**. Only the selected entries are extracted, using the standard conflict resolution dialog (Skip, Skip all, Rename, Overwrite, Overwrite all, Overwrite older, or Cancel).
- **Extract all:** Tap **Extract all** in the archive toolbar (or choose **Extract** from the `.zip` file's `⋮` menu) and enter the destination folder name next to the archive. Running **Extract all** from a subdirectory still extracts the complete archive.
- Both extraction paths evaluate total uncompressed size against the download warning threshold and verify available destination disk space before writing locally.

## Creating & Verifying Archives

- **Create ZIP:** Multi-select files and folders and choose **Compress** from the menu. Creating archives whose uncompressed total exceeds **2 GiB** is blocked by default; you can explicitly opt in to allow oversized archives for external tools (this does not raise Ferro Commander's built-in extraction or verification limit).
- **Verify ZIP integrity:** Choose **Verify ZIP integrity** from a `.zip` file's `⋮` menu or from **More options** while browsing an archive. Ferro Commander reads every entry in that archive layer and validates both uncompressed lengths and CRC-32 checksums without writing extracted files. Verification can be cancelled at any time. Note that random-access seeking inside a `Stored` entry does not check the full-entry CRC.

## In-Memory Preview & Search

- Tap UTF-8 text files (up to **1 MiB**) or images (up to **8 MiB**) inside an archive to preview them in memory without extracting them to shared storage. Images check dimensions first and downsample to roughly 1,600 px on the longest side. Larger files can be opened with external apps.
- Content search inside a ZIP reads up to **16 MiB** per search; filename-only search reads only the central directory index.

## On-Demand Reading & Supported Limits

Ferro Commander reads the ZIP end-of-central-directory record and central directory first, then fetches individual local file headers and entry payloads only when accessed:

- **`Stored` (uncompressed) entries** support direct 64-bit positional seeking—even over SMB, SFTP, NFSv3, or `REST STREAM` FTP. Nested ZIP archives stored uncompressed can be opened recursively up to **3 layers deep** (including the outermost archive).
- **`Deflate` entries** stream sequentially with bounded output checks. Nested compressed ZIP files should be copied to a regular folder first.

| Capability / Limit | Value |
| --- | --- |
| Formats supported | Single-volume ZIP and ZIP64, UTF-8 filenames, `Stored` & `Deflate` |
| Central directory index cap | 4 MiB |
| Maximum entries | 10,000 |
| Maximum directory nesting | 64 levels |
| Maximum extraction total | 2 GiB per extraction |
| Security checks | Rejects path traversal (`..`), symlinks, colliding paths, and abnormal compression-ratio bombs; full reads verify size and CRC-32 |
| Not yet supported | Encrypted ZIP, multi-volume archives, 7z, RAR, TAR |

---

Back to [README](../README.md) · Related: [Large Files & Space Management](large-files.md) · [Architecture ADR 0002](adr/0002-archive-vfs.md)
