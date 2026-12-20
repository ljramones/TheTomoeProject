# Codex 004 — Persistent literary archive

Work in TheTomoeProject. Read CONCEPT.md, the supplied ARCHITECTURE.md and the current README. Incorporate the architecture update and this commission into the checkout, preserving newer local edits. Implement, test and commit locally. No push.

**Give Larry a way to find a forgotten idea in either novel without rescanning the books each time.** A result should lead to the original binder item, show other copies and remain traceable after edits.

## Start with what exists

Use CODEX-003 at local commit `1c2d2f8` or a descendant retaining its behaviour. Inspect the current checkout and report the revision tested. Preserve later work, the inventory and compare contracts, and the existing test suite (62 tests reported). Use the same reader, word counting, table representation and eligibility rules as compare. Leave nested and merged table decoding for a separate increment. The archive can deliver value with those files explicitly accounted for.

Keep Java 25, Maven and one runnable JAR. Use embedded SQLite with a maintained JDBC driver. Keep SQL and migrations behind a small archive package. Reuse existing readers directly. Avoid scraping CLI output, adding services or introducing AI dependencies.

## What the real novels taught us

**Separate inventory completeness from extraction coverage.** A fully enumerated project with known unsupported files is a valid import. Commit available text and unresolved records together. Use structured reader outcomes internally. For archive add and refresh, document exit 0 for complete, 1 for committed with coverage gaps and 2 for fatal failure without publication. Show publication and coverage separately in the result. Do not abort a two-project run after a known partial success. An incomplete enumeration or fatal read of the binder must leave the previous snapshot intact.

**Keep a recoverable record for every gap.** Store source identity, revision fingerprint when available, extractor version, disposition and any reported reasons. Let status list unresolved entries locally by project and reason without manuscript text. Count distinct affected files separately from reason counts. A first warning can hide a second issue. Retain only evidence the reader supplies. Never substitute empty or partial prose for unsupported text. Make the title discoverable as metadata with a clear body-unavailable indicator.

**Keep project identity in every lookup.** The supplied run shows a native ID shared by A and B with different reported table problems. Key source occurrences by project, item and file identity. Neither a package-relative path nor a native UUID is globally unique. Only share extracted payloads when content and structure agree. Scope failures, labels, historical citations and refresh decisions to the correct occurrence.

**Preserve structure through storage.** Retain the extractor's row, cell, empty-cell and within-cell paragraph boundaries. Index and display text without inventing matches across unrelated cells. A change of column must survive storage and comparison even if flattened words match. Keep exact, normalized and search representations distinct.

## Make this session possible

Use these commands as the target. Small naming changes to fit the existing CLI are fine. Document working equivalents in the README. Use dedicated invented demo fixtures containing “winter ferry”. Preserve existing fixture expectations.

```sh
mvn clean verify
tomoe() { java -jar target/tomoe.jar archive "$@"; }
db="workfiles/archives/demo.sqlite"
tomoe init "$db" --universe tomoe
tomoe add "$db" A "examples/archive/FerryA.scriv"
tomoe add "$db" B "examples/archive/FerryB.scriv"
tomoe status "$db"
tomoe search "$db" "winter ferry"
```

Use a disposable demo database distinct from Larry's real archive. In the README, use a demo-specific filename for the invented projects. The following placeholders come from search results.

```sh
tomoe show "$db" "<passage-reference>"
tomoe label "$db" "<occurrence-id>" --add worldbuilding
tomoe search "$db" "winter ferry" --label worldbuilding --project A
tomoe refresh "$db" A
tomoe backup "$db" "workfiles/backups/demo-copy.sqlite"
```

## Build the smallest useful archive

**Register and import.** Bind one database to one named universe. Refuse to overwrite it on init. Give each source a durable internal identity and a unique alias. Reject accidental duplicate registrations, alias rebinding and writes inside source packages. Accept the same source forms as inventory. Keep each project's native IDs scoped locally. An item may have multiple files. Preserve item hierarchy, branch, role, relative path, access and extraction status, even for files with no searchable text.

**Retain evidence.** Keep original extracted wording and stable paragraph positions. Store matching keys separately. Reuse identical text across occurrences without merging their metadata. Keep revision-specific citations resolvable across application restarts and later edits. Preserve historical source locations. Avoid storing original binary attachments. Track the extraction version and source fingerprint. A change to decoding rules must allow previously unsupported or wrongly decoded content to be reconsidered.

**Refresh safely.** Make updates atomic per project. An unchanged refresh should reuse extracted text and create no duplicate revisions, occurrences or hits. Reconcile reordered and renamed items by reliable identity. Flag ambiguous matches without transferring labels by guesswork. Only a complete enumeration can mark missing items historical. A failed or interrupted scan must preserve the previous usable state. If a changed file cannot be decoded, flag it and retain its last good text as history only. Report added, changed, reused, missing and failed counts. Document their definitions.

**Find and inspect.** Support case-insensitive literal phrase search of titles and extracted text, including Unicode, with project, branch, file-role and optional label filters. Search the database without reopening sources. Default to current material outside trash. Show coverage warnings even on zero hits. Group exact repeated passages while listing every source and paragraph reference. Keep variants distinct. Give stable ordering and JSON for search and status. Keep body text out of default output. An explicit local show command should return the cited passage, surrounding context and source trail, with current or historical status.

**Let Larry organize ideas without reorganizing Scrivener.** Support adding, listing and removing multiple labels on an occurrence. Use manuscript, worldbuilding, research, planning, exploration and authorial-knowledge. Include an unclassified filter. Do not infer intent from folder names. Preserve labels across reliable moves and edits and keep them off independent copies. Allow browsing by label without a query. Export author labels with stable references to private JSON. No automated canon decisions.

**Protect private work.** Keep databases, sidecars, exports, reports and backups under ignored workfiles/ for real runs. Make a consistent snapshot using SQLite-supported backup or equivalent. Refuse overwriting an existing destination. Verify the backup reopens independently with history and labels intact. Document how to restore to a fresh location and recommend a separate private backup destination. A search index is rebuildable. Historical revisions and author decisions are not.

## Demonstrate the result

Use synthetic projects for mutation and failure tests. Exercise the packaged CLI across separate processes.

1. Import two projects sharing a native ID and a copied note. Add an extra sentence to one copy. Show grouped common text, both source trails and the variant. Ensure another universe stays isolated.
2. Label one occurrence twice. Move and retitle it, edit the body, then refresh. Resolve the old citation and the new one. Verify labels, filtering and unchanged repeat scans. Search successfully with the source copies offline.
3. Exercise a deleted item, a changed but unreadable file, a failed scan, a transaction rollback and a changed extraction version. Confirm that stale text never appears as current and an incomplete scan cannot erase a project's history.
4. Use the same native ID and relative path in two different projects with distinct unsupported reasons. Import both, restart and verify both gaps. Retry an unchanged scan without redundant decoding. Simulate an extractor upgrade that recovers only A without source edits. Verify one new searchable occurrence, B still unresolved, unchanged labels and no duplicate hits. Retain historical evidence of the gap. Use a test reader for the upgrade.
5. Round-trip active-font text and simple tables with empty cells, internal paragraphs and changed column placement. Compare original extracted text and structure with the stored result after reopening. Check that zero-result searches still disclose gaps.
6. Reopen a backup, check label export and run the full Maven suite. Verify inventory and compare still work.

## Check the two real imports

Use the following reported CODEX-003 observations to check the same unchanged inputs. Keep the measurements out of production logic and public fixtures. Explain source or version drift instead of forcing a match.

| Measure | A | B | Combined |
| --- | ---: | ---: | ---: |
| Binder items | 250 | 258 | 508 |
| Inventoried data files | 225 | 224 | 449 |
| Eligible file occurrences | 187 | 186 | 373 |
| Eligible words | 340,165 | 288,736 | 628,901 |
| Unsupported files | 9 | 5 | 14 |

- Reconcile all 449 files exactly once. Expect 373 eligible, 8 extracted trash, 54 deliberate exclusions and 14 unsupported. Keep trash outside default search. The 526 files checked for package preservation include material beyond the inventory scope.
- Of 14 unsupported files, CODEX-003 reported 7 nested only, 5 merged only and 2 with both. Reconcile with available diagnostics. Do not infer the complete feature split from the 14 first warnings.
- Match the eligible branch totals of 250,852 manuscript, 368,759 research and 9,290 other words. Research body text alone contributed 368,260 words. Include it in default search regardless of its file role. Never assign author labels from branch totals.
- Match all eligible source occurrences and their extracted text and paragraph structure against the same reader after reopening the archive. Use local comparisons or fingerprints without printing content. A normalized view of 348 documents and 622,051 words is a comparison statistic only. All 373 occurrences must remain individually addressable.
- Confirm that the unchanged refresh adds no revisions or occurrences and retains all outstanding gaps. Verify a research-body hit and a zero-hit query in a fresh process with coverage shown. Do not depend on timing alone to demonstrate reuse.

For the two authorized real Scrivener copies in workfiles/, confirm Git exclusion first. Reuse their original A/B mapping if known. Do not guess between ambiguous copies. Keep the real database separate from demos. Run initial import, a fresh-process search, unchanged refresh and backup verification locally. Never edit real projects or add test labels to the author's records. Confirm source preservation. If the copies are unavailable, complete the synthetic work and state what remains unverified.

Report aggregate coverage by project, binder branch and file role, searchable words, unresolved files, repeated passages, database size, initial and repeat timings, and extraction reuse. Explain differences from the same checkout's inventory and comparison scope. Keep titles, paths, search terms, excerpts and private reports out of Git and the completion message.

Update the README, inspect staged files, commit the intended work and return the commit, tests, limitations and commands for Larry. Stop once local rediscovery works. Leave semantic matching, automatic identification of unused ideas, lore inference, token budgeting and production exports for later commissions.
