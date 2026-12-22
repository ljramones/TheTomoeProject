# Review the three-second ferry shot

The 015 production desk includes the launch command under **Open the three-second ferry review**. Archived 015 desks retain their original interface. From the qualification worktree, open the prepared desk.

```sh
python3 -B scripts/motion-review.py open
```

**Watch** starts twelve frames before the proposed return. The first viewing uses the original shore camera, Painted Film and the existing mix. The notice-and-time question starts unanswered. Space plays or pauses. Left and right step through indexed pictures. Choose the three-second loop or the loop with both joins, at normal or quarter speed.

**Compare** synchronizes the original edit, board and candidate slot. Select **Local reference replay** to practice a substitution. **Restore original** returns to the original picture. The original stereo track and caption timing run through both joins. The source movie stays read-only. The incoming neighbour is 707, the first replacement picture 708, the last replacement picture 779 and the outgoing neighbour 780.

Use the virtual reversal, slip and freeze options to inspect failure cases made entirely from original picture indices. **Jump to first deviation** seeks to the affected edit frame. The comparison clock reports the mapped source picture.

**Inspect** opens the decoded pictures at native resolution, with optional projections on the reference. The cloth mask belongs to the original checkpoint only. The landmark table reports position, consecutive displacement, deck travel and camera travel. Coordinates outside the image are labelled. The original far-camera diagnostic opens separately. Reference overlays never identify a face or a garment in a returned image.

**Review notes** saves frame or interval marks with a reason, source and optional landmark. Click the picture to locate a mark. Candidate marks are normalized to 640 × 360 for comparison with the reference camera. Unknown/low-confidence observations cannot supply a measured residual. Reopen, jump to, revise or undo a mark in the same browser and workspace. Inspection of an imported return is recorded explicitly for each frame and each join. Saving notes confers no approval. Browser storage is private to that browser and subject to its file-URL storage and cleanup policy.

## Reproduce from existing media

Use Java 25, the existing Maven cache, FFmpeg/ffprobe and an installed Python with Pillow and NumPy. Preparation reads a completed 015 invented rehearsal and follows its pinned 014 and 013 sources. Point at the **015 rehearsal**, rather than its HTML page. A new private directory is created for each successful preparation. The previous edition remains available via `--workspace`. Missing or conflicting core inputs produce a blocked report and leave the current edition in place. Never run a media builder to fill a gap.

```sh
mvn -o -q -DskipTests package
python3 -B scripts/motion-review.py prepare
python3 -B scripts/motion-review.py verify
python3 -B scripts/motion-review.py qualify
python3 -B scripts/motion-review.py open
```

An explicit source can be selected with `prepare --edition "/path/to/015/workfiles/production-015/current"`. The local launch command rechecks source and derived picture digests. Always use it to reopen an edition. An already-open browser tab displays its loaded snapshot. Changing a source, candidate, window or qualification method requires a matching review binding. All program outputs stay under ignored `workfiles/motion-017b/`.

| Output under `current/` | Purpose |
|---|---|
| `desk/index.html` | Local screening and annotation UI |
| `operator-report.md` | Versioned findings, measurements, fault expectations and earlier simulated receipts |
| `desk/review-sheet.txt` | Future experiment on paper, blocked for transmission |
| `qualification.json` | Results of independent receipt, stale-input, source and journal checks |
| `activity.json` | Counts of decoder, probe and scalar-measurement child processes in preparation |
| `inputs.json`, `assets.json`, `case.json` | Private source pins, derived picture pins, decoded time coordinates and case evidence |
| `intake/` | Unchanged local imports, indexed by digest with a case-specific receipt |

## What qualifies

The source contract is `animatic/planning-015.v1`. Each of 45 placements resolves by cut and shot ID to one of 17 setups. A-03 spans [696, 960) with a checked crossing offset of 480. The proposal [708, 780) corresponds to source [228, 300). It sits inside one reveal. The full directed shot’s last shoulder pose occurs outside the proposed excerpt. Larry still needs to judge whether the interior opening and closing poses are useful boundary art.

| Edit | Clip | Crossing | Significance |
|---:|---:|---:|---|
| 707 | −1 | 227 | Incoming neighbour |
| 708 | 0 | 228 | First displayed picture |
| 719 | 11 | 239 | First readable fold in the reference model |
| 745 | 37 | 265 | First exposure in the original far-camera control |
| 768 | 60 | 288 | Recognition checkpoint |
| 779 | 71 | 299 | Final displayed picture |
| 780 | 72 | 300 | Exclusive end and first original picture after substitution |

The test specification is `ferry-motion/1`. The report binds each check to one edition, method, tolerance, measured result and evidence location. The desk recognizes pass, fail, unknown and not-applicable.

- Display-order PTS must span the exact 24 fps cadence. A future return must be a decodable upright 16:9 H.264 MP4 with a single picture stream, 72 frames and three seconds of presentation. Audio and extra streams are violations. Repeated pictures are reported separately from repeated timestamps. Deliberate holds need shot context.
- The original RGB checkpoint must match its archived decoded signature. The inherited 014 board-to-decode limit is mean absolute difference below 5 on the 0–255 scale. The graphic seeks are independent of browser seek accuracy. During playback the original media clock supplies presented frame timestamps. A slow display can skip presentation opportunities; playback alone never marks frames reviewed.
- The 013 camera, deck and five anchor projections must match the archived samples within the original component tolerance of 1e-8. Its native 640 × 360 depth-tested material measurement covers intermediate and edge frames. The far control’s two pixels at source 265 are measured at that resolution. Its separate source-432 observation lies outside this interval. The 0.105 material-contrast review threshold belongs to the original calibrated method only.
- For a new take, proposed landmark diagnostic tolerances are 2 reference pixels for position and 1 reference pixel/frame for velocity, with confidence at least 0.8. The shore mooring is fixed in world coordinates and can be offscreen in the shot. A model trajectory cannot establish an independently observed candidate trajectory. Mark contact, occlusion, grip, reflections, shadows, watermarks and disclosures by inspection. Distinguish the model’s witness rays, viewer rays and a human’s recognition.
- The audio check accounts for initial AAC skip samples and trailing padding before selecting [1,416,000, 1,560,000) at 48 kHz. Each channel supplies 144,000 sample frames. The original overlap cues and caption events remain at their edit coordinates.
- Failure examples use virtual source indices, landmark sequences, target-specific observations and metadata mutations. They cover matching endpoints with an interior reversal, freezing, a planned hold, changed join velocity, delayed/early/lost clues, stale masks and incomplete coverage. The 015 eight-second receipts remain separate. One exposed four frames from edit 768 and one shifted twelve from edit 792, beyond this window. An earlier creative rejection leaves its simulated debit posted.

## Future local receipt

The empty slot reads **No provider take**. A later operator with a legitimately supplied local file can bind it to this exact case. Obtain the binding from the current edition. An example for that future local import follows.

```sh
review_id=$(python3 -B scripts/motion-review.py id)
python3 -B scripts/motion-review.py import --case-id "$review_id" --media "/path/to/local-return.mp4"
python3 -B scripts/motion-review.py open
```

Invalid bytes, extra tracks, timing failures or a stale case go to local quarantine. Re-importing identical bytes and binding reuses the original and receipt. A changed return starts a distinct review. Technical intake leaves a valid return pending. The untouched edit supplies the sound. `restore` clears the selected return and retains its original bytes and prior notes. No genuine three-second return was available in the offline rehearsal.

## Verification

```sh
mvn -o -q clean '-Dtest=CrossingTest#deckContactAndEventBeforeTelling+rateAndHalfOpenCuts+axisAndSoundControls,GraphTest,NarrativeTest,ContinuityTest,EditorialTest,EvidencePacketTest' package
mvn -o -q '-Dtest=MotionReviewCliIT,GraphCliIT,NarrativeCliIT,ContinuityCliIT,EditorialCliIT' surefire:test
python3 -B scripts/motion-review.py test
python3 -B scripts/motion-review.py verify
python3 -B scripts/motion-review.py qualify
node scripts/motion-browser.cjs workfiles/motion-017b/current
```

The test selection exercises deterministic geometry, identity, disclosure, continuity, editorial history and packaged command paths. Two rendering methods in CrossingTest, DirectionCliIT, StoryboardCliIT, ProductionCliIT, ScreenplayCliIT and McpCliIT are excluded from this rehearsal. Model, provider, reader and unrelated archive suites are outside this selection. Browser checks use a disposable, network-disabled Chrome profile and the debugging pipe. The media path only decodes local files. The Java measurement process returns coordinates and material counts. The 015 ledger is opened read-only and immutable.

The operator report records the outstanding permissions, unknown price and zero commitments separately. A future 480p draft cannot certify two native face pixels. Any 1080p follow-up, generation, external reference, quote disclosure or spending would need a new decision. Integration and publication belong to Session 1.

## Review a character revision for this shot

The appearance review joins an explicit invented profile revision to the current case, shot and selected footage. Prepare the desk and build the invented profile rehearsal, then record a local assessment after inspecting the shot. Repeat `--attempt` for additional dependencies.

```sh
python3 -B scripts/character-profile.py demo invented
journal=$(python3 -B -c "import sys; sys.path.insert(0,'scripts'); from profiles.demo import installed; print(installed())")
python3 -B scripts/motion-review.py review-profile --journal "$journal" --attempt attempt-3 --decision 'needs revision'
python3 -B scripts/motion-review.py verify
python3 -B scripts/motion-review.py open
```

The desk displays the decision on reopening. A change to an applicable trait, the selected brief, the adopted portrait or its depiction approval makes the earlier assessment stale. Unrelated character changes and unadopted alternatives leave it current. A new assessment appends a record under the motion workspace. A different return requires its own review. Frame observations, technical qualification, source receipts and the production ledger keep their original bindings. A metadata rehearsal can support a planning assessment only. Artistic depiction requires an approved original. The ferry admits invented journals exclusively. An open tab reflects its last verified snapshot.
