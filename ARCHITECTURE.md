# The Tomoe Project — Architecture

[Concept](CONCEPT.md) · [Codex 004 — Persistent literary archive](CODEX-004-persistent-literary-archive.md) · [Roadmap](ROADMAP.md)

Tomoe helps the author rediscover material scattered across novels and use it to write or direct the next scene. It should be as easy to find an idea that never reached a chapter as a line in the finished manuscript.

Imagine a search for **winter ferry**. Three novels contain copies of the same research note. One copy adds a paragraph about a village cut off by ice. An outline proposes a rescue. A private author note explains why the ferry stopped running. The useful result is a short list of related sources with the differences intact. The author can decide whether the rescue belongs in a future book. This example is invented.

## Three uses of the same evidence

The author wants to rediscover notes, check new writing and direct an original anime. A single source can support all three through different views.

- [Lore](LORE-MODEL.md) links evidence to proposed claims and author decisions. The writer can inspect alternative accounts and private plans.
- [Narrative](NARRATIVE-MODEL.md) models who knows what and when. The editor compares an isolated draft with earlier evidence. A script planner preserves the timing of a reveal.
- [Cinema](CINEMATIC-MODEL.md) tracks what may appear on screen, the physical state between shots and the cost of accepted footage. External generation uses a separately approved subset.

Through 005 the archive, search, deterministic selection and token counting are implemented according to the local completion reports. The three views are design direction. Build them incrementally in the same application. Keep model adapters optional. A future MCP client can ask Tomoe's read-only tools for a restricted brief and separately invoke approved creative services. Archive lookup never triggers a generation charge.

## One local application

Keep Java 25, Maven and a single CLI. The existing inventory and comparison commands remain usable without a database. Add SQLite behind an archive package for repeated use. Keep the existing reader and extractor shared across commands. No server, account, model or network access is needed to work with the archive.

| Part | Responsibility |
| --- | --- |
| Source readers | Walk Scrivener in binder order. Preserve hierarchy, roles, attachments and diagnostics. Add other formats as needed. |
| Extraction and comparison | Preserve extracted wording and paragraph boundaries. Derive separate matching keys for duplicates and overlap. |
| Archive | Keep local project identities, revision history, extraction coverage and source locations. Publish completed updates atomically. |
| Author records | Preserve the author's classifications and later decisions independently of generated search data. |
| Discovery | Search across novels in one universe. Show the passage, its context, related copies and what the search could not cover. |
| Output | Render the same results for the terminal and JSON. Later assemble cited Markdown briefs for LLMs and production tools. |

Give Tomoe and the independent science-fiction universe associated with *Children of the Pattern* separate archive files. Each command selects one archive. Never search across both automatically. Within Tomoe, a book identifies a source. A character's history may span many books and millennia.

## What a document is and what it means

Keep three questions independent. **Where was it filed?** comes from the binder. **What kind of file is it?** comes from its role and format. **Why did the author keep it?** may require several labels or remain unknown.

| Author label | Meaning | Example |
| --- | --- | --- |
| Manuscript | Narrative written for a book | A scene at the landing |
| Worldbuilding | Details of the invented world | A village's winter customs |
| Research | Material consulted for background | An account of historical ferries |
| Planning | Intended future story developments | The proposed rescue |
| Exploration | An alternative still under consideration | A different route across the ice |
| Authorial knowledge | Private truths or constraints that may never be disclosed | The ferryman's hidden motive |

A research folder can hold all six. A single note can combine research with worldbuilding. Start with optional, overlapping labels on individual source occurrences. A label on one copy never silently spreads to the others. Show unclassified material. Keep measured word totals by branch and file role separate from overlapping label counts.

**Authority and disclosure are separate decisions.** A plan can be abandoned. Research does not establish literary canon. A manuscript can contain an unreliable account. Authorial knowledge can guide an author's continuity check while remaining hidden from a reader or an external production service. Default future outward-facing briefs to excluding private and unresolved material until the author selects what may be shared.

## Keep the source trail intact

Follow a result back through the passage, extracted revision, source file, binder item and registered novel. Preserve parentage, binder order, titles, native IDs and package-relative locations. A folder can contain prose. Two scenes can share a title. Scope native IDs to the registered project because copied projects can share IDs.

A passage citation identifies an immutable extracted revision and a paragraph range. An edited note gets a new revision. The old citation still resolves to its original wording and indicates that a newer version exists. Preserve source locations as they were at the time. A rename or move should retain identity when the evidence is unambiguous. Flag uncertain matches for review.

Store identical extracted content once where useful and retain each occurrence. Use normalized text only for comparison. A repeated line can be an intentional clue. A variant with an additional sentence must remain accessible in full.

## Refresh without losing work

A refresh compares observed files with the last successful project scan. Reuse extraction only when the source content and extraction rules still match. Update binder locations even when file bytes are unchanged. Track unsupported files and failed extractions so later improvements can recover them.

Publish a coherent project update in one transaction. A scan that cannot establish complete membership cannot infer deletions. A changed file that no longer extracts must not present its previous wording as current. Preserve the last good revision with a warning. Keep missing items in history and omit them from ordinary current searches.

Search indexes can be rebuilt. Historical text, author labels, corrections and decisions may be irreplaceable. Back up the complete archive alongside the original Scrivener projects. Keep author records independently exportable.

## From rediscovery to storytelling

| Author's question | What Tomoe should provide |
| --- | --- |
| Where did I put that idea? | Search titles and text across novels, narrow by label or source and return exact locations. |
| What changed between copies? | Group repeated material and let the author inspect the differences in context. |
| What have I developed but never used? | Later, compare characters, events and worldbuilding with manuscript evidence. Offer candidates and show search gaps. |
| Could this sustain a spin-off? | Later, bring together an unexplored character, historical event, open plot threads and related research, with evidence for each connection. |
| What belongs in this shot? | Later, assemble scene text, visible details, approved visual decisions and unresolved questions into a production brief. |

The archive establishes what was found. A later lore layer can distinguish an event, a legend about it, a character's belief and the point at which the reader learns the truth. Connect each claim to passages or explicit author decisions. A missing keyword match alone cannot establish that an idea went unused.

For future LLM requests, select the task, viewpoint, disclosure boundary and token budget before assembling passages. Report omissions and tokenizer choice. Keep adaptation choices separate from literary canon. Start with portable exports for tools such as Higgsfield. External processing remains an explicit author choice.

## Keep the work private and incremental

Use the ignored `workfiles/` tree for private local copies, archive files, backups and reports. Keep every generated file outside the Scrivener packages. Git holds software, documents and invented examples. The originals stay read-only. An ignore rule prevents routine staging and provides no backup.

Build one useful increment at a time. For the archive, success means the author can close the application, return later, find a forgotten note across books and verify the exact passage even after a revision. Test it, commit it locally and choose the next improvement from real use.
