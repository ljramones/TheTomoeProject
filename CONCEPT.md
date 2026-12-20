# The Tomoe Project

The Tomoe Project is a personal set of tools for writing, exploring and adapting a fictional universe. Its first job is to help the author find what he has already written about Tomoe, wherever he happened to put it.

The question that started the project was simple. **What would it take to see a chapter of Tomoe on screen?** A scene gives us the action and dialogue. The details that make it recognizably Tomoe might be in a character sketch, a research folder from another novel or a decision made years ago about what the reader should know at this point. The tools should bring those details together and show where each came from.

## Keep writing the way ideas arrive

Each novel has its own Scrivener project. An idea goes into whichever folder is convenient at the time. It may turn up again in another project, sometimes word for word, sometimes with a small change that matters. That freedom is worth keeping.

Tomoe will read those projects in place or from copies, preserve their binder structure and build a separate local archive. Word manuscripts, PDFs, images and other research can join the same collection. The author can keep writing, moving folders and revising notes. A later scan should pick up the changes without requiring a manual filing system.

## Let Tomoe drive the work

Five fantasy novels are written, roughly fifteen are planned and the full arc could extend to thirty. Relationships can span millennia. Two characters may shape each other's stories without ever appearing in the same book. A useful archive has to follow those connections across projects.

The separate science-fiction universe associated with *Children of the Pattern* has two completed novels and a third in progress. It can use the same tools. Each universe keeps its own characters, history, search results and creative decisions. A matching name or identical research passage creates no fictional connection between them.

When deciding what to build next, start with a real Tomoe question. Add generality when another story actually needs it.

## From scattered notes to usable lore

### Find every copy and keep every difference

Imagine a description of a gate copied into three research folders. In one copy, the author has added a sentence saying the gate was sealed after a siege. An exact search should find all three copies. A scene brief should include the shared description once and preserve the extra sentence with its source. Whether the gate is sealed in this scene is a separate question.

The archive should distinguish identical text, overlapping passages and possible revisions. It can reuse identical content while recording every occurrence. Similar passages remain available for comparison. A repeated line in the manuscript might be deliberate foreshadowing, so every narrative occurrence matters.

### Keep the evidence behind the lore

Lore connects people, places, events, objects, relationships and the rules of the world. Each claim should lead back to a source passage or an explicit author decision. From a character entry, the author should be able to get back to the exact project, binder item and relevant text.

A finished scene, an abandoned idea and a historical reference can all describe the same subject. They carry different weight. Keep drafts, plans, research, AI suggestions and adaptation choices distinguishable from established canon. If two accounts disagree, show both and let the author decide whether the difference needs resolving.

Author decisions are original work. Keep them in an exportable local record that survives rebuilding the search index or rescanning the manuscripts.

### Ask what was true, when and for whom

A person can become a legend over a thousand years. The original event, a later culture's account of it and a character's belief about it can all matter to the same scene. The tools should preserve those distinctions, even when the only known date is “before the siege.”

Story chronology and reading order also differ. A later novel may reveal the identity of someone who appeared anonymously in the first. An author reviewing continuity may need both identities. A scene brief for the first appearance should preserve the mystery.

## Put the archive to work

| Author's question | Useful result |
| --- | --- |
| Where did I write this down? | Matching passages across projects, grouped by shared text with differences visible |
| Have these two characters met? | Scenes showing encounters, separated from mentions and proposed meetings |
| What would change if I moved this event? | A list of affected scenes, relationships and planned plot developments with supporting passages |
| What does the viewpoint character know here? | Evidence available by this scene, with uncertain conclusions marked |
| How should this scene look on screen? | A scene brief with the relevant cast, setting, action, visual references and unresolved choices |

An incomplete search should say what material it covered. “No meeting found in the indexed chapters” leaves room for an unprocessed draft or an encounter the author has yet to write.

## Give an LLM just enough context

For a specific task, select the universe, book, scene, audience and token budget. Assemble the original passage with the smallest useful set of supporting material. Include source references, identify omissions and flag any essential material that will not fit. Report the tokenizer used so that estimates can be compared honestly.

Start with local search, text comparison and simple exports. Add model assistance where interpretation helps, such as recognizing aliases or suggesting a relationship. Reuse previous work when the underlying passages and relevant decisions are unchanged. Measure savings against the same task and check that the answer still has the evidence it needs.

Markdown makes a brief easy to read and edit. JSON gives other tools access to the same information. A future MCP interface can let an assistant request a passage or follow a relationship without loading an entire novel.

## Bring one scene to the screen

Choose a short scene from the first Tomoe novel. Assemble the text, find the details that constrain the visuals and identify what the prose leaves open. Let the author settle those choices before spending generation credits.

Turn the approved brief into a shot list, character and location references, and prompts suitable for Higgsfield. Record the visual choices worth carrying into the next scene. A costume chosen for the screen stays an adaptation decision unless the author adopts it into the literary canon.

A useful early test is whether a second scene can reuse the first scene's decisions without another search through every research folder.

## Build it a useful piece at a time

The starting point is a local Java command-line utility on the author's Mac. Scrivener projects stay read-only. Manuscripts, private notes, generated indexes and production assets stay outside the Git repository. Use invented examples for tests. Sending material to an external model or production service is an explicit author choice.

The first few Codex commissions should follow the work.

1. **Inventory one Scrivener project.** Show the binder in order, identify readable documents and attachments, and account for anything skipped. Compare the result with Scrivener.
2. **Compare two projects.** Find repeated notes and show what changed. Demonstrate that a single added sentence survives and that every copy can be located.
3. **Answer one real lore question.** Produce a short Markdown answer with passages the author can verify. Use what was hard about that question to decide which lore structures to build first.
4. **Prepare one scene.** Assemble a budgeted brief and use it to draft the first shot list. Let the gaps in that brief guide the next commission.

Each commission needs a concrete outcome, a way to try it and a clear stopping point. Codex should implement the change, run focused checks, commit the working increment and report the commit, the command to try and any limitations. Keep documentation close to the code and change the sequence as the author learns what helps.

The measure of progress is simple. Can the author get back to writing or directing the scene sooner, confident that a detail buried in another book has not been lost?
