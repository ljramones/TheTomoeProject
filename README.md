# The Tomoe Project

Tomoe inventories one Scrivener 3 project or compares the writing in two projects on your Mac. The tree follows the binder from top to bottom, including research and trash. Under each item, it lists the files it found and whether it could read a byte. The scan runs locally and opens the project read-only.

## Build and try the example

From the repository root, use JDK 25 and Maven 3.9 or later. Check `mvn -v` to see which JDK Maven uses. The first build may download dependencies.

```sh
mvn clean verify
java -jar target/tomoe.jar inventory "examples/Example.scriv"
java -jar target/tomoe.jar inventory "examples/Example.scriv" --format json
```

The invented example has eight binder items and five readable files. Look for text attached to the Chapter One folder, two scenes titled Écho and an image inside Field Notes → Maps.

## Run on your own writing

Close the project in Scrivener. Use the path to a local copy, including the `.scriv` suffix. Replace the example path below with yours.

```sh
project="$HOME/Documents/My Novel.scriv"
java -jar target/tomoe.jar inventory "$project"
java -jar target/tomoe.jar inventory "$project" --format json
```

If the package contains several top-level binders, pass the intended file directly, for example `java -jar target/tomoe.jar inventory "$project/My Novel.scrivx"`. Use the actual filename inside the package.

Reports go to standard output and warnings go to standard error. To save JSON, append `> "$HOME/Documents/my-novel-inventory.json"` to the JSON command. Keep reports outside Git. Even without manuscript passages, titles and filenames can disclose story details.

**Manual check.** In Scrivener, note the names and order of the top-level branches, the scenes under one nested chapter and the location of one research attachment. Close the project, scan the copy and compare those three places in the tree. Check the attachment's file path, role and access status. Review any warnings before relying on the totals. Automated regression checks use synthetic projects.

## Compare two projects

Use two closed local copies. Either argument can be a package or its binder file. The first is **A**, the second **B**. These commands work with the invented projects after `mvn clean verify`.

```sh
java -jar target/tomoe.jar compare "examples/Example.scriv" "examples/Companion.scriv"
java -jar target/tomoe.jar compare "examples/Example.scriv" "examples/Companion.scriv" --format json
java -jar target/tomoe.jar compare "examples/Example.scriv" "examples/Companion.scriv" --diff A:3 B:2
```

The example finds three exact copies of a note and a fourth with different spacing. The variant shares paragraph 1. The diff prints both versions of paragraph 2 and isolates the sentence present in B. Try `--diff A:2 B:4` for a one-paragraph revision without a shared paragraph.

For your own projects, replace both example paths. Read the report first and select IDs from that scan. Each ID refers to one data file, so a folder's main text and notes have separate IDs. The full JSON lists every ID, including unique documents available for manual comparison. Either selected file can come from either input. Only an explicit `--diff` prints extracted wording. Add `--format json` to save a structured diff locally.

### Coverage and matches

- Each input accounts for each inventoried file once, by status and by role. **Extracted** files have nonblank text. **Empty** includes blank text and zero-byte writing files. Known attachments, style and checksum metadata, and graphics-only documents are **excluded**. **Unsupported**, **ambiguous** and **failed** entries carry a reason and yield exit 1, as do inventory warnings. Trash appears in coverage. Its extracted text is available for manual diffs and excluded from automatic matches and word totals.
- Exact groups use the full extracted string. Normalization groups identify additional matches after Unicode NFC, consistent line endings and collapsing horizontal whitespace, including trimming paragraph edges. Blank paragraphs, punctuation, case and accents remain significant. A group can repeat within A, within B and across both projects. Every occurrence keeps its binder path, item key, native ID, file role and relative file path.
- Overlap candidates share at least one nonblank normalized paragraph. They are ranked by shared words. Identical normalized documents share one set of paragraph positions with every occurrence listed. A paragraph appearing in more than eight distinct normalized texts nominates one group. For any nominated pair or group, the report shows all passages common to its members. Paragraph numbers start at 1. For repeated lines, the first occurrences up to the smallest count are shared, and surplus occurrences remain in the unmatched ranges. Overlap can find reordered passages. The explicit diff aligns original paragraphs in order and also shows word changes for single-paragraph replacements.
- The example has **96 eligible words**, or **51 words** if each normalized document appeared once. That hypothetical reduction of **45 words** counts whole documents only. A word is a run of Unicode letters, combining marks or numbers starting with a letter or number. Internal straight and curly apostrophes join words. Both totals use the same count.

Comparison JSON version 1 contains `inputs` (file records, status and role counts, issues), `totals`, `exactGroups`, `normalizationGroups` and `overlaps`. Each overlap member links file IDs to paragraph hits and inclusive shared and unmatched ranges. The terminal previews up to eight entries per list and reports any omitted count. Exit codes are 0 for complete, 1 for partial and 2 for a fatal input or command error.

### Extraction limits

Comparison reads primary text, notes and synopses, including those on folders. Plain text supports strict UTF-8 and BOM-marked UTF-16. For RTF 1 the JDK reader supplies body text and paragraph breaks. When a file uses multiple encodings, Tomoe decodes byte runs using the active font and respects Unicode escapes and their fallback lengths. Supported font encodings are Windows-1252, MacRoman, Windows-31J, GBK, Big5, Windows-1256 and Windows-1251. An unused font declaration does not prevent extraction. An unknown encoding needed for visible bytes, an invalid byte sequence or an unsupported font selection excludes the file from comparison.

Single-level, left-to-right tables preserve row order, empty cells and paragraph breaks within cells. Three reserved Unicode noncharacters (U+FDD0 through U+FDD2) mark the start of a row, the end of each cell and the end of the row. The markers survive normalization so moving text to another column changes the comparison. A text diff displays them as `[row]`, `[cell end]` and `[row end]`. Authored text containing one of the reserved characters is flagged. Nested tables, merged cells, right-to-left rows and inconsistent row definitions produce a coverage issue for the entire file.

Cached hyperlink labels are read locally. Standard wrapped inline images retain their position as U+FFFC, and the report identifies the omitted artwork. Other fields, embedded objects, footnotes and unsupported document code pages produce a coverage issue. Extraction discards visual styling and runs in memory with a 32 MiB limit per writing file. The same size limit applies to the rewritten RTF used for font and table recovery. Ordinary reports contain private titles and filenames.

Package-level compatibility checks have run on local Scrivener 3 copies. Recovered wording, paragraphs and table cell positions were checked against Apple's local RTF reader. A visual comparison in Scrivener remains pending. On first use, inventory each closed copy, review its warnings and spot-check a note and its paragraph positions against Scrivener.

## Interpret an inventory

| Exit | Meaning |
| --- | --- |
| 0 | The reader covered the binder and data area. An empty item can legitimately have no files. |
| 1 | A report is available, with issues such as unreadable entries, missing data directories or duplicate IDs. |
| 2 | Invalid arguments or a fatal failure. An invalid or ambiguous binder produces no report. |

The scope is the selected binder and `Files/Data/`. Settings, backups and snapshots elsewhere in the package are outside the scan. The reader matches the first directory below `Files/Data/` to a native binder ID. It lists nested files there as well. Known immediate filenames, including `content.rtf`, `notes.rtf` and `synopsis.txt`, indicate their roles. For example, `content.pdf` on a PDF item is an attachment. Other filenames can have an unknown role and still be readable.

Files with no matching item appear under **Unassociated data files**. Files matching duplicate IDs appear under **Ambiguous data files** with the possible item keys. Both groups count each path once. A scan makes no determination about whether a file should be kept or removed.

### JSON format version 1

| Field | Contents |
| --- | --- |
| `formatVersion` | Integer version of this report format. |
| `project` | `displayName` from the package, relative `binder` filename, scan `scope`, and the binder's `version` and `creator` when supplied. |
| `items` | Binder preorder. Each row has a one-based local `key`, `nativeId`, nullable `parentKey`, zero-based sibling `position`, original `type` and `title`, and `files` containing uniquely associated relative paths. An absent title is null and an empty title is an empty string. Missing or unsafe IDs are null with an issue. |
| `files` | One record per discovered data file or skipped entry. `path` is package-relative. `role` is primary, notes, synopsis, attachment, metadata or unknown. `format` is the lowercase filename extension or null. `size` is bytes when known. `candidateItemKeys` lists zero, one or multiple possible owners. |
| `files[].access` | `readable` means a one-byte probe succeeded, `empty` means it reached EOF, `inaccessible` means inspection or reading failed, and `skipped` identifies a symbolic link or other non-regular entry. Directories that could not be listed have an issue. Their contents are unknown. |
| `issues` | Each warning has a `reason` and, where known, an `itemKey` or relative `path`. |
| `summary` | `binderItems`, `itemsByType`, `dataFiles`, `filesByAccess`, `unassociatedFiles`, `ambiguousFiles` and `issueCount`. |

### Limits

The reader targets Scrivener 3's 2.x binder XML and UUID data directories. It skips symbolic links, including links in the supplied path, and rejects DTDs. Use a filesystem with Java secure directory stream support, such as a local Mac volume. Scan a closed copy for consistent results. Format labels come from filenames. The inventory probe checks access only and does not validate, extract or convert document contents.

[Concept](CONCEPT.md) · [Architecture](ARCHITECTURE.md) · [CODEX-001](CODEX-001-scrivener-inventory.md) · [CODEX-002](CODEX-002-extraction-and-deduplication.md)
