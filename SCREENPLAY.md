# The Empty Peg · Screenwriting and episode planning

Cut A leaves Nia’s accusation in a quiet room. Cut B leaves her on the landing with her hand still raised. Choose B to give the audience the break to form its own suspicion. Choose A if the guard’s response should be the question that brings them back.

## Open a fresh reading copy

Run from the repository root with Java 25, Maven and Python 3.11 or later.

```sh
mvn -q verify
demo=$(python3 -B scripts/screenplay-demo.py)
open "$demo/author/index.html"
open "$demo/author/compare.html"
```

**Read** opens on the uninterrupted dusk, crossing and testimony pages. **Plan** opens each scripted scene or its outline in running order. **Compare** shows the two closing passages, the following openings, changed wording, episode clocks and registered consequences. The source trail and design decisions are in the author notebook.

| Estimate | Cut A | Cut B |
|---|---:|---:|
| Dusk through crossing in episode one | 00:48 | 00:52 |
| Testimony in episode one | 00:17 | — |
| Episode one scripted | 01:05 | 00:52 |
| Episode one outline only | 10:45 | 10:45 |
| Titles, opening and ending combined | 03:00 | 03:00 |
| Episode one known total / unallocated | 14:50 / 09:10 | 14:37 / 09:23 |
| Following episode’s scripted opening | 00:17 | 00:34 |

The board targets 24:00 including two 01:30 titles, leaving 21:00 for story. Moving the testimony shifts 17 seconds into episode two. B spends four extra seconds on the disappearing cloak, so episode one gets 13 seconds shorter. The complete three-scene sequence runs 01:05 in A or 01:09 across the break in B. Episode two also has a 01:10–01:30 loan flashback outline and an untimed identification outline. Its totals are provisional. All times are estimates.

## Edit and keep both cuts

```sh
original=$(basename "$(readlink "$demo/current")")
open -e "$demo/draft.screenplay"
python3 -B scripts/screenplay-demo.py build "$demo" --cut A
python3 -B scripts/screenplay-demo.py clock "$demo"
python3 -B scripts/screenplay-demo.py compare "$demo"
open "$demo/author/next.html"
python3 -B scripts/screenplay-demo.py build "$demo" --cut B
```

Edit the text to the right of `rope | action |` to try a different landing sound. A scene starts with `# stable-id | HEADING`. Its blocks use `stable-id | action, sound or SPEAKER | text`. The four `@` lines select a cut, episode and ordered list of `placement=scene` pairs. Move the pair to relocate the scene. To repeat it, give the second placement its own ID. A new heading and action block can be inserted directly. Add its placement to the desired cut. It will show an unknown duration and a pending purpose until supplied.

`plan.json` holds purpose, turn, adaptation decisions, beat lists, source pins, variant blocks and timing. A scene may combine multiple beats or have none. Optional `sources` on a scene or block selects named groups of occurrence-bound pins independently of the beat list. Use `visual cite` for additional source paragraphs in the same universe. Scene IDs survive edits, while the manifest records text revisions and episode positions separately. Change a title reservation, its placement or the target here. Each timing entry may specify seconds, a two-integer range, a pause, or a delivery interval concurrent with the spoken words. To start a separate sound or dialogue block with the preceding action, set its `over` to the action block’s ID. The group occupies its longest interval. A manual `override` needs a `reason`. A supplied `measured` duration needs a `reading` reference. The demo starts at 120 words per minute.

```sh
python3 -B scripts/screenplay-demo.py restore "$demo" --edition "$original"
open "$demo/author/index.html"
```

Every successful rebuild publishes an immutable edition by switching one local pointer. A failed edit leaves the last complete edition readable. Restore reads the saved draft and plan, rechecks current source and release permissions and switches the reading copy. The working UTF-8 draft stays available with its edits. `editions/ID/author/index.html` opens the original pages offline. A later ordinary build uses the working draft again.

## Evidence and the next handoff

The packaged Java `screenplay seed|assess VISUAL_WORKSPACE` commands consume a version 1 JSON request on stdin. They use the 011 immutable scope and exact citation verification, the 008 telling, scoped graph and chronology, and the existing narrative impact checks. Each cut has both a registered plan and a projection for the reviewed pages at the break. An outlined identification is a future promise. A loan changes possession at the depicted event and changes suspicion where its flashback is placed. Moving the dawn questioning ahead of testimony triggers the registered missing motivation. The guard’s belief remains open.

The author manifest keeps archive revision, occurrence, exact wording, source and binder provenance, design revisions, approval bindings and private rationale. An exact dialogue quotation preserves its spoken words. The demo records the terminal period used when extracting Nia’s words from a longer attributed sentence. Editing words, speaker or source triggers review. A duplicate occurrence cannot repair a broken pin. A reviewer decides how new free prose plays, whether an unknown voice gives away identity, and whether two unlinked pieces of artwork imply the same dye.

```sh
python3 -B scripts/screenplay-demo.py handoff "$demo" --cut A
open "$demo/handoff/index.html"
```

The self-contained `handoff/` directory is the export for the approved midnight placement. Its version 1 `scene.json` contains the permitted lines, timing intervals, recipient-safe placement and event, visible subjects, framing, a staging question and the current approved 011 references. Its HTML and print view render that projection. The wet hem and source keys belong in the separate private author project. The fresh demonstration retains the original oxide swatch for comparison and explicitly releases madder `#A45248` at midnight only. A silhouette and swatch can have different revisions. A registered dependency or a human artwork review can require a compatibility decision.

After reading an edited block in the private draft, the following two decisions are available for an existing sample grant. The first records wording review. The second approves that exact wording for the existing cut A placement and checks its sources, heading, timing and visual dependencies.

```sh
python3 -B scripts/screenplay-demo.py review-block "$demo" --block rope
python3 -B scripts/screenplay-demo.py approve-block "$demo" --block rope
```

Removing a block grant from the trusted local `approvals.json` withdraws it on the next build or export. Whole-placement withdrawal uses an empty grants object. A restored edition must pass the same checks. Earlier output copies remain historical. Share only a newly rendered handoff for the intended recipient. MCP retains its existing tools and director scope.

## Screenshots, print and regression checks

```sh
node scripts/screenplay-browser.cjs "$demo"
open "$demo/previews/screenplay.pdf"
open "$demo/previews/comparison.png"
```

The browser check uses installed macOS Chrome, Node and Poppler’s `pdftotext`. It opens local pages with networking disabled, checks local links and images, tests 1360- and 390-pixel widths, stresses a long Unicode speech and prints the author pages and the independent handoff. `screenplay.png` and `comparison.png` are laptop screenshots. Ordinary browser Print also works offline.

CODEX-012 started at `f16b9d0`. The baseline passed 157 tests including 28 packaged checks. The packaged screenplay regression adds the two episode clocks, compatible and broken placements, changed wording and role, duplicate source occurrences, restore, visual withdrawal and byte-identical restricted output after an unrelated hidden identity change. It runs on fresh invented projects including paths with spaces. A separate local stdio check exercises the author tool catalog and the director’s exact approved wording and denied review. Strict context uses the installed tokenizer when available.

Final verification passed 158 tests, including 29 packaged checks, with zero skips. The local profile exposed all seven author tools. The director returned exactly “Keep the face obscured.” and refused author review. The midnight handoff contained six approved script blocks and three current visual references. Offline Chrome verified the laptop and narrow layouts and produced a two-page US Letter screenplay with the testimony together on the second page. Performance timing, audience interpretation and physical printer output remain human checks.
