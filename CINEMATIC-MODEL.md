# Cinematic model — From chapter to original anime

The target is a compelling adaptation of Larry's novels. Use 24 minutes as a planning target for an episode. A chapter may supply a single scene or span episodes. Start by testing one 60–90 second sequence with dialogue, movement and a meaningful emotional turn. No generation is requested by this design note.

## Production records

| Record | What the director needs |
| --- | --- |
| Episode | Source beats, dramatic arc, estimated and actual duration, opening and ending allowances, unresolved threads and planned reveals |
| Screenplay scene | Location, time, characters, actions, dialogue, sound, source changes and their rationale |
| Direction | Point of view, emotional objective, blocking, geography, composition, lighting, palette, visual motifs and what stays hidden |
| Visual bible | Approved designs by story period, turnarounds, expressions, clothing, props, environment maps, effects, voice and pronunciation |
| Shot | Duration or frames and frame rate, camera and subject movement, staging, sound cues, reference versions, entry and exit state |
| Take | Parent shot, provider, model version, settings, references, request ID, cost, review, rejection reason and approved frames |

Keep original prose, screenplay revisions and visual decisions linked but independently editable. Track the actual order of story events separately from edit order. A flashback starts from its own state.

## Before rendering

Block the scene on a simple map. Track position, facing, occupied hands, inventories, costume, injuries, lighting and what each observer can see. Propagate explicit changes across adjacent shots. Treat unknowns as questions. An illusion can have a perceived appearance and an underlying spatial arrangement. Preserve correspondences across its reveal.

In the [ferry example](NARRATIVE-MODEL.md), show the passenger in the borrowed cloak only from an allowed angle. A cut back to the keeper at midnight should not restore the cloak. An old portrait remains valid as a colour reference. Check dialogue, captions, voice, reflections and shot metadata for accidental disclosure.

Approve a storyboard, then a timed animatic with temporary sound. Review pacing, screen direction, visual continuity and spoilers while revisions are cheap. Generate a still or clip only for approved shots. Flag dependent shots when an asset changes.

## Tool boundaries and costs

A future Tomoe MCP server exposes local read-only search, scene-state lookup, continuity review and brief preparation. A separate production client can use a provider such as Higgsfield through MCP. Send only approved prompts, reference assets and necessary shot details. Keep private source keys and author notes in a local manifest. A generation request needs explicit scope and a spending limit. Check for a prior result before retrying an uncertain paid call.

Record rejected attempts, generation credits, cash costs, sound, editing time and reused footage. Calculate cost per distinct finished minute from the accepted edit. Separate one-time design work from recurring episode costs. Track rights, provenance and approval of every exported asset.

A public pilot, early access and optional Patreon-style support are possibilities. Test audience demand and actual production cost before committing to a schedule. Never assume a paid audience, fixed provider pricing or a particular hosting policy. No publishing, billing or patron integration is part of the current implementation.
