# Codex 001 — Inventory one Scrivener project

Work in [ljramones/TheTomoeProject](https://github.com/ljramones/TheTomoeProject). Read the supplied [concept](CONCEPT.md) and [architecture](ARCHITECTURE.md). Implement, test and commit this first working increment in the local checkout.

**The author should be able to compare the output with Scrivener's binder, see where the writing and research live, and understand anything the utility could not account for.**

## Get started

Inspect the checkout and its local instructions. Preserve existing work and follow existing build conventions where practical. Add the three supplied Markdown files together at the repository root if absent. Keep any newer local edits. Use Java 25 and Maven, a single application and a runnable JAR. Use the project's existing package conventions or choose a simple package name. Make routine implementation choices and proceed.

## Give the author two commands

From the repository root, make these work after `mvn clean verify`. Supply a tiny invented project at the example path so both commands run immediately.

```sh
java -jar target/tomoe.jar inventory "examples/Example.scriv"
java -jar target/tomoe.jar inventory "examples/Example.scriv" --format json
```

Also accept a path to the project's primary `.scrivx` file. Write the report to standard output and diagnostics to standard error. Keep JSON clean for redirection. Default to a readable indented tree followed by totals and warnings. No report files should appear automatically.

## Read the project

- Target the modern Scrivener 3 layout first. Resolve the main binder XML unambiguously. If a package has multiple plausible primary files, explain how to select one explicitly. Fail clearly on malformed XML or an unsupported layout.
- Walk the actual binder hierarchy in source order. Include manuscript, research, trash and other branches present in the binder. Preserve empty folders, nested documents, repeated titles, untitled items and unknown item types. Use the native type for special branches where available. Never infer a branch solely from an English title.
- Associate items with files using native IDs. Start with the common `Files/Data/<UUID>/` layout. Inspect folders as well as documents. Distinguish primary content, notes, synopses, attachments and unrecognized files where evidence permits. Keep file roles separate from formats. Preserve uncertain matches as diagnostics.
- Account for unassociated data files separately. Limit file coverage to the data area and state that scope in the report. Do not count application settings, backups or snapshots as binder text. Never label an unassociated file safe to delete.
- Open regular files for a bounded read to check accessibility. Report empty, readable, inaccessible and skipped files distinctly. Readability means bytes could be accessed. Text extraction and validation of document contents come later. An empty folder or a new blank item may have no file. Distinguish absence from an actual read failure.
- Treat the project as read-only. Do not create locks, update metadata deliberately, follow symlinks, resolve external XML resources or let an identifier select a path outside the package. Use a parser configured to reject DTDs and external entities. Skip unsafe entries with a clear diagnostic. Make no network calls during inventory.

## Report one consistent result

Build one inventory model for both renderers. Give the JSON a small format version and document the fields in the README. Include enough information to reconstruct the tree.

| Part | Minimum information |
| --- | --- |
| Project | Display name, relative binder filename, scan scope and available format information |
| Items | Local row key, native ID when present, parent key, sibling position, type, title and associated file references |
| Files | Package-relative path, role, format, byte size when known and access status |
| Issues | Reason and affected item or relative path where possible |
| Summary | Binder item count, counts by type, unique data files by access status, unassociated file count and issue count |

Keep result order stable. Count each physical file path once even if association is ambiguous. Preserve both items when IDs collide. Never emit manuscript passages, notes, synopsis text or absolute machine paths in reports. Titles and filenames are private too, so keep real reports local.

Use exit code 0 for a complete inventory, 1 for a usable but incomplete inventory and 2 for invalid input or a fatal scan failure. Unknown files listed successfully can remain informational. Missing coverage, unreadable files and ambiguous associations must be visible. A fatal failure must not produce a misleading empty success report.

## Show that it works

Use synthetic data only in Git. Keep the happy-path example small. Generate damaged or unusual variants in temporary test directories.

- Check exact binder order and parentage, including a folder with text, nested research, duplicate titles, an empty item and trash. Include a Unicode title and a path containing spaces.
- Check RTF, a note or synopsis, an attachment, an unrecognized file and an unassociated data file. Reconcile the summary with the records. Verify that a unique phrase inside a document never appears in either report.
- Exercise incomplete and fatal results, including an inaccessible or skipped entry, duplicate IDs, missing or ambiguous binder XML, malformed XML, an external entity and an attempted path escape. Ensure the reader stays inside the package.
- Run the packaged JAR in both modes. Parse its JSON, check the exit codes and compare repeated output. Verify that the source tree, file contents and modification times are unchanged.

Add a short README covering prerequisites, build, commands, result interpretation and known limits. Include a manual check on a closed local copy of a real project. Compare the top-level branches, one nested chapter and a research attachment against Scrivener. If a copy is explicitly supplied for local testing, run the applicable checks without copying private material into Git or the completion message. Otherwise finish with synthetic tests and identify real-project compatibility as unverified.

## Finish

Run the build and smoke tests, inspect the staged changes and commit only the intended files. A suitable message is `feat: inventory a Scrivener project in binder order`. Leave pushing to the author unless separately requested.

Return the commit ID, what passed, a command Larry can run on his Mac and any limitations. Stop at inventory. Defer text conversion, duplicate detection, token counts, persistence, lore extraction and model integration.
