# Local lore extraction

The `lore` command works on an independent SQLite archive under the repository's ignored `workfiles/reports/` directory. Run the commands below from the repository root with Java 25, Maven and Python 3.11 or later. Source selection, quotation checks, review, dossiers, packet comparison and backup all work offline. Only the three explicitly enabled extractor arms use Ollama.

## Invented demonstration

```sh
mvn clean verify
umask 077
lore() { java -jar target/tomoe.jar lore "$@"; }
tokenizer=workfiles/tokenizers/llama31.json
demo=$(python3 scripts/prepare-lore.py)
db="$demo/archive.sqlite"
lore prepare "$db" "$tokenizer" examples/lore/cases.json
lore run "$db" dev java
lore run "$db" held java
lore preview "$db"
lore find "$db" java Oren "$demo/mentions.json"
handles=$(python3 -c 'import json,sys; print(",".join(dict.fromkeys(row["handle"] for row in json.load(open(sys.argv[1])))))' "$demo/mentions.json")
lore dossier "$db" java "$handles" "$demo/dossier.json"
lore review "$db" java "$demo/review.json"
lore compare "$db" "$demo/demo-rubric.json" "$tokenizer" "$demo/strategy-dossiers.json"
```

Inspect the private JSON files locally. Each handle identifies a cited mention in a project and revision. Select the handles you mean when assembling a dossier. The author owns cross-passage identity decisions. The comparison command groups surface matches per arm for inspection and keeps their individual locations. The author, editor and director contract test uses labelled fixture records, including the two cloak transfers, the attributed statement and the witness's restricted view.

To reproduce the model comparison on invented material, manually start the installed local Ollama service, then use the following loop. Omit any unavailable arm. The arm names map to the exact tags listed below.

```sh
for arm in inkling mistral qwen; do
  lore run "$db" dev "$arm" probe --local-inference || continue
  lore run "$db" dev "$arm" --local-inference
  lore run "$db" held "$arm" --local-inference
  lore run "$db" held "$arm" repeat --local-inference
  lore run "$db" held "$arm" shuffle --local-inference
done
python3 scripts/score-lore.py "$db" > "$demo/held-out-scores.json"
lore stats "$db" > "$demo/run-costs.json"
```

The answer keys cover 28 invented cases. Two development cases have manually seeded authorial-knowledge restrictions. The eligible split is ten development and sixteen held-out cases, including repeated notes kept together. Probe runs use two development inputs. Repeat and shuffle use three held-out inputs with two independent hints each. Their only alternative order swaps those two hints. Focal wording, source IDs, table order and speaker sequence remain fixed. The scorer matches one proposal per labelled fact within its source window, checking direction, evidence and required qualifiers. It also scores qualifier slots independently. Structurally rejected proposals contribute to validation costs. Missing facts on failed windows count against coverage. A structurally valid empty answer counts as an abstention.

## Verified private pilot

For the completed experiment, use the existing review file specified in the completion report. A fresh pilot requires a closed snapshot matching the accepted fingerprint, the same two authorized projects and permission for local inference. The restore helper makes a new owner-only directory and verifies the source and copy against the fingerprint before opening the copy for integrity and foreign key checks. These commands use the accepted snapshot when present on this Mac.

```sh
umask 077
lore() { java -jar target/tomoe.jar lore "$@"; }
tokenizer=workfiles/tokenizers/llama31.json
trial=$(python3 scripts/restore-lore.py workfiles/archives/tomoe.sqlite workfiles/reports/codex-005a.yGyGtaR3/archive.sha)
db="$trial/archive.sqlite"
lore prepare "$db" "$tokenizer"
lore preview "$db"
lore run "$db" pilot java
for arm in inkling mistral qwen; do
  lore run "$db" pilot "$arm" --local-inference
done
lore stats "$db" > "$trial/run-costs.json"
lore compare "$db" workfiles/reports/codex-005a.yGyGtaR3/real-full.json "$tokenizer" "$trial/dossiers.json" > "$trial/packet-counts.json"
lore blind "$db" "$trial/blind-author-review.html"
open "$trial/blind-author-review.html"
```

Press **Lock expectations and open sets** after independently listing each window's expected facts. Assess each anonymous set, record missed facts, edits and hands-on seconds, then choose **Save private judgments**. Use the browser's save dialog to select the same private report directory. Keep the adjacent key closed until judging is complete. Reopen the saved HTML to begin a new review. Browser edits last only until the page closes.

## Source and generation controls

- The manifest records revision, project, occurrence, access-derived selection, labels, literal paragraph blocks, focal coordinates and bounded neighbors. Selection uses seed 6006 directly over eligible current manuscript and research revisions. It takes up to six prose manuscript windows, four research prose windows and two complete recovered complex tables per project. Exact duplicate focal windows enter once. Short scenes remain intact. Larger prose is grouped toward 1,000 exact Burr tokens with a 1,500-token focal ceiling. Oversized indivisible paragraphs/tables and legacy flat tables are counted as exclusions. Similar revisions with different wording can still enter.
- Access and authorial-knowledge restrictions are checked before context expansion. Context comes from the same allowed revision. Table blocks retain their row paths and merged-cell addresses. Opaque paragraph IDs are the only source identifiers supplied to the model. Input, settings and decision records stay in the private workspace. No review history or prior candidates enter a prompt.
- The installed arms are `inkling-2-mini:latest` (d183b1321cb5), `mistral-small3.2:24b` (5a408ab55df5) and `qwen2.5:14b` (7cdf5a0187d5). The harness verifies the installed ID and local residency using the numeric loopback endpoint. Each call uses nonstreaming chat, reasoning disabled, temperature 0, seed 17, an 8,192-token context and a 1,536-token output cap. The schema asks for up to five proposals. One plain-JSON retry is available for a clipped or malformed answer. Valid empty results, partial survivors and answers with zero surviving candidates have separate statuses. Per-attempt latency and native counters include retries.
- Java checks types, role vocabulary, exact quotations, UTF-16 offsets, quoted arguments and current visibility before publishing a transaction. A valid quote can describe a denial, disguise or competing account. Exact text validation cannot decide those meanings. Unknown is an appropriate value. The schema stores a transfer as a single giver/item/recipient claim. A reviewer can add an explicitly supported owner to a transfer correction. Symbolic qualifiers share supporting spans when their value is not a literal phrase.
- Each arm has its own proposals and decisions. Primary reuse requires identical eligible inputs, digest, runtime, prompt, schema and settings. The pilot permits one primary run per frozen window and arm. A separate trial is necessary to evaluate changed model settings. Reruns skip stale entries. Historical, currently permitted evidence remains available by claim ID. The Java baseline uses a short invented development name list and explicit English patterns. It accepts no model output.
- Extraction review, source labels and canon status are independent. Pending and rejected candidates remain inspectable. Accepting a reported account records that extraction decision. The author's canon and reveal decisions remain separate. The director fixture takes an explicit approved revision, claim IDs and literal details. The editor fixture takes explicit independent/derivative source IDs and interval placement. These are scoped internal contract tests.

## Offline review commands

Review, evidence, dossier and blind exports require fresh destination filenames. Lists return ten records by default. Use an offset for the next page.

```sh
lore review "$db" java 10 "$trial/review-page-2.json"
lore evidence "$db" java "$claim_id" "$trial/evidence.json"
lore decide "$db" "$claim_id" reject
lore decide "$db" "$claim_id" accept
lore decide "$db" "$claim_id" correct "$trial/corrected-fact.json"
lore decide "$db" "$claim_id" unreviewed
lore boundary "$db" "$revision" "$literal_author_boundary"
java -jar target/tomoe.jar archive backup "$db" "$trial/reviewed-backup.sqlite"
```

Take `claim_id` and the fact object for a correction from a review export. Use the same schema and valid evidence from that window. Decisions append to history. The evidence export resolves the exact quoted words and paragraph citation after a restart. The broad packet comparison uses the CODEX-005 deterministic selector and identical exact Burr serialization. A rubric may set `completeEvidenceKey` only for an independently specified exhaustive evidence list. Savings are reported when both packets cover that entire list.
