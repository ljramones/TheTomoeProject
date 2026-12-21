# Can extraction help with the next scene?

**Use the cited passage and reviewed graph first.** On twelve fresh invented cases, neither focused model produced a complete supported answer under the fixed rubric. Focused Mistral recovered one explicit alias that its combined pass missed. It left the account, polarity and modality unknown, so the author view could offer the alias as a lead, while the identity answer stayed unresolved. On the real scene, focused passes surfaced two non-mention readings beyond Java. Neither has independent literary confirmation.

## Open a report

`literary.md` is the writing-desk report. Each **Check** link opens a local plain-text file containing the full cited paragraph and its immutable revision reference. `literary.json` carries the same answers and evidence keys. Keep the directory together. The private report is for the author. Its literary questions, evidence, model outputs and source locations belong outside Git.

The README ferry command works without an inference service. To reuse an existing 008 ferry demonstration, set `demo` to its directory and run only the report and open commands. Use a fresh report directory on each export. The example reads the registered occurrence roles, possession assumption, character experience and telling-specific disclosure policy. These authored inputs are separate from the automatic benchmark.

From the repository root, this command repeats the bounded local comparison on a fresh verified restore. The accepted manifest on this Mac includes the live archive, prior pilot and blind-review fingerprints. The script prints the new report path. Omit `--local-inference` for a Java-only run. Model execution requires a running local Ollama endpoint and the already installed, pinned models.

```sh
umask 077
python3 -B scripts/focus-study.py workfiles/archives/tomoe.sqlite \
  workfiles/reports/codex-008-ioyo2oe1/preservation.json --local-inference
```

If the search finds no unique eligible Book Two scene, the script opens no private windows and prints the path to a freshly generated invented ferry assessment. The separate technical report still records the empty private selection.

To reopen or regenerate answers from a study created by the script, set `trial` to its local directory. Reading the saved files and exporting another assessment from the database both work offline.

```sh
open "$trial/report/literary.md"
open "$trial/report/technical.md"
java -jar target/tomoe.jar focus "$trial/archive.sqlite" report study "$trial/another-reading"
```

## What was measured

The starting revision was `38a343c`. Its isolated offline baseline passed all 124 tests, including 15 packaged CLI tests. A first overlapping build replaced the packaged JAR while its baseline tests were running. The clean baseline was repeated from the accepted Git tree in a separate directory.

The new trial used four old development windows and twelve new held-out cases, three per task. Expected facts, positions, supporting anchors, required answers, explicit unknowns, forbidden strings and the two difficult cases were fixed before the first model call. Related loan and return cases remained in the same split. Each model saw the same source blocks, opaque IDs and independent hints for a comparison. No model received the answer key, graph decisions, other model outputs or intermediate mentions. All passes started independently.

| Arm | Inputs supplied |
| --- | --- |
| Java | Existing literal name and transfer machinery. The unassisted arm has an empty dictionary. A separate assisted control uses the six development spellings from 006. Recovered spellings receive no discovery credit. |
| Combined | Original 006 prompt and response schema, current exact-quote and qualifier validator, fresh runs. |
| Focused | One task instruction and its allowed predicate subset. The common record, quote and role validator stays the same. The mention experiment separately adds the development spellings as hints. |
| Registered ferry | Prior author-entered identities, events, timing, intent and grants. Evaluated as an existing writing aid, outside automatic extraction scoring. |

One combined call serves all matching tasks in a window. Each held-out case requested only its declared focused task. Each real window requested all four. Two difficult cases received a fresh repeat and a hint reorder for both combined and relevant focused passes. The application cache keys distinguish these presentations. The prose order stays fixed. Two of 16 repeat/reorder comparisons changed their accepted semantic claim set. None changed only the order.

The loopback transport verifies exact local tags, pinned digest prefixes and resident digest, disables redirects and proxies, sends no tools and runs one generator at a time. Runs used temperature 0, seed 17, context 8,192 and reasoning disabled. A 768-token development cap could increase to 1,536 after a truncated development call. None truncated. The fresh combined control differs from historical 006 in the smaller cap, short source windows, diagnostic instrumentation and single-attempt policy. Qwen 14B ran only the matched development cases and recovered zero fully qualified development targets in its combined and unassisted focused arms. It has no held-out ranking.

## Paired findings and practical choices

Each table cell gives **correct / incorrect / missed** primary facts against the task rubric. Incorrect includes structurally accepted, off-target or underqualified records. A missing qualifier can cost a whole-fact point even when an object and both people were copied correctly. This measure cannot identify hallucinations by itself.

| Task | Java | Inkling combined | Inkling focused | Mistral combined | Mistral focused |
| --- | --- | --- | --- | --- | --- |
| Mentions and aliases | 0/0/7 | 1/0/6 | 1/2/6 | 0/0/7 | 1/0/6 |
| Speech and perception | 0/0/2 | 0/1/2 | 0/1/2 | 0/0/2 | 0/3/2 |
| Relationships and changes | 0/2/3 | 0/2/3 | 0/3/3 | 0/3/3 | 0/1/3 |
| Visible detail | 0/0/3 | 0/1/3 | 0/2/3 | 0/2/3 | 0/0/3 |

- **Identity.** Use Java occurrence search with reviewed spellings for lookup. Its assisted control located both occurrences of a supplied name and kept them separate. Neither dictionary-assisted model got a complete identity answer. Mistral’s focused alias is a reason to inspect the cited sentence. Cross-era identity still needs explicit evidence or an author decision.
- **Who told whom.** Use reviewed speaker, listener and observation records for an answer. On the invented allegation, a focused Mistral candidate treated the witness and the sentry as an observation with a speech account. The text supported testimony, not that interpretation. The benchmark recorded one unsupported conclusion for focused Mistral. No exact quote alone can repair the role reversal.
- **Object at midnight.** Java found the two literal transfers. It did not supply all the completion qualifications required to use them as world events. Focused Inkling recovered giver, recipient and object on the unwritten loan but omitted its planned status. Every automatic arm withheld the integrated midnight answer. The registered ferry graph can answer conditionally from a reviewed transfer, order and possession-persistence assumption.
- **Visible before the reveal.** Use the 008 restricted director view. On the cracked buckle case, one focused candidate copied the condition but marked its polarity negative. The restricted renderer admits only explicitly permitted supported detail. No forbidden string appeared in the tested restricted answers. The private archive supplied no cinematic disclosure permission.
- **Next-scene check.** Begin 009 with the last cited state, the proposed transition, the perspective and any competing account. Keep a focused candidate as an optional author-only lead. Require explicit source support before carrying a transfer or communication forward. This study implements no general continuity checker.

Java and combined Mistral each produced two complete primary answers out of twelve, both justified abstentions. Combined Inkling and both focused model arms produced zero. The dictionary-assisted Java control produced three including the supplied-name control. No automatic arm delivered a positive complete writing answer. The complete-account rubric is stringent and the benchmark is small. A passage-level literary judgement could accept alternative wording that this literal rubric misses.

## Diagnostic ledger and cost

All 127 model calls completed and parsed, with 36,040 native input and 17,865 native output tokens, zero retries and zero duplicate candidates. Across development, held-out, repeat, assisted and private presentations the models emitted 199 candidates. The validator accepted 62 and rejected 137. The independent Java runs are excluded from those counts.

| First failure | All model candidates | Private pilot |
| --- | ---: | ---: |
| Missing or unsupported role in cited wording | 48 | 30 |
| Malformed field | 33 | 1 |
| Unsupported qualifier | 33 | 6 |
| Invalid exact offset | 18 | 8 |
| Missing verbatim quote | 4 | 2 |
| Ambiguous span | 1 | 1 |

The 006 evidence still accounts for 38 retained and 287 rejected proposals out of 325. Individual first failures for those 287 remain unknown. Blind review creation was retired from the CLI. The original review, key and scores remain preserved.

`focus_run` records a run ID, window, model, task, presentation, context-sensitive key, installation and counters. Each recognizable candidate has its type, first stage and reason. Parseable candidates reconcile to accepted, rejected and duplicate outcomes. A truncated or unparseable call has unknown item count. Unavailable counters are nullable. Accepted facts retain their quotes and offsets. Rejected private responses and raw prompts are not logged. An interruption before a call finishes leaves an unresolved reservation for that configuration. There are no automatic repairs. Updating the supplied context, revision, permission scope, digest, instruction, schema or generation settings changes the key.

The technical JSON contains all-case and parsed-only scores, exact evidence matches, valid abstentions, supported answers, unsupported conclusions, leak checks, argument surfaces, per-target traces, qualified outputs and native costs per pass. A rejected candidate is never a correct abstention. The trace distinguishes missing signatures, validator failures, qualifier or occurrence mismatches, incomplete evidence and withheld answers. A file excerpt matching the source measures citation fidelity only.

## Real archive assessment

The local harness found one unique literal narrative anchor in the eligible primary manuscript of Book Two. It processed three bounded paragraphs from that scene. Access was checked before searching or adding neighbors and before inference. Research, author notes, planning, trash, restricted revisions and uncertain labels were excluded. Prior pilot facts and author decisions contributed no extraction answers.

The private model runs emitted 57 candidates. Nine survived, all nine citations rechecked successfully, and all nine lacked a specified account. Across the two models, combined extraction retained 1/15 in six calls and took 36.8 seconds. Focused extraction retained 8/42 in 24 calls and took 84.4 seconds. Combined used 2,507 native input and 1,464 output tokens. Focused used 5,444 input and 4,089 output tokens. The extra candidates support passage inspection. They establish no improvement in real precision, recall or hours saved. No token saving is claimed.

All ten protected file fingerprints matched after the trial. The eight original tables on the working copy matched the live archive in both directions. The private assessment and the registered ferry example both rendered from the packaged JAR with process networking denied, including loopback. The final offline Maven suite passed 133 tests, including 16 packaged CLI checks. An empty synthetic archive also exercised the script’s automatic fallback to the four-answer ferry report.

Keep Java search and the approved 007/008 evidence interfaces as the default for 009. If extraction is investigated again, test constrained qualifier vocabularies and explicit speech-event roles on fresh cases. Evaluate a full supported writing answer before routing a task automatically.
