# The Tomoe Project — Lore model

Tomoe should answer a writer's question and show why the answer is credible. A name in a scene, a claim made by a character and a fact the author has established require different records. This matters most when the books span centuries and the reader learns the truth out of order.

## A worked example

The following passages are invented for testing.

| Reference | Source | Passage |
| --- | --- | --- |
| A1 | Novel, early scene | “Iven is not my father,” Mara told the ferryman. |
| B1 | Later chronicle | The villagers believed Iven was Mara’s father. |
| B2 | Story plan | Perhaps Mara should inherit the ferry from Iven. |
| B3 | Private author note | Iven raised Mara. Her father was Orin. |

Search should find Iven and Mara together in all four passages for the author. A reader at A1 has heard a denial. B1 establishes a belief held by the villagers. B2 records a possibility. B3 distinguishes upbringing from parentage and contains a potential spoiler. Even a correctly extracted private note needs an author decision before it is treated as established canon.

The first useful character dossier groups these accounts by source and perspective. If asked who raised Mara using A1 alone, the correct result is insufficient evidence. A dossier must never expose B3 through a derived alias, relationship, heading or citation in a restricted view.

## The records

Keep the current SQLite archive as the source of passages. Add ordinary relational tables in the same universe database. Use joins for the first relationship queries. The following are logical records, not a demand for a separate Java module per record.

| Record | What it preserves |
| --- | --- |
| Evidence | Existing project-scoped occurrence, immutable revision and paragraph range, plus an exact span or a structural table address. Store all required supporting spans. |
| Mention | The actual name or expression in one passage, its proposed kind and optional link to an entity. Keep unresolved mentions. |
| Entity | A stable universe-local identity with a display name and kind. A shared spelling never forces two mentions to be the same person. |
| Name or identity proposal | Alias, title, translation or suspected identity, with dates, evidence, review and disclosure limits. A title may pass between people. |
| Claim | One proposition, its source perspective, strength, polarity, story-time scope and evidence. Preserve independent accounts and revisions. |
| Event | An entity that other claims can refer to. Participants have roles. Place, cause, time and consequences can each have different evidence. |
| Decision | An append-only author action with target, outcome, optional reason, date and any superseded decision. Preserve negative decisions across reprocessing. |
| Extraction run | Source and context fingerprints, extractor, model digest, prompt and schema versions, settings, counters and failures. |

A mention points to a source before it points to an entity. A claim may refer to unresolved mentions. Create a stable candidate handle for browsing without prematurely joining names across books. Link and unlink through reversible decisions. Keep machine output separate from the author's own text and corrections.

### A claim in practice

For A1, a review card would display the following.

| Field | Value |
| --- | --- |
| Subject | Iven |
| Predicate | parent_of |
| Object | Mara |
| Polarity | Negative |
| Perspective | Spoken assertion by Mara |
| Audience | The ferryman |
| Evidence | A1, the denial and speaker attribution |
| Story time | Unknown |
| Disclosure | The reader encounters the denial in A1 |
| Review | Proposed |

The claim records what Mara said. Her sincerity, the ferryman's belief and the underlying parentage remain unresolved. B1 has positive polarity with the villagers as belief holders. Both accounts can be accurately recorded. Never resolve a dispute by majority vote, model agreement or repetitions of the same note.

## Scope of the vocabulary

Begin with character, group, place, object and event. Use an extensible list of directed predicates with defined argument roles. For example, parent_of points from parent to child, member_of from person to group and located_in from subject to place. Store one direction and derive the inverse for display. Symmetric relationships need a single stable representation. Attributes use typed values with original wording and units when known.

Later vocabulary can cover lineages, cultures, religions, political offices, magic and its limits, species, artefacts and creative production. Technology and stellar geography belong in the independent science-fiction workspace when needed. Reuse the vocabulary across universes without joining their records.

## Four questions every view must answer

1. **When is it true in the story?** Allow unknown, approximate, interval and before/after another event. Keep the original calendar expression. Never invent a common epoch.
2. **Who asserts or believes it?** Track narrator, speaker, belief holder or document author. Preserve reported, disputed, hypothetical and negated statements. A character hearing a claim is separate from believing it.
3. **When may it be revealed?** Use the applicable book and reading sequence, independently of story time. Binder position is a locator. Flashbacks and spin-offs make it unsafe as a universal timeline.
4. **Who can see the evidence?** Apply universe, project, author restrictions and disclosure filters before lookup, grouping, ranking and expansion. Recheck them when rendering. Default unknown disclosure to author-only. The first release provides an author view only.

Keep three independent dimensions. Source labels describe how the writer uses the material. Review status describes whether a proposed extraction was accepted, corrected or rejected. Canon status describes what the author establishes in the fictional world. Accepting an accurate account of a rumour does not make the rumour true. Research sources, speculative plans and cinematic choices cannot become canon automatically.

## Updating the archive

On a source edit, preserve the old citation and decisions. Mark affected proposals stale in current views and reprocess only changed evidence or dependent context. An unchanged rerun creates no duplicate proposals. A failed model call leaves prior records intact and reports incomplete coverage. A later edition can supersede an earlier judgement without erasing it.

A repeated note may reuse an extraction only when the actual model input, context, permissions and configuration match. Rebind every evidence span to its own occurrence and validate it again. Never count a copied note as independent corroboration. Keep diagrams, private dossiers and review records outside Git. Include irreplaceable records in archive backups.

## From lore to smaller model inputs

A local query should usually terminate at a short cited dossier. For a larger writing task, select relevant claims, follow their evidence and let the CODEX-005 packet builder enforce the receiving tokenizer's budget. Preserve competing accounts and critical qualifications. Use exact source excerpts where interpretation matters. Report unresolved identities, gaps and omitted evidence. Generated summaries never replace their sources.

For a future scene brief, separate physical appearance at that time, clothing, setting, visible action and previously approved screen choices from private motivations. A rendering choice stays an adaptation decision unless the author adopts it.

The first milestone is deliberately smaller. Find a character, distinguish namesakes, see what others say about them and return to the exact passage. The next commission measures how well local models can prepare that work.

## Connections to editing and cinema

Pass evidence and restrictions into [narrative planning](NARRATIVE-MODEL.md). Preserve the difference between a writer's hidden truth and what a scene permits the viewer to infer. A [screen adaptation](CINEMATIC-MODEL.md) may select a design where the manuscript is silent. Record that choice in the adaptation branch only. Never treat a generated asset, a draft being checked or repeated copies of it as independent support for literary canon.
