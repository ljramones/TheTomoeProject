# A second continuity reading

Open the local author report from the repository root.

```sh
study="$PWD/workfiles/reports/editorial-study-r3vlqt0g"
open "$study/reading-desk/index.html"
open "$study/reading-evaluation/technical.md"
```

The first file shows the draft passage, the editorial question and its alternative reading. Expand a card to inspect the original revision-bound evidence. The optional Java reading contains the wording matches. The separate technical evaluation covers the experiment. Per-case JSON and exact returned answers remain alongside the private requests.

## Export, return and read

The already-prepared advanced-reader requests are `$study/selected/F.md` (full selected references), `$study/selected/P.md` (compact references) and `$study/same-item/F.md` (draft alone). Each request includes all 82 draft paragraphs. Invented requests are under `$study/pair-01/problem/` through `pair-07/control/`. Only the Markdown file is needed for a reading. Start each reading with a fresh conversation. Preserve the request line in the returned answer. The manifest is a private local source map.

To export a new pair from the verified restore, run these commands after building with `mvn -o -q clean verify`. For another draft, first create a 009 author request with `continuity start` as described in the README.

```sh
study="$PWD/workfiles/reports/editorial-study-r3vlqt0g"
db="$study/archive.sqlite"
work=$(mktemp -d "$PWD/workfiles/reports/advanced-XXXXXX")
bundle="$work/requests"
java -jar target/tomoe.jar editorial export "$db" \
  --request "$study/request.json" --references previous-item \
  --tokenizer workfiles/tokenizers/llama31.json --out "$bundle"
```

Save the two answers as `$work/full-answer.md` and `$work/compact-answer.md`. To use the packets already prepared, set `bundle="$study/selected"` before importing. Use the same model/version label for readings that belong in one comparison. Each output directory must be fresh.

```sh
reader="my-advanced-reader-version"
java -jar target/tomoe.jar editorial import "$db" --bundle "$bundle" --arm F \
  --reader "$reader" --answer "$work/full-answer.md" --out "$work/full"
java -jar target/tomoe.jar editorial import "$db" --bundle "$bundle" --arm P \
  --reader "$reader" --answer "$work/compact-answer.md" --out "$work/compact"
java -jar target/tomoe.jar editorial render "$db" --bundle "$bundle" \
  --full "$work/full" --compact "$work/compact" --out "$work/reading"
open "$work/reading/index.html"
```

With `--references none`, only F is applicable. With an explicit eligible revision, F includes the eligible primary manuscript paragraphs of that revision. Identical full and compact evidence produces one request. `render` also works offline with either answer or with Java alone. A mismatch in the request key, packet bytes, source database, revision mapping or original draft fails validation. A missing external request line, empty answer or unparseable review is retained for inspection. An optional local run requires an explicit command and the installed, pinned Qwen model.

```sh
java -jar target/tomoe.jar editorial local "$db" --bundle "$bundle" --arm P \
  --local-inference --out "$work/local-compact"
```

## Scope and method

The starting point was `f410791` with 143 passing tests, including 18 packaged CLI tests. The 27 labelled 009 scenarios remain regression cases. Java covers explicit quantities and possession, identity, exact time/location, attributed knowledge and registered disclosure or revision dependencies. Its conservative grammars miss ordinary paraphrases, implicit opportunities to observe and unregistered story-time relationships. The private 009 report reproduced byte for byte on a fresh independently verified copy. It covered one binder item, 82 paragraphs and 11,405 eligible paragraphs elsewhere. One denial remained attributed. There were 318 matching-wording locators across 83 groups, zero independently comparable claims, zero internal comparisons and zero actionable findings. Continuity remained unassessed under the applicable rules.

For the private pair we selected the first 16 paragraphs of the unique immediately preceding eligible sibling under the same binder parent, before retrieval. Six paragraphs failed whole-paragraph independence or eligibility. F contained ten paragraphs. P admitted eight. These are full **selected references**. Adjacency establishes neither a chapter boundary nor story time. The same-item run used the complete draft without independent references. Java retained its normal, wider access throughout. None of its findings, diagnostics, prior experimental assessments or gold labels entered the model packets.

P used 005 ranking and packet admission on the bounded source, queried by up to twelve non-stopword terms in descending draft frequency. The source-ordered union fits a 2,000-token reference allowance. A table must fit as a unit. Draft lineage, embedded draft sentences, known derivative paragraphs and restricted material are withheld. Paraphrased copies with unknown provenance remain an independence limitation. The complete serialized input and its fixed, draft and reference components are counted separately using the pinned BurrToken Llama 3.1 definition. Components can differ slightly from the joined count at token boundaries.

All three private requests, fourteen invented problem/control runs per arm and two repeated requests per arm used separate one-message chats with the installed `qwen2.5:32b`, digest `9f13ba1299afea09d9a956fc6a85becc99115a6d596fae201a5487a03bdc4368`, Q4_K_M, Ollama 0.40.17. The resident context was 32,768, output cap 900, temperature zero, seed 17 and thinking disabled. Repeats reused the exact request bytes. The provider-independent import applies to ordinary Markdown. Synthetic importer tests exercise that plumbing separately from actual model results.

The final importer resolves individual IDs and inclusive ranges, rejects other packets and quotations at the wrong location, and withholds self-corroboration. It reparses the preserved raw responses when rendering. The frozen runner’s initial parse and all raw answers remain available. Only source text from the archive/draft appears as quoted evidence in the cards. An answer’s question, interpretation and alternative retain their author-only suggestion status. A matching citation verifies a location. A conservative grouping uses affected paragraphs, issue family and supporting IDs. Different interpretations remain visible, and uncertain overlaps remain separate. The hybrid consists only of J and P. The comparison desk can additionally display full-only and draft-only leads.

Optional `--constraints registered` supplies existing reviewed 007 facts and their authority equally to both arms, limited to eligible sources and decisions. For a telling and placement, only wording released by the existing narrative view at its cutoff may supplement the draft. Director requests are rejected. A synthetic control registers two opposite author-established states at the same time for linked occurrences and flags their conflict. A denial of kinship, a repetition and an upbringing record retain their separate holders and evidential bases. None establishes biological parentage.

## Evaluation

Seven new paired problems and controls were frozen before generation. Each had fourteen intervening distractors and a predeclared target, necessary citations, plausible alternative and forbidden inference. The problem on public disclosure required joining a restriction with a distant identifying detail. The kinship case deliberately lacked a birth record. The implementing assistant read the invented answers independently of Qwen and recorded the semantic judgments. There was no separate grader call or author scoring. The assessment checks meaning against the fixtures and counts each supported issue once. An answer that identifies the intended subject but omits a required citation or dismisses a viable alternative earns no supported detection. An accusation contradicting an explicit resolution is false. Remaining unsubstantiated questions count as unresolved. A quarantined proposal is excluded before semantic scoring. Empty results caused by insufficient evidence earn no clean-abstention credit. The scoring ledger is bound to invented answer digests; new generations require new judgments.

### Observed outcomes

| Primary invented arm | Supported / 7 problems | Clean abstentions / 7 controls | False accusations | Unresolved suggestions | Duplicate proposals | Quarantined proposals | Cards to inspect |
|---|---:|---:|---:|---:|---:|---:|---:|
| Java | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Full selected references | 1 | 0 | 10 | 9 | 3 | 3 | 22 |
| Compact references | 3 | 0 | 7 | 5 | 0 | 1 | 15 |
| Java + compact | 3 | 0 | 7 | 5 | 0 | 1 | 15 |

Java had no eligible comparison on any of these 14 drafts. All 35 local requests completed. No Java findings were duplicated or suppressed in this cohort. The hybrid added three supported issues over Java at the cost of reviewing fifteen extra cards. Its other suggestions included false accusations on clean drafts. All four repeats had the same scored outcome as the first request; three were byte-identical.

Compact alone earned full credit on the handoff, mistaken witness and early identity reveal. Full alone earned credit on kinship. Compact had both kinship premises but cited only the register, so that difference was citation/interpretation loss. Compact retained ten of eleven necessary premise locations across the seven problems. It dropped the distant revision log on the cut setup. Both readers also misquoted that draft and were quarantined. Neither reader earned a fully supported issue on flashback or resource accounting. Both found the vial-count tension but omitted the required whole-vial premise, even though both had it. The per-family totals, control adjudications and costs are in the local technical report.

**Invented before and after.** Before the hearing, a camera lingers on a distinctive brooch. The compact reading cites both the rule delaying the envoy’s identification and the earlier passage that makes the brooch recognizable. In the control, the coat covers the brooch and the camera stays on plain gloves. The intended issue is resolved. Both readers still questioned the reveal.

| Scope | Calls | Burr input | Ollama input | Ollama output | Seconds |
|---|---:|---:|---:|---:|---:|
| Private draft only | 1 | 4,252 | 4,471 | 683 | 71.9 |
| Private full selected references | 1 | 4,890 | 5,132 | 646 | 63.8 |
| Private compact | 1 | 4,774 | 5,007 | 718 | 69.1 |
| Invented primary full | 14 | 7,208 | 8,154 | 4,845 | 272.7 |
| Invented primary compact | 14 | 5,092 | 5,720 | 3,512 | 192.4 |
| Invented repeats, both arms | 4 | 1,730 | 1,949 | 989 | 45.9 |

On the private draft, five same-item proposals cited only their own affected spans. Full selected references produced five location-checked leads and compact produced one. Four other compact suggestions failed citation checks. The combined author desk has six cards, with one possible overlap. The Java-plus-compact view adds one card. Private precision, equivalent-quality savings and time saved remain unmeasured. The private compact request reduced Burr input by 116 tokens (2.4%), and generated more output. Across primary invented requests the input reduction was 2,116 tokens (29.4%) with different editorial results.

For CODEX-010, keep Java as the default for arithmetic, registered constraints and precise chronology. Make a compact second reading an author-invoked option for a specific transfer, witness opportunity or disclosure question. Offer full selected references when a review requires an independent document and separate testimony, or when compact retrieval missed a revision or setup. Keep all alternatives and citations inspectable in either mode. The false alarms on every clean control argue against automatic routing or generating a correction from a model suggestion.

## CODEX-010 interface

Read the existing `review.json.scope`, `findings`, `readings`, `repeatedWording` and `coverage[family]` fields. Each family already exposes `detected`, `eligible`, `compared`, `issues`, `status` and `detail`. Use the versioned `comparison.json` companion for `draftParagraphs`, `javaNormalEvidenceParagraphs`, `independentReferenceParagraphs`, `independentlyComparableClaims`, `internalCompared`, `javaCompared`, `javaFindings`, `javaStatus`, `fullCompactStatus` and per-arm completion and citation status. A distinct family/anchor can have both an internal and an external comparison. Display “no eligible comparison” when none was possible, and “checked without findings” when a comparison actually ran. Keep editorial abstention, unusable citations and an unavailable reading distinct. Leave `modelCoverage` null. Never convert repeated wording or model agreement into a verified finding.

The baseline restore and study can be verified offline at any time. Rebuilding reports from frozen answers requires a fresh edition name and makes zero model calls.

```sh
python3 -B scripts/editorial-study.py verify "$study"
python3 -B scripts/editorial-study.py report "$study" --edition inspection
python3 -B scripts/editorial-evaluate.py "$study" --edition inspection
```
