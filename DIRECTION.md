# Direct the midnight crossing

Open the invented ferry at the lift of the red fold. Drag the left monitor to orbit the set. Switch the right monitor to **Nia’s eye**. Use **Test lateral move** to seek to the first frame where the shot camera reveals the face. **Restore safe version** keeps the playhead at the same instant. **Clue frame** and **Compare looks** put Painted Film and Dark Seinen on the same camera, geometry, lighting and frame.

## Open the local room

From the direction worktree, build with Java 25 and prepare a new synthetic workspace. The first preparation includes the 007/008 ferry, 011 visual releases, 012 screenplay and 012A studio. Subsequent openings use the saved files directly.

```sh
mvn -o -q package
python3 -B scripts/direction-demo.py
room="$PWD/workfiles/direction-013/current"
open "$room/viewer/index.html"
```

To import the optional reference catalogue, supply its actual ZIP or extracted directory. The importer validates the four members, image containers, numbered records and private-use flags. The **References** panel distinguishes supplied wording, suggested annotations and editable private notes. Two images illustrate independent compositions and clothing. The controlled comparison always renders the local set.

```sh
python3 -B scripts/direction-demo.py import-styles --styles "$PRIVATE_STYLE_ZIP"
```

| Task | Control |
|---|---|
| Inspect the camera | Drag or scroll the inspection monitor. Switch to Plan for the world axis and north arrow. Guides show the sampled camera path, camera frustum and witness rays. |
| Step a cut | Click a shot segment, drag the frame slider or use the arrow keys. Space plays the sequence. |
| Move the camera | In Continuity, choose the shore, side or far middle mark. The recognition shot interpolates back to its original endpoint. Select a finding to seek to its start. |
| Compare looks | Choose Clue frame and Compare looks. Both looks scrub together. Lock camera also prevents accidental mark edits during inspection. |
| Try a style override | Set the intent, choose the series, sequence, scene or shot layer, edit a treatment or contour and supply a reason. Revert layer restores inheritance. |
| Save or undo | Save revision retains the selection, playhead, camera setup, overrides and local notes in this browser at this workspace URL. Reopen a saved revision in Handoff. Undo restores the previous edit. |
| Inspect permissions | Open Handoff, then the approved synthetic provider preview. It contains only the shot brief, safe capability checklist and a reviewed frame. |

The following opens the studies directly, examines the sampled failure, saves a separate private direction revision, restores the safe preview and opens the provider dry run.

```sh
open "file://$room/viewer/index.html?compare=1"
open "file://$room/viewer/index.html?mark=Far%20mark&finding=1"
python3 -B scripts/direction-demo.py inspect --cut A --shot 03 --mark "Far mark"
python3 -B scripts/direction-demo.py revise --cut A --shot 03 --mark "Far mark" --reason "Review the side of the hood at maximum travel"
open "file://$room/viewer/index.html?setup=safe"
open "$room/restricted/index.html"
```

**Save shot choice for 014** downloads the current shot selection for a portable Java handoff. Run `python3 -B scripts/direction-demo.py revise --choices "$HOME/Downloads/direction-choice.json"`. Java rechecks the source grant and edition, then writes a separate directory containing the ordered intervals, block and design revisions, camera keys, entry and exit anchors, sound cues, selected changes, findings and open decisions. The base handoff is in `viewer/014-handoff.json`. Static fallback views are in `viewer/painted.png`, `viewer/seinen.png` and `viewer/plan.png`.

## Timing and staging

These are adaptation estimates from the granted crossing blocks. The 17-second testimony move occurs at the episode break. The extra four seconds in Cut B hold the boat’s departure and Nia’s lowering hand. All crossing frames are allocated.

| Shot | Cut A frames | Cut B frames | Source blocks |
|---|---|---|---|
| The landing | [0, 120) | [0, 120) | Rope |
| A turn toward water | [120, 216) | [120, 216) | Oar |
| The red fold | [216, 480) | [216, 480) | Red, hood |
| Almost speaking | [480, 600) | [480, 600) | Breath |
| Out of the light | [600, 672) | [600, 768) | Cut-specific closing |

Dimensions, joint poses, wind and camera marks are provisional staging choices over the released ferry plan. East is +X, up is +Y, north is −Z. The level water surface is at Y = 0 metres. The shore witness takes a step on the landing. The ferry carries the passenger, seats, rails, oar and planted feet in its local coordinate system. The hood has an opening and a separate face surface. The cloth panel delays its lift relative to the turn. Cameras use a vertical field of view and an explicit aspect ratio. Season defaults can be set during preparation, for example `--fps 24000/1001 --aspect 16/9 --fov-scale 1.05`. The model rounds absolute boundaries once.

## What the checks establish

Java evaluates every frame using the same meshes and transforms delivered to the local triangle rasterizer. Five samples per target are tested against the frustum, facing direction, projected size and segment intersections. Direct face disclosure also checks the visible face and eye pixels in a cropped 640-pixel-wide depth buffer from the shot camera. A single exposed pixel triggers a finding, including a cheek edge between sample rays. The minimum projected diameter for the ray check is two pixels at a 960-pixel view. Ray endpoints use a 0.002 segment tolerance. A planted foot may move 0.025 metres relative to the deck before a finding begins. Contiguous failing frames become individually seekable intervals. Coverage and open questions remain available for a clean run.

The staging controls exercise direct disclosure, a bounded planar mirror, witness-only occlusion, an axis reversal and neutral reset, sliding contact, incompatible hand assignments, the event-ordered loan, unknown/dry/wet hem state, cut gaps and overlaps, and oar sound across silence. The loan’s author-only state follows the established earlier event when the flashback is shown later. A staged contact can establish wetness and leaving the water preserves it. Editorial overrides record a reason. Scope and synthetic shot permissions are checked separately. Possible visibility says nothing about recognition. Rippled-water reflections, shadow recognition, the actor’s interpretation and final footage require human review.

Painted Film and Dark Seinen are locally implemented rendering treatments. Both use the released madder material. The clue-frame comparison measures linear-sRGB luminance and the distance between the visible cloth and its adjacent background samples. The study flags linear RGB distance below 0.105 for review. Only frontmost surfaces receive contour ink. Other treatments and private cards are planning and prompt studies. Larry’s selection can change one field at one level without changing the approved character or set.

## Dry run and qualification

The proposed route is Kling 4.0 through Higgsfield’s Frames tab. The guide describes first/last frames, up to ten keyframes and a 3–30 second duration. The direct Kling route has a separate checklist with model, interface, timing, reference and audio support unverified. An exact lens path and guaranteed concealment cannot be enforced through the prompt. The restricted preview records the delivery block. Source images, private reasons and character identity sheets stay in the private workspace. No request is sent. [Higgsfield’s Kling guide](https://higgsfield.ai/creator-hub/help-center/ai-models/how-do-i-use-kling)

The offline build revalidates the synthetic studio grant, applicable screenplay approvals, the selected block order and wording, design releases and timing. A new restricted package also needs the separate workspace-specific approval for A-03. It contains only `index.html`, `shot.json` and `clue.png`. Test the current approval with `python3 -B scripts/direction-demo.py release`. Existing releases are historical.

```sh
mvn -o -q verify
python3 -B scripts/direction-demo.py browser
open "$room/qualification/contact-sheet.jpg"
```

The browser qualification uses the repository’s offline Chrome driver. It measures Java/browser projection parity, exercises controls and save/reopen, checks a narrow layout and captures the matching views, comparison and corrected camera. The inspectable plan and static frames remain usable when scripting is unavailable.
