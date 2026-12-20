# The Tomoe Project — Architecture

[Concept](CONCEPT.md) · [First Codex commission](CODEX-001-scrivener-inventory.md)

Tomoe runs locally on the author's Mac. Its first useful output is an ordered map of a single Scrivener project. Eventually it should be possible to start with a scene brief, follow a detail back to a source passage and open the right binder item in the right novel. That round trip guides the design.

## Start with one application

Use Java 25 and Maven. Begin with one command-line application, one build and ordinary Java packages. Keep the reader separate from the report writers so both a human and a later import tool can use the same result. Introduce another module or service only when it solves a concrete problem.

| Responsibility | First implementation | Later, when needed |
| --- | --- | --- |
| Command line | Accept one project path, select output and report problems | Compare projects, search and prepare briefs |
| Source readers | Read the Scrivener binder and locate its files | Read Word, PDF and other research sources |
| Inventory | Represent ordered items, associated files and diagnostics | Track revisions, extract passages and compare copies |
| Output | Render a readable tree or JSON from the same inventory | Export cited answers, scene briefs and production prompts |

The first command builds an in-memory inventory and exits. It needs no persistent database, model, network service or account. The sample commands below describe the intended CLI after packaging.

```sh
java -jar target/tomoe.jar inventory "/path/to/Novel.scriv"
java -jar target/tomoe.jar inventory "/path/to/Novel.scriv" --format json
```

## Keep the source trail intact

A **project** is a source. A **binder item** is a particular occurrence in that source. A **file** supplies material associated with an item. Keep all three distinct. A folder can have its own text, two scenes can share a title, and one item can have several files.

Preserve native identifiers, parentage, sibling order, original titles and types, plus package-relative file paths. Display paths help the author navigate. They change when an item moves. When importing multiple projects, scope native item IDs to a locally assigned project identity. Copies of a project may carry the same IDs. Resolve missing or ambiguous identities explicitly.

For example, a note copied into three novels might acquire one extra sentence in the third. A later comparison can store the common text once while retaining three source locations and the added sentence. Preserve the original wording and the location of each occurrence. Use normalized text only for matching. Repetition in dialogue may be intentional.

## Grow from inventory to lore

1. **Archive.** Add a private local workspace when repeat scans become useful. A small SQLite database is a reasonable starting point. Track source revisions, reuse unchanged extraction work and flag changed or missing evidence. A failed scan must never look like a mass deletion.
2. **Lore.** Connect entities through claims supported by passages or explicit author decisions. A passage reference needs the project, item, file revision and location within the extracted text. Preserve who made a claim, when it applies in the story and where it becomes known. A legend and an eyewitness account can coexist. Leave unresolved questions visible.
3. **Retrieval.** Select a universe first, then the work, viewpoint, disclosure point and task. Find relevant passages, group repeated material and assemble a brief within a stated token budget. Include sources, omissions and the tokenizer used. An author checking continuity may see a later revelation that a reader-facing brief must withhold.
4. **Production.** Turn a selected scene into a shot list and visual references. Record approved choices for reuse in later scenes. Keep those choices separate from literary canon. Start with portable Markdown and JSON for LLMs and tools such as Higgsfield. Add direct integrations only when they save work.

Tomoe drives these choices. The independent science-fiction universe associated with *Children of the Pattern* can use the same application with a separate workspace. Keep searches, claims, author decisions and generated context within the selected universe. A novel is a source within a universe, never the boundary of a character's history.

## What lives where

| Location | Contents | Care |
| --- | --- | --- |
| Author's source folders | Scrivener packages, manuscripts, reference material | Read only. Never reorganize or repair originals. |
| Local working data | Reports, extracted text, indexes and caches | Keep private and rebuildable from the sources where possible. |
| Author's creative records | Decisions, corrections, approved visuals and production work | Preserve separately, make exportable and include in backups. |
| Git repository | Code, documentation and invented test material | Keep real titles, paths, manuscript excerpts and generated personal reports out of Git. |

Keep external processing opt-in. A local inventory should work before any model is configured. Later, an LLM may propose a connection and cite its evidence. The author decides what becomes canon.

## How we work

Give Codex one useful outcome, a way to try it and a stopping point. Test the change, commit it and report the command and any limitations. Let the first real inventory guide the next commission. If a source reader misses the author's notes, fix that before optimizing duplicate detection.
