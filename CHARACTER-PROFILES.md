# Character profiles and portrait direction

From the profile worktree, open the local private pilot:

```sh
python3 -B scripts/character-profile.py open private
```

Choose a character and an event, chronological age, age range, calendar date or registered study. **Remember opening** saves the selection as an explicit local decision. The author can leave the pilot unplaced. An empty portrait slot reads **Portrait pending.** Technical construction studies remain in the design book.

## Reproduce the invented review

Use Java 25 and Maven with the existing dependencies. Python 3.11 or later runs the editor. Pillow is required for raster intake and its tests. A rehearsal has its own journal. Repeating the demonstration preserves earlier runs.

```sh
mvn -o -q -DskipTests package
python3 -B scripts/character-profile.py demo invented
python3 -B scripts/character-profile.py open invented --rehearsal
```

Open the lamp-room description, follow the eye description to the witness’s exact words, then compare the bridge with the later recollection. The author’s correction and the witness’s statement survive as separate claims. The later volume was added after review. Its duplicate scarf passage adds a citation without adding independent corroboration. The branch rehearsal preserves a rejected attempt and a later metadata decision. All its portrait slots remain pending.

**Evidence only** shows the printed basis. **Working description** includes disputed and conditional readings. **Author-approved** requires accepted details applicable at the selected moment and prefers the author’s explicit correction. **Approved visual brief** contains separately accepted screen choices. Click a phrase to find the source, competing accounts, affected attempts and dated decisions. Select a detail before previewing an extraction correction or reassignment. A missed span can be highlighted by chapter and original paragraph. Editing a description proposes a change for the affected sentence or retains unmatched wording as a dated note. Apply the corresponding feature correction explicitly.

Chronological age, physical baseline, apparent age in the text and casting direction are independent. A registered age target is a design opportunity. Intermediate ages never inherit a neighbouring milestone merely for convenience. A physical plateau can carry forward while scars, disguises and costume continue to change. Partial Gregorian dates produce bounds; unknown events and competing variants can remain open. A recollection points to the original story event. The telling cutoff and recipient separately control disclosure. The author can register relative order with `after`, a start event with `moment`, an exclusive end with `endMoment`, and a persistence policy of `scene`, `from event`, `enduring` or `open`. Newly registered subjects begin with an unresolved physical aging rule.

## Commands and local records

Build a working invented edition and add a second expressly supplied fixture volume:

```sh
python3 -B scripts/character-profile.py build invented
python3 -B scripts/character-profile.py ingest invented --source market-days
python3 -B scripts/character-profile.py assess invented
```

The following examples use invented values. Run from the repository worktree. Put real request files in an owner-only, ignored directory. Omit `--rehearsal` to operate on the working edition.

```sh
umask 077
requests=$(mktemp -d)
cat > "$requests/moments.json" <<'JSON'
{"person":"mira","selector":{"moment":"bridge"},"other":{"moment":"recollection"}}
JSON
python3 -B scripts/character-profile.py compare invented --rehearsal --input "$requests/moments.json"

cat > "$requests/edit.json" <<'JSON'
{"action":"author fact","person":"mira","feature":"expression","value":"watchful","moment":"lamp","persistence":"scene","reason":"Invented moment study"}
JSON
python3 -B scripts/character-profile.py preview invented --rehearsal --input "$requests/edit.json"
python3 -B scripts/character-profile.py edit invented --rehearsal --input "$requests/edit.json"

cat > "$requests/attempts.json" <<'JSON'
{"person":"mira","revisions":["attempt-1","attempt-2","attempt-3"]}
JSON
python3 -B scripts/character-profile.py compare-art invented --rehearsal --input "$requests/attempts.json"
python3 -B scripts/character-profile.py restore invented --rehearsal --version 2
```

The journal, `impact.json`, `comparison.json`, `portrait-comparison.json` and any deliberately exported `restricted.json` live under the shared ignored `workfiles/profiles-017a/` directory. The CLI reports aggregate counts. The browser can preview changes before saving. Browser saves check the journal sequence. Reopen and restore use the recorded versions; a restore retains attempts and cannot resurrect withdrawn artistic approvals.

The 016 qualified reader edition and its exact split-paragraph anchors remain the private evidence authority. The profile reads accepted 016 associations, uses deterministic ranked mention retrieval and checks nearby prose. No manuscript copy is needed for a new profile journal. Reopening or exporting requires current offline approval and pins. Changed private authority blocks the old edition. An additional real source requires its own explicit authorization and a compatible source binding; the current private adapter admits only the approved selection. Existing exported offline copies must be managed separately.

A reviewed 007 entity card can be linked using `link identity` with its `entity`, `names` and `identityDecisions`. A shared alias remains ambiguous without a separate review. Supported relationship cues require an accepted citation. The application keeps story order and telling placement separate, following 008. For local visual uses, `productionRecord` accepts a registered 016 design ID, exact revision and a subset of its placement IDs. Cost and take records stay in 015.

## Artistic intake and revisions

Use only a personally authorized existing PNG or JPEG. Copy it to the profile installation’s owner-only `inbox/`. The operator maintains `inbox/art-register.json`, keyed by the original file’s SHA-256. Registration names the role, rights and origin. Roles are `identity`, `style`, `wardrobe`, `pose` and `composition`. An example entry for a verified original follows.

```json
{
  "REPLACE_WITH_ORIGINAL_DIGEST": {
    "kind": "original artwork",
    "localRights": true,
    "nonProxyAttested": true,
    "role": "identity",
    "provenance": "Operator-verified original illustrator delivery",
    "creator": "Record the actual creator",
    "settings": "unknown"
  }
}
```

```sh
inbox="$(git rev-parse --path-format=absolute --git-common-dir)/../workfiles/profiles-017a/inbox"
shasum -a 256 "$inbox/original.png"
cat > "$requests/art.json" <<'JSON'
{"person":"mira","selector":{"moment":"lamp"},"variant":"master","framing":"three-quarter view","brief":"Look toward the lamp.","reason":"Record an existing authorized delivery"}
JSON
python3.14 -B scripts/character-profile.py import-art invented --file original.png --input "$requests/art.json"
```

Use the working edition’s inbox for this example. For a rehearsal the inbox is alongside its `invented/` journal directory. Enter the actual verified digest and provenance before running the import. The original bytes are retained locally. A missing creator or model stays unknown. Unknown provenance precludes artistic approval. Changing the registered role, withdrawing local rights or changing the retained bytes makes the reference unavailable.

Use `register-proxy invented --file construction.png` on known staging input in the inbox. The local deny list keeps both original-byte and decoded-pixel fingerprints, including across profile restores. Re-encoding identical pixels or renaming a file cannot promote it. A first artistic role and identity owner are bound to the decoded original. A style reference cannot subsequently be registered as character identity. **New, unregistered raster images still require human provenance verification**; software cannot identify every screenshot or redrawn proxy by appearance.

Select an age-specific parent, approved features, variant, framing and wardrobe. Ordinary feedback yields proposed locks and changes. Unparsed wording is retained for manual assignment. Preview shows the revised private brief and conflicts. The author can edit the request fields, recheck the impact and then record a branch. Approval requires a current artistic identity revision and a specific use. Identity-reference reuse is separate from depiction. A planning record or technical proxy can never satisfy either approval. The gallery compares reference, parent and candidate at matched size. Its face detail is a crop and an isolated silhouette requires transparency. Feedback and locks still require visual inspection of an actual returned drawing.

The restricted preview is built separately from explicitly released vocabulary, scoped by recipient, telling, cutoff and applicable story time. It carries no source quotes, names, hidden reasoning, counts, artwork, local paths or revision IDs. Transmission and spending remain blocked. Private prompts, original art, journals and source mappings stay outside Git.

## Verification

```sh
mvn -o clean verify
python3 -B scripts/profile-regressions.py
```

The standalone invented browser check accepts a local URL from `serve invented --rehearsal`. Use a disposable rehearsal because the check saves an invented brief. It verifies evidence navigation, comparison, preview, save/reopen, keyboard focus, a narrow viewport and zoom. Literary interpretation and the likeness of future artwork remain author judgments.

An invented portrait revision can also be selected for a local ferry appearance assessment. Reopening the motion desk checks the decision against the selected revisions. [Motion review commands](FERRY-MOTION.md#review-a-character-revision-for-this-shot)
