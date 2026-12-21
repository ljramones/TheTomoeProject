# Screen The Empty Peg

Start in the screening room. **Play ending A** and **Play ending B** stop on the last frame of episode one. **Continue into episode two** resumes with the next programme frame. Seamless review plays across the break. The recommended treatment stays out of the first screening.

From this worktree, with Java 25 and the existing Maven dependencies:

```sh
mvn -o -q -DskipTests package
python3 -B scripts/storyboard-demo.py --open
```

Each preparation builds a fresh synthetic 013 workspace, then writes a new screening under the ignored `workfiles/storyboards` directory. Earlier workspaces and their decisions stay available. To reopen the prepared edition, use `python3 -B scripts/storyboard-demo.py open`. The player runs from a file URL. The two H.264/AAC movies also open directly in QuickTime Player.

```sh
room="$PWD/workfiles/storyboards/current"
open "$room/player/media/A.mp4" "$room/player/media/B.mp4"
open "$room/player/storyboard.pdf" "$room/player/episode-breaks.jpg"
```

## Screen, compare and revise

- Space plays or pauses. The arrows step one frame. A panel seeks the movie, and the strip highlights the current panel. Focal, motion and eyeline guides are optional study overlays on the directed panels. They are excluded from the movies. Zoom adjusts the panel strip. Print current cut prints the active edit. The landscape PDF contains all three prepared editions.
- Compare aligns the other performance by shot and offset. An exhausted or absent counterpart leaves a labeled gap. Switch at this beat retains the shared moment. The episode clock plays the complete planning canvas with separately identified outlines, titles and unallocated time. Use Skip unallocated to bypass a gap. An unscheduled reveal has no screen time.
- At the continuity desk, jump to a zero-based crossing frame. The source and screening clocks are both visible. Compare witness and camera or compare looks to see the same 47 frames on a synchronized clock with the same sound. Silence refers to the indicated source, such as the oar. Water continues underneath it. The sound desk offers separate ambience, effects and dialogue mute and solo controls.
- In the edit room choose Open B at oar silence, Preview two-second hold and Save B-short. Compare B-short with B. Reopen saved revision retrieves the local choice, and Restore B returns to the original seven-second departure. No frames are removed from the red clue. The boat and camera retain their original sampled travel. The shorter hand-lowering gesture finishes at its new exit.
- Move testimony across the episode boundary or change a panel’s duration. The edit clock groups picture, dialogue and captions. Trimming a spoken line, a clue or locked motion produces a finding. Extending an eligible resting pose adds a picture hold and ambience. Missing testimony or dusk setup produces a seekable editorial finding. Injected physical and disclosure faults are private inspection controls. A faulty draft can be saved. Resolve the findings before exporting it.
- Download edit saves the private choices to a portable JSON file. JavaScript in the player and Node in the exporter run the same frame edit. Imported choices bind to the edition that produced them.

```sh
python3 -B scripts/storyboard-demo.py revise --edition B-short
python3 -B scripts/storyboard-demo.py export --edition B-short
python3 -B scripts/storyboard-demo.py export --draft "$HOME/Downloads/ferry-edit.json"
python3 -B scripts/storyboard-demo.py restricted --edition A
python3 -B scripts/storyboard-demo.py verify
node scripts/storyboard-browser.cjs "$room"
```

To check a second independent encode, retain the first workspace path with `first=$(cd "$room" && pwd -P)`, run `python3 -B scripts/storyboard-demo.py` again, then run `python3 -B scripts/storyboard-demo.py verify --against "$first"`. This compares both edit lists and independently decoded reference frames.

## What the clocks mean

The movies use the rational rate inherited from 013, 24/1 for this fixture, and a 16:9 picture. All intervals are zero-based with exclusive ends. For the crossing, screening frame equals crossing start plus source frame. The 20-second dusk scene places crossing frame 288 at screening frame 768. The decimal sample position at a boundary is derived from its absolute frame and rounded once to the nearest 48 kHz sample. Cut comparisons preserve native frame cadence.

| 24 fps | A | B | B-short |
|---|---:|---:|---:|
| Episode one outside crossing | 888 frames | 480 | 480 |
| Crossing | 672 | 768 | 720 |
| Episode two opening | 408 | 816 | 816 |
| Full screening | 1,968 | 2,064 | 2,016 |
| Episode one planned | 14:50 | 14:37 | 14:35 |
| Episode one unallocated | 09:10 | 09:23 | 09:25 |

The first readable wind-open fold uses the first frame with a lift above 0.35 and clear camera and witness cloth samples. The selected recognition pose is a separate panel. Shot 05 begins at crossing time 00:00:25:00 and screening time 00:00:45:00. A cuts from it at 00:00:48:00. B holds through 00:00:51:23, and B-short through 00:00:49:23. Testimony accounts for 17 seconds on the other side of the break in B. The second episode starts at its own frame zero in all three edits.

## Sources, files and limits

The 013 handoff supplies shots, camera keys, entry and exit poses and design revisions. Its compact shot records do not include a raster for every frame, earlier and later scenes, or audio. The Java adapter reconstructs released staging with the original rig, checks node transforms, camera and reference projections from the per-frame direction export, and renders clean pictures at the original 640 × 360 resolution. The three other scenes use original provisional private drawings. The 012 screenplay supplies their actions, words, durations and placements. The 008 narrative assessment supplies the setup and testimony dependencies. A cloak loan, a sightline or Nia’s statement does not confirm the wearer.

The full private manifest is in `private/manifest.json`, its authority inputs are in `private/authority.json`, and the local shot list for the next increment is in `private/015-planning.json`. The archive stays outside the player. Only the reviewed synthetic A-03 still has a positive restricted preview grant. The separately encoded one-second silent sample contains just that permitted image. A moving shot, speech and changed editions need fresh scope. The export rechecks the live 013 permission before making the restricted sample.

For CODEX-015, read `workfiles/storyboards/current/private/015-planning.json` in the checkout that prepared the screening. Its `animatic/planning-015.v1` schema groups 45 shot uses across the three edits into 17 setups. The three departure timings have separate entries. Reference roles, entry and exit candidates, dependencies and open creative decisions travel with each setup. The list is private planning input. Production use requires its own authorization. All three edits remain available for human screening. The artwork is provisional and audience recognition remains open.

The demo uses local FFmpeg/ffprobe, Node, Chrome, Poppler’s pdftotext, and an installed Python with Pillow and NumPy. The launcher finds a compatible local Python when needed. Existing movies and boards play without those build tools. No software is installed. macOS system voices supply an offline scratch read where available. Timed captions remain available if speech is unavailable. To use your own recording, run `python3 -B scripts/storyboard-demo.py --voices "/path/to/recordings"` with `say.wav` and `ask.wav` in that directory. The import checks that each complete line fits its assigned interval. Music is off.

The verifier independently decodes every picture and the stereo mix, checks edit boundaries, sync, printable text, restricted tracks and the clue region. The original look tolerance is 0.001 around the reported rounded 013 scores. The decoded measurement uses the aligned original cloth mask and is reported separately. Java/browser reference projection tolerance remains 1e-8. Rippled-water reflections, recognition from shadow, the impact of the performance and final compressed readability still need a human screening.
