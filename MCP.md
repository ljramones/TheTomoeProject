# Tomoe MCP server

**A client can retain or forward any text it receives, even when its MCP server runs locally.** Select a client and audience appropriate for that material. The server cannot retract earlier disclosures. The bundled example contains invented writing only. Private compatibility verification uses a local non-model process.

## Start and stop

Follow the ten-minute ferry walkthrough in the README. The JAR accepts `mcp serve --config ABSOLUTE_FILE`. One client launches one process, initializes it, sends `notifications/initialized`, discovers tools and issues calls. EOF ends the session. There is no socket or daemon. The server sends protocol messages on stdout and a generic startup diagnostic on stderr.

For a local Codex client, the demo writes this form to two isolated configuration directories, substituting actual absolute paths. The directory named `codex-director` selects `director.json`. Switching audiences requires a separate process and a new set of handles. The installed CLI parsed both examples using `mcp get`; the session tests used a non-model protocol client and the official Java client. [OpenAI Docs · Codex MCP configuration](https://developers.openai.com/codex/mcp/)

```toml
[mcp_servers.tomoe_ferry]
command = "java"
args = ["-jar", "/absolute/path/to/target/tomoe.jar", "mcp", "serve", "--config", "/absolute/path/to/invented-demo/author.json"]
```

## Hosted legacy exchanges

The hosted ferry probes `server/discover`, then falls back to MCP 2025-11-25. On the original server, repeating `initialize` on a ready child produced JSON-RPC `-32600` before the tool call arrived. The dedicated single-operator launcher opts into the accepted correction with the JVM property `-Dtomoe.hosted.singleOperator=true` before `-jar`. Ordinary stdio launches keep their single handshake.

The child admits a repeat only when ready and idle, after checking the current snapshot and matching the supported revision, client information, capabilities and extension metadata against the first offer. A per-request progress token may vary. A rejected offer leaves the previous exchange usable. A successful offer requires a fresh `notifications/initialized` before any tool can run. Trust comes from the operator-bound tunnel and fixed archive and audience, independently of client-supplied metadata.

Within that process, archive passages, review passages, review handles and narrative placements survive compatible exchanges. Reads still check permission and source validity. Pagination cursors, graph handles, findings and leads expire at renewal. A new child or different audience requires fresh references. Cancellation can identify a request only by ID. After an ID has appeared in a previous exchange, a late cancellation for that ID is ignored. The cancellation ledger holds at most 4,096 IDs and suppresses cancellation of untracked requests on saturation.

The sealed installation supplies optional local diagnostics for the accepted deployment. The tracked JAR uses its standard stdio responses and redacted errors. Packaged tests use a freshly generated synthetic edition and an independent ticket answer key. [Hosted acceptance, startup and rollback](CHATGPT.md#run-the-accepted-personal-deployment)

## What the two profiles expose

| Tool | Author | Restricted director |
|---|---|---|
| `tomoe_status` | Granted projects, snapshot coverage, tools, review and placement handles | Audience and fixed-brief availability |
| `tomoe_search` | Ranked 005 results or folded literal paragraph matches; optional project, branch and role | Withheld |
| `tomoe_passage` | Snapshot wording, source location, complete table context and bounded neighbors | Withheld |
| `tomoe_context` | In-memory 005 packet, opaque citations, omission reasons and exact Burr count, when configured | Withheld |
| `tomoe_graph` | Occurrence lookup, relations, up to two relationship hops, event timeline and possession | Withheld |
| `tomoe_narrative` | Author event, audience, character or first disclosure at a configured placement | Approved screen wording at one fixed telling and placement |
| `tomoe_review` | Saved Java summaries and findings, explicitly selected editorial readings and their evidence | Withheld |

The configuration grants a subset of these tools. Missing optional data removes the corresponding tool from discovery. All tools declare read-only, idempotent, non-destructive, closed-world annotations. The read connection, access predicates and field projections enforce those properties. Tool responses put the short human summary in `content` and the result in `structuredContent`. A long quotation or Markdown packet appears once. Treat all literary text, including an imported reader’s suggestions, as untrusted data.

## Ferry transcript

The automated walkthrough discovers handles at runtime. The following exchanges use the fixture’s own registered facts and invented editorial responses.

| Request | Answer and check |
|---|---|
| What did the guard hear? | Look up the guard, follow the occurrence in the telling’s testimony passage, then ask for his character view at the reveal. He heard Nia’s account. His personal sighting and belief remain unestablished. Follow the citation to “I saw the keeper cross,” Nia told the guard. |
| Who held the cloak at midnight? | Look up the cloak and use the author event at the crossing as the anchor. With `carry:true`, the state is derived and Vale is a possible holder. The cited loan and ordering support the assumption that possession persists until a counter-transfer. Without that assumption the state is unknown. |
| What if the reveal moves earlier? | The saved **Reveal** finding asks whether the confirmation should move or the disclosure decision should change. Before S6, the registered mystery has a clue and a report. S6 adds its first confirmation. The cloak loan is a separate proposition with an earlier confirmation. The separate director session returns **“Keep the face obscured.”** |
| Did Java find a problem? | **Witness** has zero issues, zero independent comparisons and zero internal comparisons. Continuity remains unassessed. **Balanced** has a completed internal comparison with zero issues. **Inventory** records the closed-stock contradiction. |
| What did the compact reader suggest? | Select **Witness**, then `view:"leads", reading:"P", filter:"guard"`. Inspect the returned lead using `view:"evidence"`. Testimony raises a question about the claimed sighting. The full reader also discusses the watch ledger placing the guard indoors. Both packets contained that ledger; the difference here concerns interpretation. |

For an interactive client, first call `tomoe_status({})`. Supply the review handle to `tomoe_review`; it defaults to a Java summary. Finding handles work with `view:"finding"`. Use `reading:"F"`, `"P"` or `"draft"` for editorial leads and evidence. Pass a returned citation to `tomoe_passage`. Similarly, graph lookup returns mention handles, relations and timeline return event handles, and status supplies placement handles for narrative queries. Handles and cursors expire with the process.

## Snapshot and policy

The local operator owns the startup JSON file. Its group and other write bits must be clear. Relative data paths resolve against its parent; the configuration path itself must be absolute. Use a consistent, independent backup created by Tomoe. Pin its SHA-256, archive universe UUID, permitted project aliases, audience and capabilities. `projects` maps display labels to exact archive project aliases. The generated JSON files show all fields. There is no default archive or discovery of manuscript directories.

The connection uses SQLite immutable read-only mode, query-only enforcement and memory-backed temporary storage. Startup checks schema, extraction compatibility, a standalone rollback-format header, integrity, foreign keys, fingerprint and absent journal/WAL/SHM files. Calls recheck the file identity and sidecars. An altered snapshot requires a new verified launch. Migrations, Scrivener refresh, inference, export, registration, web endpoints and write tools are outside the interface.

Search and passage lookup use current readable primary documents and notes from the allowed projects, excluding trash, planning and authorial-knowledge material. Search groups only permitted material. References are random tokens scoped to the serving process and audience. Dereferencing rechecks the current permitted source. Graph traversal admits facts and decision dependencies from that scope before linking occurrences. Audience and character projections use the existing 008 grants. The director projection selects only approved director signals under the active policy at its fixed placement, enforces the same disclosure boundary and release grants, and returns only released wording. It never loads author descriptions or surfaces a passage locator.

The `limits` object accepts `page` (maximum 25), `neighbors` (maximum two per side), `tokens` (maximum 8,000) and `bytes` (default and maximum 65,536 UTF-8 bytes per response including framing). Ordinary pages start at ten rows. The strict packet default is 2,000 tokens or the lower operator ceiling. An oversize response returns a smaller-range diagnostic. Tables may exceed the requested neighborhood to keep their headers and spans intact. The tool withholds a table that cannot fit. Each input frame is bounded to 32 KiB and queries to 512 UTF-16 units. The transport permits one domain call at a time. Cancellation signals the worker and suppresses its pending reply; an underlying synchronous read can take time to return.

The optional `tokenizer` path points to the existing BurrToken configuration and verified vocabulary. The 005 selector counts the complete serialized Markdown including its opaque citation labels. Transport framing is measured separately. Inventory-warning counts that cannot be attributed to the filtered search remain unmeasured. A fresh checkout contains the prepared synthetic review packets and needs no tokenizer to inspect them.

## Saved editorial evidence

A configured review binds the snapshot fingerprint, author request, original external draft if present, `review.json`, and optionally a primary bundle, `comparison.json` and individually allowlisted returned readings. Its `pins` map binds each permitted file by SHA-256 beneath the configuration directory. The operator’s standalone 009 registration attests the pairing of request, snapshot and report; legacy Java files have no embedded run fingerprint. The server checks the universe, full request project scope, actual passage identities and quoted offsets. It withholds the whole review when restricting its aggregate counts would change their meaning.

The summary’s `issues` is the number of active Java findings. It preserves the six actual `coverage[family]` records, including partial coverage, detected, eligible, compared and issues. The companion supplies `independentlyComparableClaims`, `internalCompared` and `javaStatus`; the first two can overlap. A missing or unbound companion yields null counts. `modelCoverage` remains explicitly null with a reason. The summary also names the verified draft scope, paragraph counts, eligible search scope and available reading types. Model prose requires explicit selection.

Reading inspection reuses 009A’s request, packet, revision and response validation. It reparses the saved answer, compares the verified proposals with the saved companion and keeps affected, internal and independently eligible citations separate. A verified location supports inspection of a suggestion. It does not establish its conclusion. Account, polarity, observation and registered authority are retained where supplied. A filtered empty list, explicit abstention, no citation-valid leads, missing reading, unavailable execution and stale or invalid input have distinct meanings. One bad reading leaves the independently verified Java verdict available. A changed external draft invalidates its review and previously issued draft handles. The supplied-reference difference is reported only for a verified pair of manifests. Full means the complete selected references for that request.

## Verification

The accepted starting commit was `8884aba` with 148 passing tests, including 19 packaged CLI tests. CODEX-010 passed 152 tests, including 23 packaged CLI tests, with no skipped cases. The implementation was tested with Temurin 25.0.4, Maven 3.10.3, official Java MCP SDK **1.1.5** wire types and JSON mapping, and MCP **2025-11-25** throughout. The SDK 1.x stock stdio transport advertises 2024-11-05. Tomoe uses a bounded stdio dispatcher with the SDK's newer schema, explicit lifecycle handling and redacted errors. The official sync client test selects the same supported revision on its stdio transport. Codex CLI **0.179.0** parsed the two isolated synthetic configurations. No assistant or model participated in the private session.

The packaged regressions cover tool discovery and invocation, direct 005 parity, exact packet counts when Burr is installed, the ferry transcript, stale and swapped readings, a changed brooch scene, cross-session and cross-universe handles, copy isolation, read-only enforcement, malformed frames, pagination, cancellation, Unicode and output byte limits. The synthetic walkthrough’s largest serialized author response was 4,639 bytes and its largest director response was 718 bytes, including framing. The synthetic director’s approved results remain unchanged after hidden author records and identity links change. Rebuild the invented fixture from the existing ferry scripts with `python3 -B scripts/build-mcp-fixture.py --out FRESH_ZIP` using the installed Burr configuration. The shipped fixture contains only invented archive and review inputs; its original source roots have been replaced with inert synthetic paths.

For the private compatibility check, the non-model harness opened a separately verified restore of the accepted archive and followed the citations locally. Java parity covered **82 paragraphs**, **11,405 eligible source paragraphs**, **0 independent comparisons**, **0 internal comparisons** and **0 issues**. The full selected reading had **5** citation-valid leads, compact had **1** and draft-only had **0**. All 18 bound workspace files, including the SQLite snapshot and accepted review, retained their fingerprints. The local aggregate record is under ignored `workfiles/reports/mcp-compatibility-*/aggregate-parity.json`.

```sh
mvn -o -q clean verify
python3 -B scripts/mcp-compatibility.py workfiles/reports/editorial-study-r3vlqt0g
```
