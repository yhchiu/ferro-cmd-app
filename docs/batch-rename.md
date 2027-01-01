English | [繁體中文](zh-TW/batch-rename.md)

# Batch Rename

Select files or folders and tap **More → Batch rename** to rename items in bulk with live preview, counter rules, search & replace, saved presets, and undo. Once in selection mode, long-pressing any filename, icon, or grid card also opens the **More** menu for the entire selection while single taps keep toggling items.

<p align="center">
  <img src="screenshots/batch-rename.png" alt="Batch rename screen with live preview" width="280" />
</p>

## Name & Extension Masks

The **Name** tab defaults to `[N]` (original base name) and `[E]` (original extension). Tap any token chip—or open the full token picker—to insert codes at the cursor position. Syntax follows [Total Commander Android conventions](https://www.ghisler.com/android/help.htm).

| Example Mask | Result |
| --- | --- |
| `Trip_[C:3]` | Generates `Trip_001`, `Trip_002`, … in preview order |
| `[YMD]_[hms]_[N]` | Prepends modified date and 24-hour time to the original name |
| `[T4][Y]-[M]/[N]` | Organizes photos into `YYYY-MM` subfolders using EXIF capture date (flags an error if no readable EXIF date exists) |
| `[P]_[N1-3]_[N-2-]` | Combines parent folder name, first 3 characters, and last 2 characters |
| `[U][N][n]` | Uppercases the base name while keeping the extension's original case |
| `[C+1/10]/[N]` | Groups every 10 items into a numbered subfolder |

Locale-formatted date (`[d]`) and time (`[t]`) tokens automatically format according to the active app language.

## Counter, Ordering, Presets & History

- **Counter tab:** Configure starting value, increment step, digit padding width, and items-per-group count. Drag the handle (`=`) on the right of any preview row to reorder items before renaming.
- **Presets & history:** The last **20** successfully executed rules are saved automatically in history. Tap **Save preset** to name reusable rules, and tap the **Presets & history** icon in the top bar to load or delete saved presets.

## Search & Replace

Search & replace runs **after** name and extension masks are evaluated:

- **Standard mode** supports `*` and `?` wildcards and `|` to separate multiple patterns.
- **Regular expression mode** supports `$1`, `$2`, … capture group references in the replacement string.
- Optional toggles control case sensitivity, replacing only the first match, including the file extension, and replacing the entire name.

## Preview, Safety Checks & Undo

Nothing changes on disk until you tap **Start rename**. Before committing, Ferro Commander validates every row and blocks:

- Duplicate destination names within the batch
- Collisions with existing external items in the destination folder
- Invalid path characters, absolute paths, or `..` traversal segments
- Sources whose size, type, or modification time changed since loading
- Selecting a folder together with items inside it, or mixing items from different storage sources

Swapping names among selected items (for example, `A.txt ↔ B.txt`) is supported safely using temporary staging names.

You can undo the most recent successful batch rename from **More options → Undo batch rename** in the browser or from the Batch Rename toolbar. Undo verifies each item's size, type, and modification time and stops if a target name is occupied or the file was modified. Cancelled or failed runs attempt automatic rollback; if the process is killed or storage is unmounted mid-run, temporary `.ferro-*` staging files may remain for manual inspection.

---

Back to [README](../README.md) · Related: [Large Files](large-files.md) · [Themes & Localization](themes-and-localization.md)
