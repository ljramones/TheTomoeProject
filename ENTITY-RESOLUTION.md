# Local entity, relationship and chronology workflow

Run from the repository root with Java 25, Maven and Python 3. The packaged `graph` command reads one JSON object from standard input and emits JSON. Use `</dev/null` for an empty request. Reports and databases belong in the ignored `workfiles/reports/` directory. The graph works entirely from archived evidence and local decisions.

## Run the ferry example

```sh
mvn -o clean verify
umask 077
demo=$(python3 scripts/ferry-graph.py)
db="$demo/archive.sqlite"
graph() { java -jar target/tomoe.jar graph "$db" "$@"; }
graph lookup < "$demo/lookup.json"
graph relations < "$demo/relations.json"
graph path < "$demo/path.json"
graph timeline < "$demo/timeline.json"
graph state < "$demo/state.json"
graph inspect < "$demo/inspect.json"
graph search < "$demo/search.json"
graph queue --summary < "$demo/queue.json"
graph preview < "$demo/preview.json"
```

The script creates two invented source packages, registers them in a fresh archive and starts a separate JVM for each author action and query. Its fixtures use a shared native binder UUID across books. The evidence, typed names and author confirmations are scripted. Candidate generation runs before identity decisions. The comparison key covers selected named and object mentions, including the later namesake, the office and the concealed wearer. The assessment JSON records candidate inclusion and errors separately from the identity decisions and temporal answers. Nothing in the script operates on the novels.

The early Vale and Reed become one reviewed identity, supported by a cited alias. A later Vale holds an office with its own identity. The last established loan places the cloak with the early Vale at midnight only under the possession-persistence assumption. The loan cites Oren as owner. Nia saw a cloak through fog and could not see a face. Her later statement remains testimony. Guild membership precedes the loan in story time and has a later disclosure location. Founding is a plan. The editor request grants only the first three source revisions and omits the passenger identification, later aliases and return.

## Everyday operations

Start a new study by restoring a verified independent archive snapshot into a fresh report directory. For an existing SQLite archive, `java -jar target/tomoe.jar archive backup SOURCE.sqlite workfiles/reports/STUDY/archive.sqlite` makes and verifies a consistent copy. Set `db` to the copy, then run `graph init </dev/null`. Initialization and repeat registrations are idempotent. Every graph write is one SQLite transaction. Archive backup also preserves the original lore, expectations and decision history.

1. **Find evidence.** Send `{"text":"Vale","offset":0,"limit":10}` to `graph search`. It pages over literal source positions using the archive's folded paragraph search keys. Inspect the returned paragraph, citation and UTF-16 character offset. This search covers all eligible occurrences, including copies. It has no retrieval shortlist. Use `graph show` with `{"ref":"REVISION:p1"}` to inspect the source.
2. **Register a mention.** Send `{"ref":"REVISION:p1","text":"Vale","kind":"person","offset":12}` to `graph anchor`, substituting a citation and offset from search. For a recovered cell, supply its exact `cell` address instead of an offset when the literal is unique there. Registration rejects ambiguous positions and fabricated wording. Use `graph decision` with `{"action":"create","a":"MENTION"}` for a provisional entity. A handle selects a specific occurrence even when another book uses the same native identifier. Existing 006 mention handles resolve to their cited evidence.
3. **Review identity.** Use `lookup`, `queue` and `inspect`. A lookup includes a short handle that resolves within the visible database. Each suggestion carries both cited mentions, its reason, common role/context clues, affected claims and applicable contrary or prior decisions. Conservative NFC and case folding preserve original spellings. Honorific comparison proposes candidates while retaining the full title. Equal spelling, shared associates, an office or elapsed time alone never commits a link. `queue` defaults to open items. Set `"history":true` to include reviewed pairs. Select `{"action":"link","a":"MENTION","b":"ENTITY_OR_MENTION","ref":"REVISION:p1"}` to confirm. `distinct` constrains the complete linked groups. `reject` declines one suggestion and `defer` records an open question. `history` shows the cited decisions. Revoke one with `{"action":"undo","target":DECISION_NUMBER}`. A fresh confirmation can restore a revoked link.
4. **Correct a misplaced mention.** Send the same `{"id":"MENTION","to":"DESTINATION"}` request to `preview`, then `move`. Omit `to` to separate the mention. The preview lists affected and directly bound claims, dated decisions, incident links and the components that survive removal. When this would break the sole evidence path among other mentions, explicitly choose `confirmRemaining:true` to record their continued association or `allowSplit:true` to leave them separate. The history retains retired links. A reviewed identity can retain its original handle when its initial mention moves. Current relationships are rebuilt from the original arguments after each decision.
5. **Register a missing claim.** `graph claim` accepts a paragraph `ref` and a 006 `fact` object. Use block `P1`, minimal exact quotes and literal qualifiers. For a transfer the subject is the giver, the value is the item and `qualifiers.recipient` identifies the recipient. A cited author may also record `holds_office` or `founded`. An author entry is an accepted extraction in the existing lore store. Its `sourceClaim` number can be passed to `lore evidence` and `lore decide` for correction, rejection or reversal. An explicit `graph decision` with `{"action":"establish","a":"CLAIM"}` is separately required for world state. Missing attribution, plans and reported accounts cannot establish a world event through identity resolution.
6. **Inspect connections.** Use `relations` with an `id` and optional `accounts:true` to include proposals, testimony, plans and disputes. Direction, original roles, source labels, review state, permissions, identity evidence and citations travel with the claim. Inverse predicates are display labels. `path` takes `from`, `to` and an optional established event `at`. Returned steps represent direct roles in a cited proposition. A two-hop path makes no additional claim about the people at its ends.
7. **Add chronology.** A `before` decision takes event `a` followed by event `b`. Reverse the endpoints to record “after.” A `date` decision takes an event, `precision`, optional literal `wording` and, for comparable bounds, `calendar`, `lo` and `hi`. Use integer ordinals in a named calendar with one unit, or ISO date strings in the `iso-gregorian` calendar. Exact bounds must coincide. Overlapping intervals and same-day events have no inferred strict order. Approximate and unknown times add no numeric order. `disclose` records a source-order ordinal and cited revision independently. `starts` and `ends` relate a claim to its inclusive start and exclusive end events. A dated path requires every step to be valid at the point. Each chronology issue includes its evidence chain. Resolve incorrect assertions by explicit undo.
8. **Ask about possession.** Use `state` with `item`, event `at`, `boundary` set to `before` or `after`, and optional `carry:true`. Immediately after an established transfer the recipient is directly evidenced. Otherwise carry-forward requires the stated assumption and a unique consistent last transfer. Unordered competing transfers yield alternatives. Ownership, perception and other relationships do not inherit that rule.

Paged queries default to ten rows with `offset`, `limit`, a total and remaining count. Each returned path includes all of its steps. Append `--summary` for aggregate output. The database holds the append-only decisions. Opening a new process rebuilds the current projection without updating the source.

## Private 006 pilot and blind review

Use an independent verified copy of the completed 006 pilot, which contains the frozen windows, runs, immutable quotations, qualified facts, per-arm review history and occurrence-based handles. The store has optional literal time and before/after wording. Confirmed cross-source identity, world status, comparable calendars and first disclosure generally require author decisions.

Set `arm` to `java`, `inkling`, `mistral` or `qwen` to examine an arm alongside author entries. Decisions belong to the selected arm. `assess` returns aggregate upstream types, argument spans, ambiguous arguments, candidate reasons, time coverage and stale counts. `seal` with an `output` path under the private reports directory writes the full review queue to a fresh owner-only file. Leave those files closed while judging the 006 sheet.

Ordinary graph queries withhold pilot proposals until expected facts for their source window have been independently locked. Use `blind-source` with `{"window":1}` for source only. When ready, `lock` accepts `{"window":1,"expected":"your independently recorded facts or none"}` and binds the entry to the frozen window fingerprint. The original 006 blind sheet remains independent. A 007 lock does not accept a claim, link an identity or establish canon.

Restricted projections additionally require author `permit` decisions citing the allowed revisions, followed by a request containing an explicit `scope` list of those revision IDs. A grant may be undone. Authorial-knowledge, reveal-restricted and stale sources remain excluded from restricted views. Filtering takes place before resolving aliases, expanding paths and counting visible candidates. The actual pilot has no authored disclosure grants. All real assessment is private and author-only.
