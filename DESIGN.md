# Character and world design book

From a built checkout, open the approved local edition with the following command. The reader stays stopped. Compare **near** and **apart** beside the same camera. Turn on **Compare saved choice** to see the difference before saving. Select **Shot distance** to check whether the silhouettes still read. Control-C closes the local book.

```sh
python3 -B scripts/design-book.py open private
```

## Build and operate

Java 25 supplies the packaged deterministic retrieval implementation. Python 3.11 or later serves the book on loopback. The production compatibility checks also use the existing production desk's local Python/Pillow/NumPy installation. All editions live in the repository's shared ignored workfiles directory.

```sh
mvn -o -q -DskipTests package
python3 -B scripts/design-book.py build invented
python3 -B scripts/design-book.py open invented
python3 -B scripts/design-book.py compare invented --key carry
python3 -B scripts/design-book.py revise invented --key carry --value right
python3 -B scripts/design-book.py undo invented
python3 -B scripts/design-book.py restore invented
python3 -B scripts/design-book.py validate invented
python3 -B scripts/design-book.py validate-manifest --manifest examples/design/manifest.json
```

Every build creates a new owner-only directory under `workfiles/design-016/{invented,private}/edition-*`. The current pointer selects the most recent build. Use `--edition edition-…` to reopen an earlier one. The files are `book.json` for source anchors and revisions and `history.json` for dated decisions. The browser reads evidence through the local application. Open **Evidence** to inspect wording, adjacent paragraphs and the original chapter, paragraph, part and code-point interval. Add a missed span by selecting the exact wording. Apply an interpretation, observer and scene condition explicitly. A proposed subject can remain unresolved even after its wording has been reviewed.

Change a proportion, attachment or distance, then inspect its dependent views. **Arrival surface** changes the arrival study and preserves the neutral turnaround. Approval applies to one exact design revision. Withdrawal removes permission to export the corresponding card. In the invented edition, choose **Shoulder height**, enter a reason, approve the revision and separately release the scale card to run the restricted export.

```sh
python3 -B scripts/design-book.py restricted invented
```

The new `released-scale.html` contains only the released construction ratio, its two scale marks and generic labels. The author book can print its paired spread, turnarounds and dated decisions using **Print local design packet**. Saved HTML and printed packets are independently retained copies. An approval change blocks future access through the application. It cannot recall a saved print or export.

## Approved offline edition

The private build requires the supported reader's current binding, integrity checks, edition-specific author approval, supported synthetic qualification and real verification receipt. It also requires stopped reader leases. Reader integrity checks may hash previously pinned source artifacts. Only the verified, materialized chapter strings enter retrieval. The design tool cannot approve an edition or start the reader. It repeats the authority check on reads, decisions and printing. An open browser periodically rechecks access. Close it promptly after use.

Supply a private `subjects.json` in `workfiles/design-016/` with the same fields as the invented subject fixture. The private installation retains its own seeds. A seed identifies a search subject and confers no evidence, appearance or rights.

```sh
python3 -B scripts/design-book.py build private
python3 -B scripts/design-book.py validate private
python3 -B scripts/design-book.py open private
python3 -B scripts/design-book.py remove invented --edition edition-EXAMPLE
```

Replace the example directory name with the generated edition you intend to remove. The removal command operates on that design edition only. Private search results remain candidates. The viewer's setting geometry, proportions, wardrobe, objects, pose and colour begin as drawing assumptions. Photorealism, historical accuracy and literary interpretation require independent judgment.

## Production handoff

The following checks use a prepared invented 015 workspace in the checkout running these commands. `PRODUCTION.md` describes preparing one for a future rehearsal. The two design commands consume its existing assets. They never submit a job. The second command copies the rehearsal before changing the prop revision.

```sh
python3.14 -B scripts/design-book.py production invented
python3.14 -B scripts/design-book.py qualify-production invented
```

`workfiles/design-016/production/design-manifest.json` uses `visual/design-manifest.v1`. Each entry has a stable world-qualified design ID, exact revision, role, view, state, applicable placements, a dependency-ID-to-revision map, focus, framing, aspect, audience, rights, approval and invalidation conditions. `external` is always false. The private source index stays separate. A complete invented book example is in `examples/design/manifest.json`.

`readiness.json` pairs cut and shot ID with the 014 setup, then joins released design revisions and reference roles to the 015 assets. It retains ordered references, opening/closing frames and each simulated package's current eligibility. The local study supplies no destination permission, financial authority or take acceptance. Existing eligible assets carry zero additional design credits. Unfilled setups remain separate requirements. The restricted ferry sample retains its one-second silent A-03 allowance.

The combined rehearsal against 015 revision `810794a` regenerated all 45 placement rows from the 014 edit across 17 distinct setups. Ten setups lacked reference roles. Revising the prop invalidated six of seven simulated packages and three uses of the affected setup. The text-only package remained eligible. The 33 prior journal events survived byte-for-byte and the change introduced zero charges. The independent production audit counted 60 simulated credits and verified a byte-identical restored A edit.

The desk enforces the still limit of five ordered references and the video limit of ten at 16:9. Starting-frame mode may add a closing frame and excludes the ordered reference list. Pricing, simulated releases, expenditure and take approval remain in 015. Revising the prop keeps prior journal records and marks dependent boundary composites for review. A private book cannot enter this handoff.

## Verification

The packaged design checks exercise source ordinals, Unicode part boundaries, missing and stale approvals, separate release, conflicting testimony, edited associations, unchanged unrelated disclosures and loopback access. The geometric check compares both camera distances, tests a one-pixel grounding fault and its repair, and allows 0.012 absolute deviation in the projected shoulder-to-figure ratio. These checks do not measure recognition or artistic quality.

For a visual check, build a disposable invented edition and run `serve invented` instead of `open invented`. Pass the printed loopback URL to the local browser check. It exercises its selected invented edition, including two recorded decisions. Keep the bearer URL local. The private author book should be opened by its owner only.

```sh
node scripts/design-geometry.cjs
node scripts/design-browser.cjs "$INVENTED_LOOPBACK_URL"
```

The integrated Java 25 qualification ran 134 unit tests and 36 packaged checks, including the offline reader. Local Chrome exercised the invented edition at 1440 and 360 CSS pixels, changed all four study prompts, compared and saved a choice, reopened it, restored it, and checked keyboard focus, zoom and the print gate. Visual inspection covered the paired composition, turnaround captions and printed packet. All media used for this qualification were invented fixtures.

For age-specific profiles, author corrections and artistic portrait revisions, open the [character profile guide](CHARACTER-PROFILES.md).
