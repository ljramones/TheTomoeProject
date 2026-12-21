# Literary continuity at the writing desk

The author report opens on the draft paragraph behind the strongest finding. Expand **Read in context** to see each quotation in its original paragraph. A closed inventory can yield an arithmetic contradiction. An unexplained change of holder usually yields a question. Relevant denials and repeated wording can be inspected even when there is no actionable finding.

The README gives the commands for an ordinary draft or an archived selection. The self-contained `index.html` and `review.json` contain private text. The adjacent `diagnostics.json` records premise stages, citation checks, archive scan size and elapsed time. Export to a fresh directory under `workfiles/reports/`. The checker has no inference or network adapter.

## Choosing the scope

The starter fixes the archive universe UUID, registered project, file or current archive revisions, and report audience. An external draft path in a handwritten request resolves relative to that request. Blank lines and Markdown headings delimit paragraphs. Soft-wrapped lines, CRLF and Unicode retain their original positions. JSON gives the paragraph's absolute UTF-16 offset in the draft, one-based paragraph and line, and half-open UTF-16 citation offsets within the paragraph. Archived citations use the revision's paragraph numbering and the archive's readable text projection.

The chapter picker groups current readable primary texts beneath an explicitly chapter-labelled binder node. Other entries appear as binder items. For a specific passage, replace the starter’s selection with `"spans": [{"revision":"REVISION","first":3,"last":5}]`. A replacement draft also accepts `--replaces REVISION` on the starter. The project and current revision must resolve. For cross-book evidence, explicitly list additional registered aliases in `evidenceProjects`.

The in-memory overlay withholds each selected or superseded occurrence and its revision lineage. It compares earlier draft statements internally. The independent search examines all eligible paragraphs in the selected projects without a ranked shortlist. It includes current primary text and notes, excludes synopsis, trash, planning and authorial-knowledge labels, and keeps source bindings separate. Normalized draft or superseded wording embedded in a longer note blocks that sentence. Other sentences in the note stay available. List known derivative paragraph citations in `dependentParagraphs` to exclude them entirely. A matching sentence is a locator of uncertain origin. The tool cannot establish independent authorship of a paraphrase.

Graph facts, identity decisions and their required sources must survive the overlay. Only current reviewed records can supply graph authority. A cached answer, proposed alias or 008A model suggestion supplies no premise. The existing 008A author-only assessment remains available independently.

## What each check can establish

| Family | Working evidence and boundary |
| --- | --- |
| Quantities | A stated container, count and unit followed by explicit additions or removals of that set. Closed or sealed inventories can produce a contradiction. An open container can produce a resupply question. Unknown intervening actions break the chain. Casualty totals, overlapping subgroups and unit conversions are outside this grammar. |
| Possession | A named giver and recipient with a completed loan, handoff or return, followed by use of the same described object. A plan supplies no transfer. A different object, an explicit return or an unrelated intervening action can clear the question. A matching archive handoff of unknown date supplies a locator. It cannot establish a current holder. |
| Identity and relationships | An explicit assumption followed by a kinship denial stays an account. Repeated titles never merge people. With two selected graph occurrences, an active reviewed identity link can raise a question about a draft sentence saying the two people were different. Undo removes that premise. |
| Time and location | An exact local clock time and ISO date, physical presence in a named city, and an immediately adjacent same-instant reference to another city. Pronoun ambiguity and fictional exceptions keep this a question. The registered event graph provides relative ordering for possession and experience. General travel time, ages and cross-calendar arithmetic remain outside coverage. |
| Knowledge and attribution | Directly opposed, adjacent quotations can be shown as competing versions of a condition. Personal knowledge requires the selected viewpoint, thread, exact first-person statement and a reviewed experience at the cutoff. Hearing an allegation supports attributed speech. A personal sighting needs its own evidence. |
| Narrative disclosure | Accepted setups, alternatives, dependencies, reveal boundaries and approved director wording in an existing 008 telling. A literal registered confirmation can be flagged before its boundary. Replacement or explicit cut/move uses 008’s impact comparison. Paraphrased reveals and unregistered mysteries remain unassessed. |

The rule vocabulary is deliberately bounded. Counts describe recognized claims or transitions within each family. Zero comparisons means there was no pair the rule could evaluate. A checked passage can still contain an issue outside these rules. Typed fictional constraints currently enter through registered narrative requirements, exceptions and graph ordering.

## Optional qualifications and decisions

An author can narrow one possession question by selecting a completed handoff in `priorTransfer` with its exact `ref` and sentence-start `offset`. This selects the handoff as prior to the draft. Set `persistPossession` to `true` to test continued possession. Other matching handoffs of uncertain order prevent a definite derived holder. Later draft transfers take effect in the local chain.

Optional request fields may be omitted or set to null. `telling`, `placement` and `boundary` select narrative position. `storyEvent`, `item` and `wearer` bind a use to reviewed graph handles for possession. `viewpoint`, `thread` and `statement` bind a unique first-person sentence to a reviewed experience. `identity` accepts `left` and `right` occurrence handles. `edit` takes the existing 008 cut or move operation. A replacement at a registered placement rechecks the effect of losing its cited setup. Story time and placement are separate inputs.

Generate a separate request with `audience` set to `director` for an approved screen reading. An explicit telling and placement are needed for any release. Its HTML and JSON contain only the permitted wording at the cutoff. Private findings, raw quotes, draft text, identity handles and hidden DOM data are excluded.

A card shows its review key. Keep optional decisions in a separate local record. To see the result, rerun into a fresh directory with that record.

```sh
java -jar target/tomoe.jar continuity decide "$db" --report "$desk/reading" \
  --key "$key" --action intentional --reason "Deliberate discrepancy in this telling" \
  --decisions "$desk/decisions.json"
java -jar target/tomoe.jar continuity check "$db" --request "$desk/request.json" \
  --decisions "$desk/decisions.json" --out "$desk/second-reading"
```

Actions are `defer`, `dismiss`, `intentional`, `repair` and `undo`. Use the same command and key with `--action undo` to reverse a decision. The record contains the reason, scope, draft anchor, evidence and premise version. Unrelated line shifts preserve a decision. Changed supporting wording, a changed assumption or a changed reviewed dependency can reopen it. A repair acknowledgement leaves a continuing problem visible until checking the text clears it.

## Reproduce the assessment

```sh
mvn -o -q clean verify
demo=$(python3 -B scripts/continuity-demo.py)
open "$demo/reading/index.html"
ferry=$(python3 -B scripts/ferry-narrative.py)
registered=$(python3 -B scripts/continuity-ferry.py "$ferry")
open "$registered/registered-loan/index.html"
controls=$(python3 -B scripts/continuity-cases.py "$registered")
open "$controls/results.json"
```

The first run uses ordinary prose with an empty registration history. Its sealed tin starts with three tokens, then four leave. A separate character wears a scarf after lending it away. Enabling possession persistence changes only the second reading. Adding two tokens before the removal and returning the scarf before it is worn clears both. The registered run uses a new copy of the invented ferry and exercises timeline, knowledge and boundary decisions through the packaged CLI.

To repeat the accepted private trial on this Mac, run the following from the repository root. The last line printed is the local HTML path. The harness verifies the accepted archive fingerprint, creates a fresh byte-identical restore and checks SQLite integrity. It verifies the original 008A locations against current revisions. Protected source files, accepted fingerprints and prior pilot files are checked again after both readings.

```sh
python3 -B scripts/continuity-pilot.py workfiles/archives/tomoe.sqlite \
  workfiles/reports/codex-008-ioyo2oe1/preservation.json \
  workfiles/reports/codex-008a-i7z8yrdp
```

## Assessment

The accepted baseline was `a6f4be9`, following `38a343c`. Its offline suite passed 133 tests, including 16 packaged CLI checks. The completed continuity build passed 143 tests, including 18 packaged CLI checks, with zero failures, errors or skips.

The 27 labelled cases include changed names, numbers and wording. Thirteen cases run on plain prose and fourteen use the registered ferry or a controlled change to its author records. Positive means the specified category of finding appeared. A clean control expects no alert. An abstention expects the available premises to be insufficient.

| Family | Contradictions | Questions | Competing accounts | Clean controls | Valid abstentions | Missed | Spurious |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Quantity | 1 | 0 | 0 | 1 | 1 | 0 | 0 |
| Possession | 0 | 2 | 0 | 3 | 1 | 0 | 0 |
| Time and location | 0 | 1 | 0 | 0 | 1 | 0 | 0 |
| Knowledge and attribution | 0 | 1 | 1 | 2 | 1 | 0 | 0 |
| Identity and relationships | 0 | 1 | 0 | 1 | 3 | 0 | 0 |
| Disclosure | 0 | 2 | 0 | 4 | 0 | 0 | 0 |

Regression checks also cover stale evidence, copied text inside longer notes, counterevidence beyond twelve matches, repeated wording, Unicode, line shifts, escaped HTML, material changes and explicit undo. The restricted ferry output is compared byte for byte before and after a private-only identity link. With the grant removed or unavailable, private details stay out of both serialized formats.

The private smoke test verified the three original paragraph locations on a byte-identical restore. The expanded reading covered all 82 paragraphs of their one binder text. Its parent was a part and the available structure did not establish a chapter boundary or the preceding chapter. Each run searched 11,405 eligible paragraphs elsewhere in the selected project. The smoke test took 324 ms and the expanded review took 282 ms before writing the output files.

Both private readings detected one kinship denial. It is available in context as a reading note. Neither reading had an independently comparable claim, an actionable finding or a registered disclosure clearance. The expanded reading exposed 83 groups of repeated wording through 318 checked archive locators. All locator excerpts and the reading note resolved to the reported UTF-16 spans. Running the check again produced identical HTML and review JSON. Real precision, recall and editorial time saved remain unmeasured.

Ten accepted fingerprints and 580 additional source and prior-trial file checks matched before and after processing. The working archive also retained its original fingerprint. The literary reports and the case-by-case diagnostics remain local.

For 010, keep the request and finding JSON as the local interface. A chapter picker, **Read in context** and reversible decisions can use it directly. A coverage summary should accompany any zero-result reading. Broaden the prose rules using fresh positive and clean examples before adding new automated judgements.
