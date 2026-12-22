# The ferry production desk

From the worktree root, open the prepared rehearsal with the command below. It starts a loopback-only viewer. Stop it with Ctrl-C. The viewer opens on the recognition frame with the board and returned take side by side.

```sh
python3 -B scripts/production-demo.py open
```

**Cutting two seconds adds zero generation credits to this edit.** The long and short departures start at edit frame 1080. Both use the same ferry motion and shore camera. Only five of the first 120 pictures match exactly. The hand reaches a different exit pose and the mixed audio tails differ. Select **Loop the two endings** to audition them at matched RMS levels. Only the comparison marks B’s extra 48 frames. The still-hold option freezes the last short picture while the seven-second sound continues. The five- and seven-second provider prices and compatible handles are unknown. Dropping frames from a paid job leaves its charge posted.

| Cut | Combined screening | Departure, half-open frames | Break | Episode one unallocated | Additional local generation |
|---|---:|---|---:|---:|---:|
| A | 82 s | [1080, 1152) | 1:05 | 9:10 | 0 |
| B | 86 s | [1080, 1248) | 0:52 | 9:23 | 0 |
| B-short | 84 s | [1080, 1200) | 0:50 | 9:25 | 0 |

The three-second qualification companion opens an unmarked A-03 viewing and tests both joins against this existing rehearsal. [Ferry motion review](FERRY-MOTION.md)

## Screen a take

Use Space to play or pause and the arrow keys to step. **Seek red fold** opens frame 768, 72 frames into A-03. The fold first reads at frame 719, shot-local frame 23. **Seek finding** locates the first of four frames with face exposure or the twelve-frame return to an earlier pose. **Loop retained joins** includes the handles. Painted Film and Dark Seinen use the same 014 poses, time range and soundtrack. Check every sensitive frame, visible reflections, occlusion, travel, eyeline, cloak, contacts, sound and final pose. Recognition by a human viewer remains unmeasured.

The three eight-second movies are authored proxies. Each is an H.264 enlargement of the fixture renderer to a 1920 × 1080 return contract. Only these known renders carry ground-truth checks. A new file with a valid media contract enters pending review. Invalid bytes, tracks, timestamps or revisions enter quarantine. The original bytes and distinct receipt are kept by digest under `imports/`.

The usable take supplies edit frames [708, 852), with 12 leading and 36 trailing handle frames. Open **Play derived A** and **Play restored A**. The verification compares 48 kHz stereo PCM, captions, adjacent shots and the episode cut. The restored movie is byte-identical to 014. The other cuts retain their original independent movies and record permitted reuse of the same interval. The 45 placements come from the 17 setups in `animatic/planning-015.v1`. Open **Budget → Placements** for the frame range, category, sharing group and reason for each placement. Ten provisional placements per cut keep the full-production total open.

## Inspect the art and package

**Art & direction** shows the invented Cast, Location and Prop sheets. **Shot package** shows the first and last frames, editable wording, ordered references and precise file manifest. Start with the film drawing style and no palette. Compare Mystery without changing the drawing, then Realistic Seinen without a palette. Varying light within the same drawing style is the lower-variable test. Provider styles are proposals. Local 013 measurements apply to its own pictures.

A package contains a short prompt, settings and only the released PNGs its route requires. The matched-boundary strategy uses an opening and optional closing. The new-angle strategy uses 1–10 ordered images with separately reviewed instructions and produces 16:9. Check its first frames for sheet remnants. Text-only has no picture input. Start/end images set targets for the shot. Check the intermediate frames independently. Saved Element IDs have no video-input role here.

Sheets default to 2K at 16:9, with 1K and 4K alternatives and up to five approved references. Unknown appearance attributes stay open. Each sheet and composite has its own revision. A swatch change flags dependent keyframes, packages and takes, retaining prior costs. The one-second A-03 restricted still, provisional drawings, boards and full movies have no external-processing grant. The outgoing material uses separate invented fixture permissions. Only the files in the displayed package belong in a future transmission review.

The Anime Studio proposal models whole 3–45 second requests, one to four outputs, 480p draft or 1080p, 8/12/16/24 drawings per second, English/Japanese speech and sound on/off. Edit timing stays at 24 fps. Fixed multi-shot ranges require auto tempo. Open timing permits slow, steady, fast, rapid or a coherent single take. The direction choices are auto, fight, thriller, family and romance. Numeric camera transforms, exact paths and masks are local checks. A draft finalization accepts only its draft job ID and needs its own quote. Treat Anime Studio’s reported internal Kling 4.5 and the separately billed direct Kling models as distinct routes.

A private, dated catalogue can be loaded with `private-mapping --input FILE`. The file has a `catalogue` with `version` and `builtins`, and a matching `mapping` with `version` and `rows` of `local` and `provider`. Leave unresolved IDs null. Choose `package --style-local Snn --approve-simulated-wording` to project an available built-in onto an Anime Studio package. The private correspondence, fit notes and local names stay in the rehearsal workspace. Personal catalogue entries are artwork-only. The tracked two-look study contains the two public controls it uses.

## Run a rehearsal

Use the existing Java 25 and Maven dependencies, FFmpeg/ffprobe, and an installed Python 3 with Pillow and NumPy. The entry point can select a compatible installed Python. Preparation creates a distinct mode-0700 workspace under ignored `workfiles/` and updates the `current` link only after success. Previous rehearsals remain available. All funding and approvals in the journal are simulated.

```sh
mvn -o -q -DskipTests package
python3 -B scripts/production-demo.py prepare
python3 -B scripts/production-demo.py rates
python3 -B scripts/production-demo.py audit
python3 -B scripts/production-demo.py open
```

To reuse a freshly prepared 014 export from this worktree, add `--board workfiles/storyboards/current` to `prepare`. Add `--operator-snapshot workfiles/operator/historical.json` only when privately supplied. Historical observations are displayed separately from the simulated balance, available funding and authorizations. The static alternative is `workfiles/production-015/current/desk/index.html`. A file viewer can save editorial choices in browser storage. Use the loopback viewer for durable journal writes and edited packages.

## Manual website and plugin exchange

Within `current/manual-website/`, read `READ-ME.txt` and `expected.json` locally. Inspect `outgoing/` for the actual transfer boundary. A copy of the folder is an inspection snapshot. Recheck the active release with `package --template manual` before any later use. Select edited wording in the desk, review it for this specific destination, then build a new simulated package. Explicitly released local text can also be supplied with `package --template manual --input FILE --approve-simulated-wording`.

The following optional exercises write invented events to the selected rehearsal. `qualify` runs them in a disposable copy. The manual path operates independently of the fake CLI. The posted debit and the media receipt have different meanings.

```sh
desk=workfiles/production-015/current
python3 -B scripts/production-demo.py package --template manual
python3 -B scripts/production-demo.py import-quote --input "$desk/handoff-examples/quote.json"
python3 -B scripts/production-demo.py manual-intent --job operator-review-1 --price 18 --ceiling 18 --period-ceiling 78
python3 -B scripts/production-demo.py receipt --input "$desk/handoff-examples/receipt.json"
python3 -B scripts/production-demo.py import-media --media "$desk/desk/media/usable.mp4" --input "$desk/handoff-examples/media.json"
python3 -B scripts/production-demo.py export
```

`desk/request.json` is a portable settings-only request with a local label and empty quote/receipt fields. The plug-in can be handled manually in a separately authorized session. Import the operator’s observed route, effective owner/workspace, settings fingerprint, billing unit, paid or entitlement mode, time, expiry and price. A missing price remains unknown. Use the same local shot label on all channels. The local reservation refuses a competing claim for the same revision. A reference-bearing estimate itself may transmit an image and needs its own release.

For a separately observed plugin, direct-Kling or prepaid-API transaction, use `receipt` with the imported `quoteId`, matching `requestLabel`, `route`, `unit`, `observed` Unix time, evidence, job, provider job, current shot revision and posted debit. Use the same route and job on `import-media`. The journal records the observation as outside use and deduplicates the provider receipt. It cannot launch another submission. Direct Kling units and API cash have separate ledgers. Their funding, prices and controls require independent evidence.

## Budget and reconciliation

The desk separates one quote, one attempted submission, the actual debit and a take review. Two rejected eight-second attempts and one usable attempt cost 60 simulated credits together. Twenty-four seconds were delivered, 16 discarded, six distinct seconds retained and 18 seconds assigned across three edits. First-pass acceptance is 0/1. The cost is 10 credits per unique second, or 15 if only four survive anywhere. Reusing the six seconds across cuts adds zero.

In the stated eight-second planning scenario, existing cleared art adds zero. One new 2K sheet per model adds exactly 5.25. A valid zero video estimate gives conditional totals of 0 or 5.25. A 20-credit paid video gives 20 or 25.25, and three paid attempts with the new sheets total 65.25. A new local boundary composite has a separate zero-provider-cost line. Log labour or an externally purchased keyframe separately. Expired or unverifiable coverage leaves the video unpriced. No-media figures cannot price a reference-bearing request.

With the fictional 1,200 available and 240 protected, 960 covers 48 attempts at 20 each. Three attempts per success buys 16 shots or 96 unique seconds at six per shot. Change aggregate and per-shot assumptions in **Budget**. The pilot and episode forecasts separate new motion, reuse, holds, titles, local work and unplanned seconds. The plugin, CLI and website price comparison uses an explicitly fictional, equivalent settings-only observation. Seedance Flash and Seedance 2.6 offer separate motion studies. Their different controls and unknown reference-bearing prices leave artistic equivalence open.

`journal.sqlite` is the append-only source. `desk/journal.csv` is its simulated export. `account-event --input FILE` accepts a simulated, dated, evidenced event with a unique ID. Supported entries include balances with validity windows, allowances, top-ups, allocation, outside use, signed adjustments, refunds linked to a job, costs by category, currency and shot, subscription expense, operator minutes and waiting minutes. An account snapshot includes previously posted debits. Subscription cash is separate from an optional fee allocation. Exchange conversion requires a dated rate. An absent rate leaves separate currencies. A human’s time has no implied monetary value. A simulated event of kind `valuation` can set `fx` to `{"date":"2026-01-01","USD_CAD":"1.30"}` and `allocatedFee` to `{"currency":"USD","amount":"2"}`. Both fields are optional. The allocation is displayed independently of cash outlay.

The simulated journal reserves under a database transaction, then rechecks balance, quote, scope, current bytes and expiry before persisting intent. A crash, ambiguous acknowledgment or changed price requires reconciliation. Use `reconcile --input FILE` with the original period, attempt and dated evidence of resolution. Use a matched receipt for an actual debit. A canceled or rejected take alone cannot create a refund. Strict zero mode needs positive current entitlement, exact matching settings, a zero quote, a zero ceiling and a provider-enforceable cap. Shared-use counters and expiry remain independent of credits. There is no live transport configured.

## Official CLI contract and verification

On 21 December 2026 the public CLI command reference and model table documented `kling3_0`, `model get`, `generate cost`, `generate create`, `generate get` and JSON output. The official workflow also describes account status. The CLI can handle local file paths by uploading them. The adapter limits its executable to the bundled local double, uses bounded JSON output, argument arrays and a digest-checked local delivery spool. Cost and create bind the same model, prompt, files, duration, mode, sound and aspect. No-media planning and file-bearing cost checks have distinct disclosure scopes. [Pinned command reference](https://github.com/higgsfield-ai/cli/blob/fd21e7cb550b5835cc00c6b4abfea0c02fe77ff2/README.md) · [Pinned model schema](https://github.com/higgsfield-ai/cli/blob/fd21e7cb550b5835cc00c6b4abfea0c02fe77ff2/MODELS.md) · [Official CLI workflow](https://higgsfield.ai/blog/higgsfield-cli)

Kling v3.0 standard was selected for explicit start and optional end images, a short silent shot and an inspectable exit target. Its CLI flags include integer duration, std/pro/4k mode, aspect and sound. The documented model table supplies no explicit 1080p or seed switch. The fixture’s JSON envelope, job lifecycle, effective workspace, exact price, actual debit, enforceable zero cap, generated resolution, upload and remote delivery remain live-unverified. The API has its own model namespace, billing and retention. Its schema and prices cannot fill gaps in the CLI. [Personal subscription access through MCP](https://higgsfield.ai/creator-hub/help-center/integrations/what-is-higgsfield-mcp) · [Subscription versus API examples](https://higgsfield.ai/blog/ai-video-api-pricing-vs-subscriptions) · [API billing and retention](https://docs.higgsfield.ai/docs/concepts/billing-and-retention) · [Separate API schema](https://open.higgsfield.ai/models/kling-video/v3.0/std/image-to-video/api-reference)

Run the following in the isolated worktree. The original 014 base had 134 unit checks and 32 permitted packaged checks. The Book Two personal-reader check is deliberately excluded from this commission. The new packaged check also runs the Python component regressions. The qualification commands exercise the actual movies, both browser sizes, file download, localhost writes and independent audio/charge reconstruction.

```sh
export TOMOE_TEST_TOKENIZER="$PWD/../tokenizers/llama31.json"
mvn -o -q clean package
mvn -o -q '-Dtest=*IT,!McpCliIT#twoChapterReaderScopesEveryResultAndRetiresReferences' surefire:test
python3 -B scripts/storyboard-demo.py verify
python3 -B scripts/production-demo.py test
python3 -B scripts/production-demo.py audit
python3 -B scripts/production-demo.py qualify
node scripts/production-browser.cjs workfiles/production-015/current
```

## Deferred CODEX-017 proposal

The CODEX-017 proposal would test one three-second shore-side recognition, A edit frames [708, 780), shot-local [12, 84). Independently prepare and approve the opening at 708 and the last picture at 779 plus a short direction to reveal the muted red fold, keep the hood closed and preserve travel and light. Propose one Anime Studio 480p draft, 16:9, film drawing, no palette, 24 drawings/sec, sound off, no finalization. The exact three-second, two-image price is unknown. Larry can check his personal owner, effective private workspace, balance and entitlement in the chosen channel, then separately authorize the minimum quote disclosure and inspect the exact price, adjustments and expiry before choosing a ceiling. The batch size is one. Stop before transfer or generation on uncertain rights, workspace, controls, ceiling or price. Screen every frame for a concealed face, correct motion and clear fold by local frame 60 of the proposed take, and audition the joins against 014 before considering another job.
