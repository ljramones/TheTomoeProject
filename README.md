# The Tomoe Project

Tomoe inventories Scrivener 3 projects, compares the writing in two books and searches a persistent local archive on your Mac. The tree follows the binder from top to bottom, including research and trash. Under each item, it lists the files it found and whether it could read a byte. The scan runs locally and opens the project read-only.

To try the local MCP server, start with the invented ferry. The walkthrough shows what the author and director can each learn about the same scene. [Ten-minute ferry walkthrough](#local-mcp-server--ten-minute-ferry-walkthrough)

To ask follow-up questions through an assistant, prepare the synthetic author and director profiles. [Connect ChatGPT to the invented ferry](CHATGPT.md)

The read-only Book Two Reader completed hosted qualification on two approved chapters. Use the operator guide to resume an approved session, verify its boundary citations or withdraw access. [Private two-chapter reader](CHAPTER-READER.md)

Open the illustrated ferry at midnight, follow a costume detail to its evidence, or print the separately released illustrator card. [Visual bible and colour-change walkthrough](VISUAL-BIBLE.md)

Discuss both episode endings and follow the screenplay, testimony, clock and visual citations in a separate read-only profile. [Creative Studio rehearsal](CREATIVE-STUDIO.md)

Stage the invented midnight crossing, compare two looks on the same frame, and inspect the first frame of a sightline or continuity failure. [Offline cinematic direction room](DIRECTION.md)

Screen the two ferry endings, print their boards and trim the departure in a separate local revision. [Storyboarding and animatics](STORYBOARD.md)

Rehearse the shore-side recognition shot, compare the returned takes and inspect the cost of each edit. [Offline production desk](PRODUCTION.md)

Read the three-scene ferry screenplay, compare two endings and inspect their episode clocks. [Screenwriting and episode planning](SCREENPLAY.md)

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

Single-level, left-to-right tables preserve row order, empty cells and paragraph breaks within cells. Three reserved Unicode noncharacters (U+FDD0 through U+FDD2) mark the start of a row, the end of each cell and the end of the row. The markers survive normalization so moving text to another column changes the comparison. A text diff displays them as `[row]`, `[cell end]` and `[row end]`. Authored text containing one of the reserved characters is flagged. Right-to-left rows and inconsistent row definitions produce a coverage issue for the entire file.

For nested or merged tables, the reader records each physical cell, including blank and covered positions. It accepts leading and trailing nested row properties, horizontal runs and aligned vertical or rectangular spans. A nested row returns to its enclosing cell. Compatibility fallback groups following a nested row are skipped. Covered cells containing text or another table, conflicting definitions, broken spans and unsupported layouts leave the entire file as a coverage gap. Complex layouts are limited to 16 levels, 2,048 columns per row and 100,000 structural events.

Search results identify matching cells. In a text diff or local `show`, `[cell 1:2,3/1:1,2@2,1]` means table 1, row 2, column 3 contains a child table whose row 1, column 2 spans two rows and one column. An address ending in `>2,3` marks a position covered by the anchor at row 2, column 3 of that table. Coordinates start at one. The exact representation encloses addresses between a double U+FDD0 and U+FDD2. Search and word counts omit address text, while comparison retains it. A paragraph continuing inside a cell repeats its address.

Cached hyperlink labels are read locally. Standard wrapped inline images retain their position as U+FFFC, and the report identifies the omitted artwork. Other fields, embedded objects, footnotes and unsupported document code pages produce a coverage issue. Extraction discards visual styling and runs in memory with a 32 MiB limit per writing file. The same size limit applies to the rewritten RTF used for font and table recovery. Ordinary reports contain private titles and filenames.

Package-level compatibility checks have run on local Scrivener 3 copies. Recovered wording, paragraphs and table cell positions were checked against Apple's local RTF reader. A visual comparison in Scrivener remains pending. On first use, inventory each closed copy, review its warnings and spot-check a note and its paragraph positions against Scrivener.

## Search a local archive

An archive belongs to one universe. Register each closed project with an alias. After import, search, show, labels, status and backup work with the source copies offline. A different universe gets its own database.

From the repository root, run this session with the **invented demo projects**. Use a fresh demo database for the first three commands. Init, backup and label export refuse existing destinations.

```sh
mvn clean verify
tomoe() { java -jar target/tomoe.jar archive "$@"; }
demo="workfiles/archives/ferry-demo.sqlite"
tomoe init "$demo" --universe ferry-demo
tomoe add "$demo" A examples/archive/FerryA.scriv
tomoe add "$demo" B examples/archive/FerryB.scriv
tomoe status "$demo"
tomoe search "$demo" "winter ferry"
```

The shared paragraph has two citations. The ticket paragraphs form separate results because one copy has an extra sentence. Search returns source metadata and references. Explicitly use `show` to read text and the neighboring paragraphs. Use a reference and an occurrence ID from your own result in the following commands.

```sh
tomoe show "$demo" "<passage-reference>"
tomoe label "$demo" "<occurrence-id>" --add worldbuilding
tomoe label "$demo" "<occurrence-id>" --add planning
tomoe label "$demo" "<occurrence-id>"
tomoe search "$demo" "winter ferry" --label worldbuilding --project A
tomoe search "$demo" --label planning
tomoe label "$demo" "<occurrence-id>" --remove planning
tomoe search "$demo" --label unclassified --branch research --role body --format json
tomoe refresh "$demo" A
tomoe export-labels "$demo" workfiles/reports/ferry-demo-labels.json
tomoe backup "$demo" workfiles/backups/ferry-demo-copy.sqlite
```

**Use your own archive.** The local Tomoe database uses `workfiles/archives/tomoe.sqlite`. For an existing database, start with `status` or `search`. For a fresh universe, use a new database filename, run `init` and supply each source's package or explicit binder to `add`. Each alias and source package may be registered once per archive. This shell example continues after an import with known gaps and stops on a fatal import.

```sh
db="workfiles/archives/tomoe.sqlite"
tomoe status "$db" --format json
tomoe status "$db" --project A --reason nested
tomoe search "$db" "your phrase" --branch research --role body
refresh_book() { tomoe refresh "$db" "$1" || [ "$?" -eq 1 ]; }
refresh_book A && refresh_book B
```

### Find evidence and size a reading packet

Run these commands from the repository root. The example question is invented. Set `db` to your existing archive and substitute the subject or phrase you want to find.

```sh
tomoe() { java -jar target/tomoe.jar archive "$@"; }
db="workfiles/archives/tomoe.sqlite"
tok="workfiles/tokenizers/llama31.json"
tomoe search "$db" "ferry" --summary
tomoe search "$db" "ferry" --limit 10 --offset 10
tomoe search "$db" "ferry" --group 1 --limit 5
tomoe retrieve "$db" '"winter ferry" ticket' --limit 5 --explain
tomoe tokens "$db" --estimate
tomoe tokens "$db" --tokenizer "$tok"
tomoe context "$db" "winter ferry" --tokenizer "$tok" --budget 2000
tomoe context "$db" "winter ferry" --tokenizer "$tok" --budget 2000 --out workfiles/reports/ferry.md
tomoe tokens "$db" --tokenizer "$tok" --input workfiles/reports/ferry.md
```

**Where a subject occurs.** `search --summary` is the fastest way to get counts only. Each matching title or paragraph position counts once per source, however often the phrase occurs within it. “Documents” counts distinct file occurrences and matching fileless binder items. Each title has its own result group. Exactly identical paragraphs share a group. The default prints one citation for each of the first ten groups. Pass its short reference to `show` to read the passage. Use the displayed group number with `--group N` to page through every copy, `--offset N` for the next page, and `--all` for everything. Group numbers apply to the same query, filters and unchanged archive. Plain `--format json` retains the original complete search response. Explicit paging or summary switches request the compact response.

**Which passages to read.** `retrieve` ranks current extracted titles and paragraphs after applying the same project, branch, role and label filters as search. It favors distinct query terms, exact phrases and close words in a cell. Double quotes require a literal phrase. Common English question words receive less weight. The ten visible results are a preview. Exact contextual copies share provenance; differing wording, negations and table coordinates stay distinguishable. Ranking is lexical. Synonyms, implications and whose account is correct require author judgment.

**What goes in the packet.** `context` considers the whole ranked list. It keeps up to four complementary, fully matched spans, joins overlaps where their provenance permits, and keeps short adjacent pronoun-led paragraphs with their context. A title can help find a passage; packet evidence must support the query in the cited text. It tries later candidates when a coherent range is too large. For a value in a horizontally merged grid it keeps complete rows from the heading through the matching row. A heading match, vertical merge, nested grid or flat table can require the whole table. The four-span limit keeps broad lookups small and can omit relevant evidence. Try a narrower question or inspect more ranked passages for those lookups.

The default context preview contains counts, omission reasons and references. An explicit export writes a new owner-only Markdown file and a sibling `.manifest.json` with full revision ranges and grouped source locations. An empty selection produces neither file. Keep private outputs under `workfiles/reports/`. Packets filter authorial-knowledge occurrences before ranking, grouping and looking at neighbors. `--include-private` opts them back in for local use. Unclassified writing remains private to the author. Review every packet before sharing.

**What a token count covers.** The exact counter uses the local BurrToken 1.1.0 Java runtime and the verified Llama 3.1 BPE definition. The configuration is a JSON object with `jar` and `definition` paths, absolute or relative to the configuration file. Use the local runtime JAR and its qualification kit’s big-endian `definition.bin`. Their SHA-256 fingerprints are pinned in `BurrCounter.java`. Four independent token-ID vectors check whitespace, punctuation, multiple scripts and special-looking text at startup. The encoder treats everything as ordinary text with no beginning/end tokens or parsed controls. This vocabulary supplies the baseline for this commission. Other model families need their own verified vocabulary.

`tokens` encodes the complete readable text of each eligible document separately. It reports occurrences, words and tokens per project and branch, all occurrences, and one occurrence per exact whole-document copy. Table addresses and structural markers use their readable serialization. Normalized word savings and repeated paragraphs are separate archive measurements. Counts of identical payloads are reused only during the current invocation. `--estimate` rounds UTF-8 byte length divided by four up per document. Strict packets require the exact encoder.

The packet count covers the **complete exported UTF-8 Markdown** in one encoding, including the question, citations, coverage note, separators and final newline. Reserve chat framing, caller instructions and model output separately. The manifest is outside the budget. Search, ranking and counting read the local database with the sources offline. They make no model requests.

**Repeat the invented benchmark.** After `mvn clean verify`, run `python3 scripts/evaluate-retrieval.py --tokenizer "$tok"`. The script creates a fresh invented archive under `workfiles/reports/`, labels a restricted copy, and measures the same eight questions at 2,000 and 8,000 tokens. It verifies quoted ranges and alternate citations against stored source text, reconstructs each packet and recounts the file. The hypothetical baseline sends distinct complete documents containing the preset required evidence under the same visibility and rendering rules. Percentages are reported only for evidence-complete questions with a positive baseline. Fresh archives generate fresh revision IDs, which can change the exact token length of their citations.

### Compare evidence ordering locally

`archive trial` is an opt-in experiment. It reads an existing archive and writes one new owner-only report under `workfiles/reports/`. Each question separates the literal retrieval query from the writing or scene task. The default Java arm runs offline. Everyday `search`, `retrieve` and `context` keep the CODEX-005 behaviour.

From the repository root, try the invented suite first. The final command summarizes the paired results without printing passages, queries or citations.

```sh
tomoe() { java -jar target/tomoe.jar archive "$@"; }
tok="workfiles/tokenizers/llama31.json"
demo=$(python3 -B scripts/prepare-reranking.py)
db="$demo/test.sqlite"
cases="$demo/cases.json"
tomoe diagnose "$db" --cases "$cases" --tokenizer "$tok" --out "$demo/trace.json"
tomoe trial "$db" --cases "$cases" --tokenizer "$tok" --out "$demo/java.json"
tomoe trial "$db" --cases "$cases" --tokenizer "$tok" --arm all --local-inference --out "$demo/four-arms.json"
python3 scripts/summarize-reranking.py "$demo/four-arms.json"
```

For an individual generator, replace `--arm all` with `--arm inkling`, `--arm mistral` or `--arm qwen` and choose a fresh report name. These arms require an already running Ollama service on `127.0.0.1:11434`, the installed tag and its expected digest prefix. The harness uses ordinary loopback HTTP with redirects and proxies disabled. It checks the local installation and loaded digest, runs generators sequentially, and requests release after testing a model it loaded. There are no downloads, tools, retries or service startup.

For your own archive, use `db=workfiles/archives/tomoe.sqlite` and a private JSON case file. The following is an invented author-only rubric. Replace each example citation with a revision reference from your archive. Each inner list gives acceptable alternative citations for **one** required piece of evidence. Set `sample` for partial judging or `unjudged` for an exploratory question. An empty required list on a judged question means it should abstain. Optional `wording` entries test how much expected wording is visible in the shortened model excerpts.

```json
[{
  "family": "continuity",
  "query": "winter ferry",
  "task": "Find independent evidence for both dates of the crossing.",
  "required": [["r-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa:p2"], ["r-bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb:p7"]],
  "misleading": [],
  "repeat": true
}]
```

All arms exclude trash, unavailable text and authorial-knowledge before generating candidates. A fixture or separately reviewed production view sets `production: true` and supplies a `disclosed` array of explicitly reviewed **whole revision IDs**. An empty array grants access to nothing. The real archive has no disclosure ledger. Use its evaluation packets only for local author review.

**Read the comparison.** The diagnostic replays the full 005 order, then traces each anchor through grouping, the first twelve candidates, and packet admission. It also tests two independent changes. `--diverse` varies shortlist membership across project, branch, role and document while preserving relative lexical order. `--distinct-documents` varies packing on a supplied order by reserving space for different source documents. Apply a variant to every arm when making a paired comparison.

A trial freezes up to twelve groups per question. All three models use JSON schema output, reasoning disabled, temperature zero, seed 17, an 8,192-token context and a 128-token response limit. Each generator sees the same opaque IDs, branch, role and bounded excerpts. Java retains the full source text, revision citations and mapping from IDs to passages. The model may only return a complete permutation. Invalid or unavailable responses use the Java order. All three budgets (512, 2,000 and 8,000) reuse the same ranking. The private report records the input fingerprint, full-group and excerpt coverage, native counters, inclusion of required and misleading sources, actual packet tokens, and candidate/citation references. Java resolves every final range back to the archived wording and exact-counts the UTF-8 serialization. Packet count excludes model instructions, model output and caller framing. A final packet can contain more of a cited range than the model saw.

Summary rows use one original presentation per question. Valid-only rows exclude fallbacks and abstentions needing no model. Each paired win or loss compares the number of required items retained, then the number of misleading items admitted. Separate columns cover the unknowns, sampled anchors, no-answer cases, held-out variations, repeated/shuffled runs and receiving tokens on comparable complete answers. The design directions for lore, narrative and cinematic work are linked from the [architecture](ARCHITECTURE.md).

### What the archive preserves

- A file occurrence belongs to one project and binder owner. Its labels follow reliable binder moves, retitling and edits. Identical copies in other projects have independent IDs. Ambiguous ownership produces a separate entry for review. An unowned or ambiguous entry cannot receive a new label. Available labels are `manuscript`, `worldbuilding`, `research`, `planning`, `exploration` and `authorial-knowledge`.
- A citation names an immutable revision and a one-based paragraph, for example `r-<uuid>:p2`. Use `:p2-4` for an inclusive range. `show` includes context, the binder trail at that revision, current status and available revisions. Title-only binder items have snapshot references. Missing files and superseded wording remain available through their old citations. A new extraction failure makes the title discoverable with a body-unavailable indicator.
- Search matches a literal, Unicode case-insensitive phrase within a paragraph or title. Punctuation and spacing are significant. Cell and row boundaries remain distinct, including empty cells. Search cannot join words across cells or paragraphs. Exact paragraphs share a result group with all matching occurrences and positions. The archive retains exact wording, comparison normalization and a separate case-folded search representation. Literal substring search scans stored paragraph keys. It does not read source files.
- Default search covers every current branch outside trash, including research body text. Use `--project`, `--branch`, `--role` and `--label` together. `--branch trash` selects trash explicitly. Use `body` or `primary` for main text and `notes` for author notes. Omit the phrase to browse. Status shows file counts and eligible words grouped by project, branch, role and disposition. The repeated-passage count includes repeated nonblank exact paragraphs, including repeats within one occurrence. Coverage accompanies every search, even when it finds nothing. A project filter scopes coverage to that project.
- Add and refresh publish one SQLite transaction per project. **Exit 0** means complete publication. **Exit 1** means publication with coverage gaps. **Exit 2** means a fatal command or scan error. A fatal import publishes no changes. Failed directory enumeration or an unreadable binder cannot mark previously seen files missing. A fully enumerated project can publish known unsupported files. Status lists distinct affected files and individual reasons, which can overlap. It records only diagnostics the reader actually emitted.
- `added` counts new or reappearing files. `changed` counts current files with a new revision, including a changed source trail, disposition or extractor version. `reused` counts current files whose revision remained unchanged. `missing` counts previously current files absent from a complete scan. `failed` counts current failed reads or decodes and is included in `unresolved` alongside unsupported and ambiguous files. `cached` counts files whose fingerprint, extractor version and classification permit the last outcome to be reused. `evaluated` counts fresh dispositions, including exclusions. `revisionsAdded` counts new evidence records. A move may reuse decoding while creating a new location revision.
- Keep the source closed while importing. Refresh checks source bytes even when size and modification time appear unchanged. The extractor version is part of the cache key. Binary attachments are inventoried and fingerprinted where readable. Their bytes are never stored. Author labels overlap and never contribute to measured word totals.

**Back up and restore.** The database holds manuscript text, historical revisions, metadata and author decisions in ordinary SQLite. Keep the database, reports and exports private. The backup command makes a consistent SQLite snapshot and checks integrity and foreign keys on the reopened copy. Copy a verified backup to a separate private backup destination alongside your source backups. To restore, select a fresh destination and run `tomoe backup "$backup" "$fresh"`, then `tomoe status "$fresh"`. A label export carries the archive identity, stable occurrence references and labels. It complements the complete database backup.

### Upgrade an existing CODEX-004 archive

Close both source copies. From the repository root, make a backup with the installed 004 JAR before building the new version. Choose fresh destinations. These commands retain the pre-upgrade snapshot and restore a separate trial database.

```sh
tomoe() { java -jar target/tomoe.jar archive "$@"; }
db="workfiles/archives/tomoe.sqlite"
stamp=$(date +%Y%m%d-%H%M%S)
before="workfiles/backups/tomoe-before-$stamp.sqlite"
trial="workfiles/archives/trial-$stamp.sqlite"
tomoe backup "$db" "$before" && tomoe status "$before" && tomoe backup "$before" "$trial"
mvn clean verify
```

Run each refresh individually. Exit 0 means complete publication. On exit 1 inspect that project's remaining gaps before continuing. On exit 2 stop the attempt. Each project's publication is atomic. Check the trial's coverage, old citations and recovered passages before repeating the same operations on the existing database.

```sh
tomoe refresh "$trial" A
tomoe status "$trial" --project B
tomoe refresh "$trial" B
tomoe status "$trial"
# After verifying the trial and confirming the source copies and live baseline are unchanged:
tomoe refresh "$db" A
tomoe refresh "$db" B
tomoe status "$db"
tomoe backup "$db" "workfiles/backups/tomoe-after-$stamp.sqlite"
```

The 004A fallback runs only after the previous decoder rejects a complex layout. Unchanged successful 004 revisions keep their original citations and extractor provenance. Refresh reevaluates unresolved RTF records under the new rules and preserves earlier gap revisions. No schema migration or project registration is required.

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

[Concept](CONCEPT.md) · [Architecture](ARCHITECTURE.md) · [CODEX-001](CODEX-001-scrivener-inventory.md) · [CODEX-002](CODEX-002-extraction-and-deduplication.md) · [CODEX-004](CODEX-004-persistent-literary-archive.md)

## Local lore extraction

CODEX-006 adds author-only, evidence-backed proposals and offline dossiers on a restored archive. The guide includes the invented demo, historical two-project pilot, exact packet comparison and backup commands. [Local lore extraction](LORE-EXTRACTION.md)

## Resolve identities and query story time

Run `demo=$(python3 scripts/ferry-graph.py)` after building the JAR. Then run `java -jar target/tomoe.jar graph "$demo/archive.sqlite" state < "$demo/state.json"` to inspect possession at midnight with the supporting loan and ordering evidence. For daily work, search the archive, anchor an exact mention, review identity suggestions and establish cited facts explicitly. Back up decisions with `java -jar target/tomoe.jar archive backup "$demo/archive.sqlite" "$demo/backup.sqlite"`. [Entity and chronology commands](ENTITY-RESOLUTION.md) · [Frozen mention diagnostics](MENTION-DIAGNOSTICS.md)

## Trace a mystery through a telling

From the repository root, build the JAR and run the invented ferry story. The script first runs the 007 graph example, then makes a separate archive for the six-beat telling. Each request file contains the citations for that run.

```sh
mvn -o -q clean verify
umask 077
demo=$(python3 -B scripts/ferry-narrative.py)
db="$demo/archive.sqlite"
story() { java -jar target/tomoe.jar narrative "$db" "$@"; }
cat "$demo/register-passage.json"
story import < "$demo/register-passage.json"
story view < "$demo/walk-view.json"
story compare --markdown < "$demo/walk-cut.json"
story first < "$demo/first-before.json"
story first < "$demo/first-after.json"
story view < "$demo/guard.json"
story view --markdown < "$demo/director.json"
story compare --markdown < "$demo/cut.json"
```

The registration selects the exact words “face stayed hidden,” names a beat and attaches its purpose to the mystery thread. The first view shows the approved observation in that telling. In the six-beat example, cutting the witness report removes the audience’s explanation for the guard’s next action. The private comparison and restricted director brief are separate local files. [Narrative records, commands and assessment](NARRATIVE-PLANNING.md)

## Read a scene assessment

The writing-desk report gives three or four short answers and links each one to the exact archived passage. The technical report separately compares Java patterns, a combined model prompt and four focused passes. Both reports open locally after generation. The old blind scoring workflow is retired.

Try the invented ferry example from the repository root with the existing local Maven dependencies.

```sh
mvn -o -q clean verify
demo=$(python3 -B scripts/ferry-narrative.py)
java -jar target/tomoe.jar focus "$demo/archive.sqlite" report ferry "$demo/desk"
open "$demo/desk/literary.md"
```

The command uses the previously registered ferry evidence, chronology and approved screen instruction. It makes zero inference calls. For the private pilot, reproducible commands, results and recommendations, see [Specialized extraction](FOCUSED-EXTRACTION.md).

## Check a draft for literary continuity

Run the invented prose example from the repository root. It opens with the passage in context and shows the two questions the text supports. The revised reading includes an intervening return and a resupply.

```sh
mvn -o -q -DskipTests package
demo=$(python3 -B scripts/continuity-demo.py)
open "$demo/reading/index.html"
open "$demo/revised/index.html"
```

For your own UTF-8 or Markdown file, set `db` to an archive, `project` to its registered alias and `draft` to the file. The checker opens the database read-only. Each HTML file contains its own styling and cited excerpts.

```sh
mkdir -p workfiles/reports
desk=$(mktemp -d "$PWD/workfiles/reports/continuity-XXXXXX")
java -jar target/tomoe.jar continuity start "$db" --project "$project" --draft "$draft" --out "$desk/request.json"
java -jar target/tomoe.jar continuity check "$db" --request "$desk/request.json" --out "$desk/reading"
open "$desk/reading/index.html"
```

To review an archived chapter or binder item, list the choices and use its number or handle in a starter request. The catalog contains private titles.

```sh
java -jar target/tomoe.jar continuity chapters "$db" --project "$project" --out "$desk/choices.json"
open "$desk/choices.json"
java -jar target/tomoe.jar continuity start "$db" --project "$project" --chapter 1 --out "$desk/selected.json"
java -jar target/tomoe.jar continuity check "$db" --request "$desk/selected.json" --out "$desk/selected"
open "$desk/selected/index.html"
```

The rule limits, optional local decisions, registered ferry example and private assessment procedure are documented in [Literary continuity](CONTINUITY.md).

## Request a comparative editorial reading

The offline `editorial export` command writes complete, source-bound Markdown requests. `editorial import` checks a returned answer against its original request. `editorial render` places cited suggestions next to the unchanged Java reading. The author report opens as a local HTML file. [Commands, comparison results and evidence limits](EDITORIAL-COMPARISON.md)

## Local MCP server · ten-minute ferry walkthrough

**A local MCP server controls what it releases. A connected assistant can send that material to its model provider, keep transcripts or pass results to other tools.** Use the invented ferry for client setup. The walkthrough below uses a non-model client and runs entirely on this machine.

From the repository root, build with Java 25 and create a fresh demo directory. Maven needs the pinned dependencies on the first build. Use `mvn -o -q verify` once they are cached.

```sh
mvn -q verify
demo=$(python3 -B scripts/mcp-demo.py)
python3 -B scripts/mcp-client.py "$demo"
```

The client lists the available tools, calls them, follows the guard’s testimony back to the passage, checks the cloak at midnight and opens a separate director session. Each server exits when its client closes stdin. To launch one yourself, configure your local stdio client with the following executable and arguments. A manual launch waits for newline-delimited protocol messages. Press Control-D to finish.

```sh
java -jar "$PWD/target/tomoe.jar" mcp serve --config "$demo/author.json"
java -jar "$PWD/target/tomoe.jar" mcp serve --config "$demo/director.json"
```

The demo creates separate example Codex configurations with absolute paths. Inspect each registration without a chat or model call.

```sh
CODEX_HOME="$demo/codex-author" codex mcp get tomoe_ferry --json
CODEX_HOME="$demo/codex-director" codex mcp get tomoe_ferry --json
```

Use `tools/list` for discovery and `tomoe_status` for the current session’s review and placement handles. If context generation is missing, check the optional local Burr configuration. If startup fails, check the absolute configuration path, snapshot fingerprint, permissions and sidecars. A stale handle requires a new lookup. [MCP setup, tool contract, transcript and verification](MCP.md)
