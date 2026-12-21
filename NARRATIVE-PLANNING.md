# Local narrative planning

The narrative command records the writer’s decisions about a telling. Start with a cited phrase, a question and the purpose of the moment. Source occurrences, graph mentions, reviewed identities and established events keep their existing 007 handles. Scene order belongs to the telling. Changing it leaves literary history intact.

## Work from an archived passage

Run the README walkthrough first. On your own material, work on a fresh verified archive backup under `workfiles/reports/`. The following commands continue from the invented example. Each command opens a new process.

```sh
story init </dev/null
story list <<<'{"type":"beat","offset":0,"limit":10}'
story inspect <<<'{"id":"S3"}'
story view < "$demo/author.json"
story view < "$demo/guard.json"
story first <<<'{"telling":"main","placement":"pS5","boundary":"after","view":"audience","proposition":"loan"}'
story compare < "$demo/saved-comparison.json"
story export > "$demo/author-records.json"
```

Use `graph search` to find the paragraph and offset, then choose an exact quote within it. `story inspect` on the beat returns its original spans, including the occurrence, immutable revision, paragraph, zero-based UTF-16 offset and exact wording. The citation remains inspectable after source drift. The author’s graph inspection can expand the surrounding evidence. A restricted view returns only approved wording and the span coordinates. Its opaque placement handle works as the selector for another cutoff.

## Batch format, version 1

Use `story init` to obtain the archive UUID. Send `{"version":1,"universe":"a-…","records":[…]}` to `story import`. The generated `register-passage.json` is a small working example. The full invented fixture is `registration.json`. Import validates the resulting set of references and commits the batch in one transaction. References can point forward within the batch. Repeating the same input creates zero changes. Export includes every current registration for this archive, including private text. Archive backup includes the complete decision history as well.

| Record | Required content and options |
| --- | --- |
| `beat` | Give it an `id`, `name`, `description` and boolean `planned`. Each entry in `spans` takes `ref`, `offset` and `quote`. Import fills in the occurrence. An uncited beat requires `planned:true`. Several beats can cite one span. Existing spans keep their coordinates. |
| `thread` | Give it an `id`, `name` and `disposition`. Choices are `planned`, `open`, `resolved`, `intentionally-unanswered` and `abandoned`. An individual telling can lack a payoff that the author has resolved in another telling. |
| `intent` | Supply `id`, `beat`, `thread`, `role`, `status` and the author’s `purpose`. Roles are setup, clue, misdirection, promise, reveal and payoff. Status is accepted or suggested. Optional `emotion`, `withhold` and `rationale` stay private. Several decisions can attach one beat to different threads. |
| `telling` | Give it an `id`, `name`, a `policy` and ordered `placements`. Each placement has its own `id`, a `beat` and optional `scene`. Repetitions get distinct placement IDs. A root telling uses its own ID for policy. A saved alternative shares its root’s permissions and milestones. A spin-off may have its own root policy. |

An intent’s `scope` is a list of root telling IDs. Omitting scope keeps it in private planning. Optional `dependencies` contain a strength of `required`, `preferred` or `exception`, an author-written `reason` and an `any` list of earlier supporting beat IDs. One eligible alternative satisfies that dependency. Separate entries require separate support. An optional `actor` names a role on the dependent beat so a private finding can show the character’s independently supported experience. The check follows declared requirements downstream, retains a short cited chain, and reports cycles in unconditional requirements. A placement with no assessed prerequisites receives an unassessed finding.

A beat can bind `roles` such as speaker, listener, observer, believer or viewpoint to exact 007 mention handles within its spans. Bind each role independently. A role can come from a relationship argument after its exact occurrence is checked. Omit any unknown role. Optional `event` refers to an archived claim. Registration pins its version and the character clock requires a currently established event with consistent ordering. Author inspection includes the event evidence, reviewed identities and applicable decisions. Supplying an `item` adds the 007 possession answer with its assumptions and cited chain.

## What each perspective receives

Each accepted intent can contain a list of `signals`. A signal has a `view`, a `basis`, approved standalone `text` and a zero-based `span` index into the beat’s evidence. An optional `proposition` identifies the precise question. By default it is the thread ID. This lets a single thread reveal a loan independently of a passenger’s identity. The author must first permit the supporting revision using the existing `graph decision` operation with action `permit` and its paragraph reference. The source must remain current and eligible. Put speaker names in their bound roles, and write a report’s approved text so it still makes sense unattributed.

| Perspective | Supported basis and cutoff |
| --- | --- |
| Audience | Observation, clue, report, suggestion or confirmation (`confirm`). Reading position determines what has been encountered. `first` selects the first permitted clue, report and confirmation for the requested proposition through the cutoff. Each includes its own evidence. |
| Character | Heard, observed, belief or correction. The actor must be bound to the corresponding listener, observer or believer occurrence within the approved signal span. Story order determines what has happened to that character, including annotated off-screen experience. A later correction marks an earlier belief about the same proposition superseded. Both remain inspectable. |
| Director | Visible detail, instruction or confirmation. Only approvals for the selected screen moment enter the brief. An approved instruction can ask for a silhouette. The brief carries no private explanation. |
| Author | Beat, evidence, intent, thread disposition, occurrence bindings and current graph evidence. The audience cutoff is available separately inside this view. The intended emotional progression is an author expectation. |

Request `view` with `telling`, `placement`, `boundary` of `before` or `after`, and one of `author`, `audience`, `character` or `director` as the view. The character view also takes a `character` mention or reviewed entity handle. Its identity and clock projections use approved spans and their permitted 007 evidence. To recognize a character across occurrences, list the approved 007 link or reanchor decision numbers in the root telling’s `characterLinks`. Revoking a graph decision takes effect when the next query opens. A replacement link requires its own approval. Unresolved order, unsupported attribution and missing evidence can yield an unknown state.

A root telling’s optional `boundaries` map associates a proposition with a fixed placement ID. An annotated confirmation is eligible only **after** that milestone in the actual order. Cutting the milestone closes the gate. An early confirmation is privately flagged even though its identifying wording is withheld from the audience and director. Other signals require their own approval. Omit speaker identity from a neutral instruction. The author reviews the wording of each release.

Paged results accept `offset` and `limit`, with a default of ten rows, totals and remaining counts. Restricted totals cover visible rows. The audit log, export, beat inspection and change comparison are local author operations. Keep their files in the private reports directory.

## Try and save an edit

```sh
story compare --markdown < "$demo/cut.json"
story compare <<<'{"telling":"main","edit":{"action":"move","placement":"pS6","before":"pS2"}}'
story save <<<'{"telling":"main","edit":{"action":"cut","placement":"pS5"},"saveAs":"shorter","name":"Shorter ferry crossing"}'
story compare <<<'{"telling":"main","against":"shorter"}'
story history <<<'{"limit":10}'
```

Preview a grouped scene by replacing `placement` with `scene`. Omitting `before` on a move places the selection at the end. The same `edit` can be supplied to a cutoff query. Each comparison reports the two orders, thread coverage and new, persistent and resolved effects. A finding carries its rule, placement, decision, evidence, chain and a possible repair. Earlier claims and the original order survive an edit. Saving uses a fresh handle. To undo, send `{"batch":N}` to `story undo` using the latest active registration batch. Reversing the latest undo restores that batch. To correct older wording independently, import the corrected record under its existing ID. History retains prior versions.

## Ferry and archive assessment

The starting checkout was `f9e0997` with all 117 baseline tests passing, including 14 packaged CLI tests. Final offline verification passed all 124 tests, including 15 packaged CLI tests, with zero skips. The ferry demonstration also ran with the local Ollama server suspended and resumed afterward. The original 007 ferry ran first. The 008 example backs it up and adds invented screen passages. Two proposed screen books keep their own disclosure order and citations. All graph registrations in this example are author-entered. No machine-extracted identity is needed.

| Edit or cutoff | Observed result |
| --- | --- |
| After S3 | The audience has a visual clue and an attributed allegation. The guard has heard the allegation. Belief and the passenger’s identity remain unconfirmed. |
| After S5 | The flashback confirms the loan. At the earlier fictional time of the loan the guard has no supported knowledge of the report. |
| Before and after S6 | The first identity confirmation changes from absent to the independent S6 citation. The guard’s last supported experience is still the allegation. |
| Cut S1 or S3 | S2 loses its visual setup or S4 loses its audience motivation. In the additional off-screen variant, the guard still has the independent report. |
| Move S6 before S2 | A required boundary and a preferred clue order are affected. The private comparison identifies the early reveal. The restricted preview withholds it. |
| Cut S5 or S6 | Losing S5 weakens the clue. Losing S6 leaves the mystery open in the edit while the original retains its confirmation. |
| Repeat the reveal or open a spin-off with it | Removing the first occurrence moves confirmation to the next eligible placement. The spin-off can confirm at its opening using its own policy. |
| Identify the face in an S2 direction | The annotated visual choice triggers a private warning. The restricted director still receives the instruction to obscure the face. |

The possession assessment at midnight retains the explicit carry-forward assumption and the transfer evidence. The private graph decision identifies the passenger for the author. Undoing and reinstating it produced identical restricted JSON, Markdown, counts and references. The inherited office and the later namesake remain separate. Tests cover repeated word offsets, argument-only roles, independent attribution, belief correction, revision drift, graph grant revocation, atomic rollback, backup recovery and repeated analysis.

On an independent restore of the 007 private pilot, all 15 pre-existing tables matched in both directions. All ten recorded original fingerprints matched. SQLite integrity and foreign-key checks passed. The restore contained zero graph decisions and zero narrative registrations. No private intent or disclosure accuracy can be assessed from those materials.

## Limits and handoff to 009

Findings depend on the author’s evidence selection, declared rules, explicit releases and the available partial chronology. A restricted rendering uses approved text. It cannot detect a spoiler concealed in human-approved wording or interpret an image. The small local projections are rebuilt per request. Full-corpus narrative performance and individual readers’ reactions are unmeasured.

For 009, accept a temporary draft span, telling, placement, perspective and before/after cutoff. Return the independent archive citations, character experience, qualified world state, disclosure limits and unresolved conditions separately. Exclude the draft and its copies from corroboration. Keep findings in an author-only comparison and pass approved visible details through the existing director view.
