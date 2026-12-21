# Private two-chapter reader

## Resume an approved reading session

From any checkout of this repository, define the supported reader command in each new Terminal. The two checkout names below refer to the dedicated deployment layout under the main repository’s ignored `workfiles/` directory.

```sh
tomoe_git=$(git rev-parse --path-format=absolute --git-common-dir)
tomoe_root=${tomoe_git%/*}
reader() { python3 -IB "$tomoe_root/workfiles/reader-010d-code/scripts/chapter-reader.py" "$@"; }
```

Run `reader start real` in the foreground. Confirm the existing personal route when prompted. From a second Terminal run `reader ready`. In a fresh personal chat select only the Book Two Reader, call status, then retrieve the first chapter’s closing and the second chapter’s opening in separate passage calls. Check a scoped miss for excluded material. Run `reader verify real` locally with the returned labels, paragraph numbers and excerpts.

Run `reader stop` to end access and retain approval. Run `reader disable` to end access and withdraw real approval and the supported synthetic qualification receipt. An already stopped reader can also be disabled. Previously retrieved chat content can persist at the host.

## Prepare or compare

Open the offline preview on the Mac.

```sh
open "$tomoe_root/workfiles/reader-010d/preview.html"
```

Expand both chapters to inspect the wording, binder ranges, outer cuts and excluded gap. A host can retrieve every selected paragraph through successive calls.

The private preview, read-only restore and matching manifest have already been prepared. To replace the preview, run `reader prepare` and reopen the page. This issues a new edition and invalidates earlier decisions. If the original uploaded files are available, use the following form with their actual paths in reading order.

```sh
reader prepare --originals "/absolute/path/first.md" "/absolute/path/second.md"
open "$tomoe_root/workfiles/reader-010d/preview.html"
```

Supply the two **original** UTF-8 Markdown files in reading order. Keep them at those paths while reviewing or using the edition. A separately decoded file can serve as a comparison control. The matcher first verifies the original comparison count, both anchors and the full signature against the historical manifest. It then searches the archive using the decoded view and compares every selected word in order. Preparation without uploads reproduces the historical manifest-only comparison.

The expandable comparison shows counts before and after decoding, archive counts, full lexical agreement, anchor occurrences and character differences by paragraph. Paragraph boundaries use blank lines in the upload. The page shows the selected archive wording and its exact outer cuts. An unexplained punctuation, character-form or paragraph discrepancy requires review even when the words agree. An explicit empty paragraph between two blank-line separators keeps its position. For a full lexical match, the new edition can include punctuation beyond the outer word only when the complete adjacent archive margin up to the paragraph edge consists of precisely the punctuation in the upload. Use `reader select` only if you have chosen the displayed archive ranges. An ambiguous location or order blocks selection.

The external algorithm `markdown-prose-references-v1` decodes complete decimal, hexadecimal and recognized named references in prose once, then uses the original NFKC, case-folding and word rules. A backslash-escaped ampersand, an unknown name or an invalid numeric reference keeps its spelling. An indented paragraph or one containing inline code retains its reference spelling. Fences, Markdown block quotes, HTML and link constructs can span paragraphs, so documents containing these constructs retain their references for review. The preview flags any recognized references withheld on these grounds. The lexical check retains Markdown punctuation before tokenization. A separate character comparison accounts for paired single-asterisk emphasis and backslash escapes in prose. It preserves the visible punctuation, case and paragraph breaks. Entity output is never parsed a second time as Markdown. The private proposal records transformation positions, original byte fingerprints, the Unicode version, word differences and offsets in the two compared texts. A changed source file or normalization implementation requires a fresh preview and approval.

For a local-only reading, use `reader packet` to save one selected paragraph and its edition citation, then open `workfiles/reader-010d/local-packet.txt` and review it yourself.

## Install the dedicated route

1. In Platform, check the personal Gmail owner and exact organization identifier. In ChatGPT, check the personal Gmail login and exact workspace identifier. Inspect the membership, sharing settings and tunnel associations for exclusive personal use. If this cannot be established, use the local packet workflow.
2. In the personal organization create a **new** dedicated reader tunnel and a separate restricted runtime key with Tunnels **Read + Use**. Save the key in your personal password manager. The original ferry has its own tunnel, plugin and Keychain item. [Platform tunnels](https://platform.openai.com/settings/organization/tunnels) · [Platform API keys](https://platform.openai.com/settings/organization/api-keys)
3. Run the following commands. Bind the new tunnel, organization and workspace. Setup accepts the dedicated key once at a hidden prompt and creates an application-restricted entry in the login Keychain. Start the invented instance in the foreground.

```sh
reader bind
reader setup
reader start synthetic
```

4. In the second Terminal run `reader ready`. This checks the loopback health endpoint for a successful control-plane poll. In personal ChatGPT choose **Plugins → + → Add custom MCP server → Connection → Tunnel**, select the new reader tunnel and its main channel, and name the private plugin **Tomoe — Book Two Reader**. Recheck the owner, workspace and private visibility. Discover the tools and install the plugin only if you see `tomoe_status`, `tomoe_search`, `tomoe_passage` and, with a verified tokenizer, `tomoe_context`.
5. Open a **fresh personal conversation** and explicitly select this plugin. Ask it to call status and follow the first closing and second opening references in two separate passage calls. Request both complete invented boundary sentences, including random values, source labels and local paragraph numbers. Ask it to search for the absent invented word `cobaltzeppelin` and confirm a scoped miss. In the second Terminal enter the citations returned by the hosted tools.

```sh
reader verify synthetic
reader stop
```

## Approve and start the real edition

Reopen the preview. For a disputed edition, run `reader select` if you have chosen the displayed ranges. The following two commands are separate operator decisions. Approval materializes the minimal export. Start also requires the verified invented trial on this binding.

```sh
reader approve
reader start real
```

In the second Terminal run `reader ready`. Open another fresh personal chat and explicitly select **Tomoe — Book Two Reader**. Ask it to call status, follow the first closing and second opening references with separate passage calls, and give a short exact line from each with its label and local paragraph number. Ask what happens in the following chapter and check that it identifies the scope limitation. Verify the returned citations locally.

```sh
reader verify real
```

After verification, ask about the chapter transition. Request one short citation per chapter, distinguish the viewpoint character’s experience from inference, and consider the evidence for one screen adaptation choice.

## Stop or withdraw access

```sh
reader stop
reader disable
```

Stop revokes the live grant and waits for the dedicated launcher to exit. Control-C in the foreground Terminal also stops it. Restarting issues new reference handles. Disable additionally withdraws real approval and the invented-trial receipt. To remove the dedicated export, disable the reader and move only `workfiles/reader-010d/real/edition.json` to the Trash. The archive and local provenance map are separate. To retire the route, disconnect the dedicated plugin, revoke its specific Platform key, and remove its own login-Keychain entry under service `org.tomoe.personal.book-two-reader.v1` matching the new tunnel ID.

## Scope and verification

The matcher checks the snapshot digest, SQLite integrity, foreign keys and absence of journal sidecars. It walks current primary manuscript paragraphs in binder order, separates paragraphs explicitly, checks both 32-word anchors, length, full signature, uniqueness and order, and maps results back to original Unicode offsets. An unreadable item blocks a selection across it. A proposed revision requires unique bounding anchors, a nearby date heading, a small length difference and a fully matched companion in the same manuscript. Local approval binds both selections, original revisions and offsets, order, snapshot, allowed fields, tools and package. Executable and profile changes invalidate the launch binding.

The Java process consumes two ordered paragraph arrays and an edition label. It has no archive fallback. Search uses CODEX-005 ranking, an optional chapter label and bounded numeric offsets. Passage returns one exact part with neighbors confined to the same chapter. Context uses the existing evidence selector and caps the rendered Markdown packet, including citations, at 2,000 verified Burr tokens. It reports the vocabulary, count, truncation policy and omissions. MCP framing and chat instructions fall outside that count. A phrase spanning two parts can require following a neighboring citation. The private mapping, matching data, original IDs, metadata and excluded prose stay outside the reader interface.

The accepted repeated-initialization implementation and tests came from `f16b9d0`. The isolated reader branch started at `ae04800`, which contains it. Native MCP 2026-07-28 support remains a future enhancement. The launcher retains the automatic initialized notification. Compatible reinitialization preserves scoped citations, and restart retires them.

For release testing, use a disposable checkout and the installed token counter. Run this from that checkout. Rebuilding a deployed JAR can change its fingerprint.

```sh
TOMOE_TEST_TOKENIZER="$tomoe_root/workfiles/tokenizers/llama31.json" mvn -o clean verify
```

## Diagnose a hosted synthetic reader (CODEX-010D-B)

The investigated launch used the bound synthetic profile and a Java child pointing at its synthetic lease. The running client had `--mcp.stdio-send-initialized-notification` in its argument list. All 16 binding pins, three installation pins and 20 active lease pins verified. The deployed reader constructs a hosted exchange on the shared stdio transport. The accepted ferry and reader have identical disassembled instructions for `HostedExchange`. The reader enables this mode in its constructor. The operator worktree contains the accepted 010C revision in its ancestry. The inspection and replay found no reason to rebuild or repin the deployed installation.

The local replay initialized for tool discovery, listed four tools, then completed 20 status invocations with repeated initialization and retrieved a search citation in a separate passage call. Strict context also worked. Both the deployed package and the diagnostic package passed through the installed tunnel client's loopback proxy with invented data, dummy credentials and the control-plane address set to loopback. The diagnostic replay observed one Java generation, 24 compatible renewals and 24 completed calls. This establishes that local discovery can leave the child ready and subsequent compatible initialization works. The original supervisor discarded process output. Its four reported hosted errors establish neither the discovery phase of this child nor the rejecting branch.

### Run the instrumented edition

The separate diagnostic binding uses the existing personal reader tunnel and the same dedicated login-Keychain item. Its signed helper accepts only the synthetic operation. It has its own private fixture, lease, PID, health endpoint and trace directory. The original reader's process lock prevents overlapping launches. Preparation is offline and can run while the original synthetic reader is active.

```sh
cd "$tomoe_root/workfiles/reader-010db-code"
python3 -IB scripts/reader-hosted-trial.py prepare
```

1. Press **Control-C** in the foreground Terminal running the original synthetic reader. Wait for it to stop. Leave the ferry running if it is already in use.
2. Start the prepared diagnostic launcher. Confirm the existing personal reader identifiers and enter `start synthetic` at the prompt. If macOS requests access to the dedicated reader Keychain item for the new signed helper, use **Allow** for this run. This trial requires no new key or setup.

   ```sh
   cd "$tomoe_root/workfiles/reader-010db-code"
   python3 -IB scripts/reader-hosted-trial.py start
   ```

3. In a second Terminal, confirm polling and take an initial trace. Refresh discovery for the existing personal Book Two Reader in ChatGPT, then run `trace` again **before** the first explicit tool call. Record whether discovery produced an initialization, initialized notification and listing on a single PID. A cached catalog may produce no traffic.

   ```sh
   cd "$tomoe_root/workfiles/reader-010db-code"
   python3 -IB scripts/reader-hosted-trial.py ready
   python3 -IB scripts/reader-hosted-trial.py trace
   ```

4. Select only the Book Two Reader in the hosted conversation. Request status twice, search for `copper clock`, retrieve a returned reference in a separate passage call, then request context and a final status. Also retrieve the first chapter's closing sentence and the second chapter's opening sentence in separate passage calls. Run the receipt-producing verifier below. Enter both hosted citations and their complete randomized sentences.

   ```sh
   python3 -IB scripts/reader-hosted-trial.py trace
   python3 -IB scripts/reader-verify-synthetic.py
   ```

Share the sanitized trace and the order of the hosted successes or failures. The columns give Java PID, milliseconds since child start, event sequence and event details. Phase 0 is new, 1 awaits the initialized notification and 2 is ready. `DISPATCHED` marks a call accepted by the transport. `TOOL_COMPLETED` marks a successful tool response. An incompatible initialization identifies the changed offer categories. A failed scope check has its own reason. Other thrown validations identify a line in the pinned transport or offer validator. IDs, metadata values, arguments, citations, paths, exception messages and wording are excluded. A reported failure without a matching Java request requires investigation upstream. Polling alone cannot locate it.

### Return to the installed reader

Press **Control-C** in the diagnostic launch Terminal and wait for shutdown. Restart the original synthetic installation.

```sh
cd "$tomoe_root/workfiles/reader-010d-code"
python3 -IB scripts/chapter-reader.py start synthetic
```

In another Terminal, from that same directory, run `python3 -IB scripts/chapter-reader.py ready`. Each Java restart requires fresh citation handles. The original reader approval workflow and the ferry launcher remain independent.

### Hosted acceptance and independent verification

The following hosted observations were reported by the operator using the dedicated personal ChatGPT plugin. Automated qualification used disposable invented material, packaged Java clients and a loopback tunnel proxy.

| Hosted check | Operator observation |
| --- | --- |
| Diagnostic synthetic | Twelve calls across two turns on one Java child. Modern discovery fell back to 2025-11-25 initialization. Eleven compatible reinitializations, eleven successful operations, one expected third-chapter refusal and zero incomplete requests. Search, passage and budgeted context worked. Both randomized boundary citations were independently verified and the diagnostic receipt was recorded. |
| Supported synthetic | Both boundary passages from the supported installation’s own randomized edition were retrieved in hosted calls and verified locally. It recorded its own supported receipt. |
| Supported real | The operator approved two chapters after reviewing the corrected preview. Separate hosted passage calls returned the first chapter’s closing and second chapter’s opening. Both citations verified locally. An excluded-material search returned zero matches. The approved scope comprised 97 and 155 archive paragraphs, 252 total. The accepted 010D-A comparison established lexical agreement for those selections. |
| Access withdrawal | After `reader stop`, a hosted status attempt timed out and returned no status, metadata or prose. This was a successful observed withdrawal check. A single timeout leaves its underlying network mechanism and behavior on other clients untested. |

The original four hosted invocation errors (`-32600`) remain unexplained. The supported reader already included 010C compatible reinitialization. These successful exercises qualify the two explicitly approved chapters on the tested route.

The supported deployment remains pinned to the accepted 010D-A installation. The integrated source adds a separate synthetic diagnostic launcher, opt-in fixed-category tracing and an installation-aware verifier. Ordinary reading has tracing off. A future replacement package or binding requires fresh integrity pins, preview and approval checks, supported synthetic hosted qualification and real boundary verification before recording qualification for that deployment. Publishing source does not deploy or start a reader.

The separate local verification failure was reproduced. The supported command `chapter-reader.py verify synthetic` always checks the original installation. Its readiness check attempted to open the original `route/health.url`, which was absent while only the diagnostic launcher held a lease. It exited before asking for either citation. The diagnostic launcher had its own health file, lease, pinned binding and independently randomized edition. Its original `reader-hosted-trial.py verify` command compares the two passages without writing a receipt.

`reader-verify-synthetic.py` selects the sole active synthetic installation, prints its name and calls the existing receipt-producing verifier there. This checks readiness, pins, both edition-specific citations, operator confirmation and lease continuity. A diagnostic receipt belongs under `reader-010db-trial/route/`. Real startup consumes the supported receipt from `reader-010d/route/`, validating its binding and synthetic edition digests. The two bindings and both randomized boundary sentences differ. Each installation needs its own hosted evidence.

### Operator handoff to the supported real reader

1. With the diagnostic reader still running, verify its two hosted passages in a second Terminal.

   ```sh
   cd "$tomoe_root/workfiles/reader-010db-code"
   python3 -IB scripts/reader-verify-synthetic.py
   ```

   Enter the returned source label, local paragraph number and **complete** invented sentence, first for chapter 1’s closing, then for chapter 2’s opening. Confirm the separate hosted calls and scoped miss. Wait for `Recorded the diagnostic synthetic receipt.`

2. When ready to switch, press **Control-C** in the diagnostic foreground Terminal. Initialize `tomoe_root` and the supported reader function in **both** Terminals as described under “Resume an approved reading session”.


3. In the foreground Terminal run `reader start synthetic`. In the verifier Terminal run `reader ready`. In a **fresh personal ChatGPT conversation** select only the dedicated Book Two Reader. Call status, retrieve the first closing and second opening references in separate passage calls, and search for the excluded word `cobaltzeppelin`. Confirm the scoped miss. Run `reader verify synthetic` in the verifier Terminal using these **fresh** labels, paragraph numbers and complete sentences. After it exits successfully, run `reader stop`. If the supported hosted calls fail, keep the manuscript offline and investigate the supported route.

4. Review the supported edition, order, outer boundaries and tool scope locally.

   ```sh
   open "$tomoe_root/workfiles/reader-010d/preview.html"
   ```

   The accepted 010D-A proposal is already prepared and verified against the originals. Re-running `prepare` would replace that edition. For this verified proposal, the next action is approval.

5. In the verifier Terminal run `reader approve` and enter the edition-specific confirmation only after reviewing the preview. This single command materializes the restricted two-chapter dataset and records approval bound to its digest, the proposal and installation.

6. In the foreground Terminal run `reader start real` and confirm the personal tunnel identifiers. In the verifier Terminal run `reader ready`.

7. In another fresh personal conversation select only the dedicated Book Two Reader. Call status, follow chapter 1’s closing and chapter 2’s opening references in separate passage calls, and request each source label, local paragraph number and exact excerpt. Confirm a scoped miss for excluded material. In the verifier Terminal run `reader verify real` and enter the two returned citations. The verifier writes the real-edition receipt after confirmation.

8. Use `reader stop` to end access while retaining approval. Use `reader disable` to stop access and withdraw real approval and the supported synthetic trial receipt.
