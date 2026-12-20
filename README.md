# The Tomoe Project

Tomoe inventories one Scrivener 3 project on your Mac. The tree follows the binder from top to bottom, including research and trash. Under each item, it lists the files it found and whether it could read a byte. The scan runs locally and opens the project read-only.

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

**Manual check.** In Scrivener, note the names and order of the top-level branches, the scenes under one nested chapter and the location of one research attachment. Close the project, scan the copy and compare those three places in the tree. Check the attachment's file path, role and access status. Review any warnings before relying on the totals. Automated checks use synthetic projects. Compatibility with the author's projects is unverified.

## Interpret a report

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
| `files` | One record per discovered data file or skipped entry. `path` is package-relative. `role` is primary, notes, synopsis, attachment or unknown. `format` is the lowercase filename extension or null. `size` is bytes when known. `candidateItemKeys` lists zero, one or multiple possible owners. |
| `files[].access` | `readable` means a one-byte probe succeeded, `empty` means it reached EOF, `inaccessible` means inspection or reading failed, and `skipped` identifies a symbolic link or other non-regular entry. Directories that could not be listed have an issue. Their contents are unknown. |
| `issues` | Each warning has a `reason` and, where known, an `itemKey` or relative `path`. |
| `summary` | `binderItems`, `itemsByType`, `dataFiles`, `filesByAccess`, `unassociatedFiles`, `ambiguousFiles` and `issueCount`. |

### Limits

The reader targets Scrivener 3's 2.x binder XML and UUID data directories. It skips symbolic links, including links in the supplied path, and rejects DTDs. Use a filesystem with Java secure directory stream support, such as a local Mac volume. Scan a closed copy for consistent results. Format labels come from filenames. The probe checks access only and does not validate, extract or convert document contents.

[Concept](CONCEPT.md) · [Architecture](ARCHITECTURE.md) · [CODEX-001 commission](CODEX-001-scrivener-inventory.md)
