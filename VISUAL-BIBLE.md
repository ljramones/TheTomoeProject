# The visual bible

Open the invented ferry at midnight. The author spread places the silhouette beside the production swatch, the proposed landing and the approved framing. The lower hem is still open. Follow **Evidence & decision** under a scene note for the archived wording, the reason for a design choice or its earlier revision.

```sh
mvn -q verify
demo=$(python3 -B scripts/visual-bible-demo.py)
open "$demo/author/index.html"
open "$demo/director/index.html"
open "$demo/minimal/index.html"
```

Each run creates a fresh workspace under ignored `workfiles/reports/`. These pages open directly from disk. The director directory stands alone, including for printing or copying. Keep the workspace, the author directory and its manifest private. The three exports use invented data. The separate assistant demo still uses its own fixture and profiles. [Assistant verification](ASSISTANT-VERIFICATION.md)

## Change the cloak

From the repository root, define this shell function and use the workspace printed by the demo. The editable `colour-change.json` proposes warmer madder red. Its evidence dependency remains the separately approved red colour family.

```sh
visual() { java -jar "$PWD/target/tomoe.jar" visual "$1" "$demo" "${@:2}"; }
visual propose "$demo/colour-change.json"
visual impact swatch@2
visual approve swatch@2
visual author warmer
open "$demo/warmer/index.html"
visual release swatch@2 midnight
visual director midnight illustrated director-warmer
open "$demo/director-warmer/index.html"
```

Impact shows the old and new values, colour codes, affected sheets and registered scene uses. Approving a revision clears the previous releases for that design. Releasing the revised swatch at midnight makes it available there. A source-conflicting blue swatch needs both `"adaptation": true` and a written `reason`. The colour check implements the ferry's red-family rule. Other artistic and evidentiary conflicts require human review.

```sh
visual withdraw swatch midnight
visual director midnight illustrated after-withdrawal
visual approve swatch@1
visual release swatch@1 midnight
visual director midnight illustrated restored-midnight
visual replay "$demo/author/manifest.json" earlier-author
open "$demo/earlier-author/index.html"
```

Replaying the author edition requires its original snapshot, project scope, referenced artwork and matching renderer. It checks every output digest. You can also open the original HTML directly. Each export requires a fresh directory. Existing copies and printouts cannot be recalled.

## Find evidence and start a sheet

```sh
visual find "his red cloak"
ref=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["evidence"][0]["ref"])' "$demo/decisions/family.json")
visual cite "$ref" > "$demo/dusk-citation.json"
visual validate
```

Find returns up to six literal matches from current readable occurrences in the configured projects, with project, binder title, branch, role and source labels. Long results have a bounded excerpt. Use `cite` to attach the exact paragraph. The saved citation binds its snapshot, universe, occurrence, revision, paragraph and binder provenance. Textual similarity, MCP handles and session cursors cannot reattach a changed citation. New proposals attach citations from the selected snapshot. After explicitly selecting a new verified snapshot, run `validate` to see affected revisions and releases. The offline edition retains the earlier excerpt for comparison.

A sheet needs a key, name, kind and universe. The following adds a provisional boat hand and an original design proposal to the invented workspace. This example uses Python solely to fill in the local universe and write two editable JSON files.

```sh
python3 - "$demo" <<'PY'
import json, sys
from pathlib import Path
p = Path(sys.argv[1])
universe = json.loads((p / "book.json").read_text())["universe"]
sheet = dict(id="boat-hand", name="Unidentified boat hand", kind="character", universe=universe)
proposal = dict(id="boat-gloves", sheet="boat-hand", universe=universe, feature="costume",
                layer="choice", value="Plain wool gloves",
                rationale="Try a readable hand shape in the night study.")
for name, data in [("new-sheet", sheet), ("gloves", proposal)]:
    (p / (name + ".json")).write_text(json.dumps(data, indent=2))
PY
visual sheet "$demo/new-sheet.json"
visual propose "$demo/gloves.json"
visual impact boat-gloves@1
visual approve boat-gloves@1
visual author with-boat-hand
open "$demo/with-boat-hand/sheet-boat-hand.html"
```

For an evidence entry, set `layer` to `evidence` and add the JSON object returned by `cite` to its `evidence` array. A search result or a similarly named character does not establish a trait. The supplied `decisions/` files show an identity-linked outline, testimony, a loan with a persistence assumption, a linked colour choice, a location diagram and a lighting study. A voice or pronunciation note can use its own feature and `visibility: "voice"` with the authorized disclosure thread.

## Workspace and authority

Keep real work under ignored `workfiles/`. Use an independent standalone archive backup. The private `scope.json` selects the immutable archive, SHA-256, universe and project aliases using the existing author configuration format. Opening the workspace verifies that pin. The demo adds its alternate cut on a temporary invented archive before producing the snapshot.

- **Catalogue.** `book.json` defines sheets, scenes, the opening scene and the local asset root. Each scene names an existing 008 telling and placement, a period and the designs it uses. Edit this list to place a design on a page. An absent placement is identified in the author edition and refused for a director export.
- **Decisions.** Proposals share a sheet and feature across revisions. Use `evidence`, `interpretation`, `choice`, `state` or `permission` to describe authority. Each design has a value and rationale. Optional evidence, identity, identity decision, event, temporal ordering, period, telling and placement can narrow its use. For shared designs, `depends` names the supporting design. The approval binds its exact approved revision. Keep an unregistered subject provisional.
- **Variants.** Scene uses select candidate designs. A specified event must match the selected beat. A specified period, placement or telling must match the scene. Among matches, the most specific event takes precedence, then period, placement and telling. Ties appear side by side for the author and stay out of the director card. The invented later-era page is an adaptation study. The flashback follows the loan's earlier event.
- **Approval.** Use `propose` for edits, `approve design@revision` to select an exact revision, and `revoke design` to remove approval. The private journal retains superseded decisions. `impact` follows registered uses and dependent approvals. `validate` reports stale bindings. The original source, reviewed identity decision, temporal order, dependent approvals and image bytes are rechecked when needed. Treat the catalogue, journal and scope as trusted local operator files.
- **Screen use.** `release design@revision scene` requires an applicable approved choice or permission, an unambiguous variant, and current narrative authority at the selected placement. Face and voice releases additionally require current confirmation of the named thread there. Recorded visible or reflected identifying marks require review. Each illustrated export starts from the placement's positive releases. A separate minimal export uses the original 008 director wording. Use `withdraw design scene` to remove a screen release.
- **Illustrations.** Give a local PNG or JPEG its file relative to `assetRoot`, SHA-256 `digest`, `provenance`, optional `creator`, `revision` and allowed `uses` (`author`, `screen`, `colour-study`). The operator must review the pixels, rights, wording and intended scope. A colour-only reference supplies no releasable portrait. Approve the swatch separately. Screen raster use also requires an explicit visibility classification. Derivatives are fresh opaque RGB PNGs. Limits are 12 MB, 4,096 pixels per side and ten million pixels total. Only bundled diagrams can supply SVG. Tomoe cannot recognize a spoiler in a face, reflection, caption or drawing.

## Scene reference for CODEX-012

`director/scene.json` has schema version 1. `framing` contains approved instructions. `designs` holds an approved appearance or state with its revision, public `designRevision`, and optionally a swatch or neutral local image filename. `questions` holds explicitly released safe questions using the same revision fields. To hand off a state or question, approve the safe wording as a separate permission with feature `state` or `question` and release it for that placement. The public design key binds the projected wording, revision, swatch and derivative bytes where present. The private manifest holds the catalogue, journal, archive identity and file digests.

`scene.txt` is the short pasteable companion. It and `index.html` render from that JSON projection. The minimal midnight text is exactly “Keep the face obscured.” The illustrated example separately releases the hooded silhouette, wool swatch and deck plan. Its directory has no link to author notes or source artwork.

## Verification

The packaged CLI regression builds a fresh invented book in a Unicode path containing spaces from another working directory. It checks exact citations across restart, source drift with a duplicate elsewhere, unavailable evidence, identity reversal, labelled competing research, conflicting variants, rollback, immutable earlier editions, image substitution, clean image derivatives, disclosure withdrawal and byte-identical bundles after irrelevant private changes. The existing MCP and assistant suites exercise their original interfaces.

The optional visual check requires local Chrome on macOS and Node. Run it once against a fresh demo. It opens every HTML page with the network offline, checks local links and fragment targets, image loading, keyboard focus and horizontal fit at 1280 × 900 and 390 × 844. It saves two invented screenshots and three print PDFs alongside the edition directories.

```sh
node scripts/visual-bible-browser.cjs "$demo"
open "$demo/author-preview.png"
open "$demo/director-print.pdf"
```

### CODEX-011 assessment

Local main started at `f8aabf0`. The initial offline build passed 153 tests, including 24 packaged checks. The completed suite passed 154 tests, including 25 packaged checks. Fresh 010A fixtures passed the original stdio and installed Codex direct-RPC checks before and after implementation. The author followed a citation, and the original director returned its one framing instruction and denied review. Both checks used zero model turns. Hosted assistant compatibility remains unverified.

The independently approved illustrated midnight export contains three designs. Substituting a different paragraph at the same source or reversing the named identity decision removed the affected design. Withdrawing director disclosure removed the framing and its dependent releases. An unrelated private research edit left every byte of both midnight bundles identical. The confirmation-only portrait produced a clean derivative at its authorized placement. The alternate cut lacked that placement.

An independent copy of the previously verified private restore passed digest, SQLite integrity and foreign-key checks. One manuscript binder item resolved twice to the same occurrence, exact paragraph and wording. The original and copied archives retained their digests. A private evidence preview remains under ignored reports. The baseline inventory covered 3,244 pre-existing files. All were still present with their original sizes. Modification timestamps matched for 3,243 files. The sole timestamp change was Finder metadata at `workfiles/reports/.DS_Store`. The inventory recorded size and time, so it cannot establish whether the metadata contents changed. Only the invented ferry supplied visual decisions or screenshots.

The local character and world design book adds a revision-pinned manifest, private evidence index and production handoff. [Design book](DESIGN.md)
