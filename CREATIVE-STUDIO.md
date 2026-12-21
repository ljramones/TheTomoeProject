# Creative Studio

**Larry:** Where would you end episode one if viewers should form their own suspicion?

**Assistant:** I’d choose Cut B. At the midnight landing, “Even the oar is quiet now. Nia lowers her hand without a sound.” In A we stay through the watch room. Nia says, “I saw the keeper cross.” The guard stills the cup. A leaves the audience to consider an accusation. B gives them the break to decide what the red shape means. Follow B’s midnight closing and A’s testimony placement to read both endings.

**Larry:** Does the guard still have a reason to question Oren?

**Assistant:** Yes. In B the testimony opens episode two before the dawn questioning. The dependency records what he heard. His belief about the passenger remains open. The account moves 17 estimated seconds across the break. The longer crossing adds four, so episode one loses 13.

This exchange is an editorial reading of the invented ferry. The rehearsal below obtains the lines, clocks, dependency and visual releases from the current studio and prints fresh references.

## Try the conversation offline

From the repository root, build the Java 25 JAR with `mvn -q package`. Prepare a fresh synthetic project and exercise it with these two commands.

```sh
studio=$(python3 -B scripts/creative-studio.py prepare --sources)
python3 -B scripts/creative-studio.py exercise "$studio"
```

The optional `--sources` flag grants just the invented testimony paragraph. Omit it for a studio with no passage lookup. To enable strictly counted evidence packets, add `--tokenizer "$PWD/workfiles/tokenizers/llama31.json"` to preparation if the verified local Burr installation is present. Preparation writes under ignored `workfiles/studios/`. The rehearsal uses stdio without inference, credentials or a tunnel.

```sh
open "$studio/preview.html"
java -jar target/tomoe.jar studio serve --config "$studio/grant.json"
```

A silent foreground server waits for MCP input. Control-C or end-of-file stops it. Run `python3 -B scripts/creative-studio.py revoke "$studio"` to withdraw the grant, including for an already-running child. Fresh references come from status after a restart. Reopening a reviewed scope requires an explicit local `grant`; a changed edition needs a new preview.

## Read-only tool contract

| Tool | Operations and references |
| --- | --- |
| `tomoe_status` | Returns the project, edition, cuts, episode references, available operations and strict-packet availability. |
| `tomoe_episode` | Use an episode reference for `board`, `clock`, `transition` or `dependencies`. The transition returns both scene references and starting block offsets. |
| `tomoe_screenplay` | `list` by episode. `read` complete blocks by placement and offset, or one exact block by reference. `origin` by block returns its reviewed adaptation classification and permitted source citations. |
| `tomoe_visual` | `list` by episode, `placement` or `compare` by placement, `sheet` by released design reference. Earlier swatches are identified as historical. Text, RGB swatches and revision metadata are the entire visual input. |
| `tomoe_compare` | Supply `from` and `to` cut references for `summary`, `changes`, or `packet` with verified Burr. Timing deltas are directional. Follow changed block or moved placement references to the relevant page. |
| `tomoe_passage` | Available only with an explicitly granted source subset. Follow the reference from `origin`. An unavailable source leaves the independently approved script readable. |

For example, call status with `{}`, then call episode with `{"operation":"board","reference":"<episode handle>","limit":2}`. Continue with its numeric `nextOffset` and the same episode. Follow a row with `{"operation":"read","reference":"<placement handle>","offset":0,"limit":2}`. A compatible hosted reinitialization on the same child preserves these references. Each response identifies its scope. Switching cuts requires another explicit reference. A changed order, voice, design or timing represents a proposed edit until a new edition is prepared and approved.

Clocks separate scripted, outline and reserved seconds, the target, remaining time and untimed placements. Episode two contains an unwritten and untimed reveal. The current madder and earlier oxide swatches describe intrinsic wool colour. The permitted midnight question asks how wet the hem is. Face framing remains “Keep the face obscured.” A swatch and a silhouette have independent revisions. Neither the loan nor dusk inherits the midnight design release.

A packet counts its complete rendered content, including inline references and comparison qualifications, in the local Burr Llama 3.1 vocabulary. The ceiling is 2,000 packet tokens. Whole omitted records and blocks are counted. If the mandatory qualifications exceed the budget, the packet is empty. Transport framing, tool discovery, user messages and the assistant’s answer add their own traffic.

## Preview a future selection

Start with the immutable 012 edition, its existing 011 workspace, and a private local selection file. The operator explicitly names the project, universe, pinned snapshot and edition, each cut/episode/placement and scene revision, the safe title, heading and purpose, beat IDs, and a map of block IDs to their exact 012 wording-review hashes. Optional `sourceBeats`, `decisions` and `threads` grant particular origins and story logic. A placement can opt into its bound `visualScene`. The local preview uses the current 011 release at that placement. Historical designs in the invented comparison come from the separately preserved earlier release.

```json
{
  "projectDirectory": "../independent-screenplay-project",
  "label": "Reviewed adaptation",
  "universe": "<approved universe>",
  "snapshot": "<verified archive digest>",
  "edition": "<immutable 012 edition>",
  "placements": [{
    "cut": "A", "episode": "1", "placement": "<placement id>",
    "revision": "<scene revision>", "title": "Landing",
    "heading": "<approved heading>", "purpose": "<approved purpose>",
    "blocks": {"<block id>": "<reviewed hash>"}, "beats": []
  }]
}
```

```sh
candidate=$(python3 -B scripts/creative-studio.py propose "$selection")
open "$candidate/preview.html"
```

Review every permitted field. The preview is offline and lists all projected blocks, visual metadata, source wording and editions. `propose` leaves access disabled. Only the operator runs `python3 -B scripts/creative-studio.py grant "$candidate"` for that exact release. With an empty placement list the preview reports unavailable screenplay and design material and refuses a launch grant. There is no Book Two connection or automatic substitution.

A change to the pinned JAR, approved text, the snapshot, the grant, an applicable release, or its binding can make a call unavailable. Check the local preview and current upstream decisions. Run status for new handles after restarting. The original author, director and two-chapter reader launch separately and retain their own tools and disclosure limits.

## Optional hosted rehearsal for Larry

1. Use a fresh invented studio and a separate, private synthetic tunnel and plugin in the intended personal workspace. Verify the personal account, workspace and exclusive sharing settings. Keep both existing tunnel installations in place.
2. Obtain the scrubbed stdio command with `python3 -B scripts/creative-studio.py synthetic-upstream "$studio"`. In your dedicated synthetic tunnel profile, use that command for the main MCP channel, loopback health, disabled admin UI, and the verified automatic initialization notification. Supply only that route’s own restricted runtime credential through your private credential workflow. For an already configured profile, start the installed client with `tunnel-client run --profile "$studio_profile" --profile-dir "$studio_profiles" --mcp.stdio-send-initialized-notification --admin-ui.enabled=false --open-web-ui=false`.
3. In a fresh personal chat select only **Tomoe Creative Studio — Synthetic**. Check discovery against status. Ask the three episode-break questions, follow both endings, follow the testimony’s source if granted, then ask for the midnight design and an ungranted dusk design. Compare the citations and times with the offline rehearsal.
4. Stop the foreground client, revoke this studio grant and deselect the synthetic plugin. A local protocol replay checks the server lifecycle. Actual hosted acceptance requires these separate invocations through ChatGPT.
