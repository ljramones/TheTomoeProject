# Interactive assistant integration

The accepted CODEX-010C personal deployment and hosted results are in the [ferry runbook](CHATGPT.md#run-the-accepted-personal-deployment). The setup investigation and evidence below describe the earlier CODEX-010A milestone.

## Foreground tunnel after authorization

This Mac reported Darwin arm64, macOS 27.0.1. Codex CLI 0.179.0 was installed. The official `tunnel-client` was absent from PATH. The public setup guide points to the download in Platform tunnel settings or the official latest release. It does not specify a macOS arm64 asset or its filename. Native tunnel-client execution, local help, profile parsing and account access remain unverified. Select the macOS arm64 or universal build **if offered** and verify it locally with `file "$(command -v tunnel-client)"`, `tunnel-client --version` and `tunnel-client help quickstart`. If no compatible build or stdio sample is offered, stop at the offline demonstration and report the missing asset or option. [Official tunnel setup and download](https://developers.openai.com/api/docs/guides/secure-mcp-tunnels)

The following is the **later, account-connected** recipe. Use the new dedicated personal tunnel ID from Platform. Associate the personal organization and ChatGPT workspace. Grant its runtime credential Tunnels Read + Use only. Store the restricted runtime key in a local secret manager. On macOS, one option is a generic password added interactively in **Keychain Access** with service name `Tomoe Author Demo Tunnel`. The official client consumes `CONTROL_PLANE_API_KEY`. This shell function reads it into the client environment for that invocation. Keep shell tracing off. Never paste the key into chat, the profile, a command argument or screenshots.

```sh
tomoe_tunnel() (
  set +x
  CONTROL_PLANE_API_KEY=$(/usr/bin/security find-generic-password -s 'Tomoe Author Demo Tunnel' -w) || exit 1
  export CONTROL_PLANE_API_KEY
  exec tunnel-client "$@"
)
read -r 'tunnel_id?Dedicated personal author tunnel ID: '
upstream=$(python3 -B scripts/assistant-demo.py upstream "$demo" author)
tomoe_tunnel init --sample sample_mcp_stdio_local --profile tomoe-author-demo \
  --tunnel-id "$tunnel_id" --mcp-command "$upstream"
tomoe_tunnel doctor --profile tomoe-author-demo --explain
tomoe_tunnel run --profile tomoe-author-demo
```

The prompts assume zsh. The generated `author-stdio.json` records the exact executable and argument array. The stdio sample takes their quoted form through `--mcp-command`. The local test executes that vector, including paths with spaces, and obtains Tomoe’s discovery and a citation. Compare the tunnel profile’s effective upstream with that file. It should start `/usr/bin/env -i`, the pinned absolute Python interpreter and local launcher, ending in the author binding path and digest. Stop if the stock sample remains, the argument boundaries differ, or the profile identifies another edition. Check the client's loopback admin UI at `/ui` for healthy, ready and polling, then check **actual Tomoe tools** in ChatGPT. Transport health alone cannot verify a conversation. For the director, use the generated `director` upstream, another tunnel ID, keychain entry, credential and profile named `tomoe-director-demo`. Control-C stops the foreground client. [OpenAI tunnel diagnostics](https://developers.openai.com/api/docs/guides/secure-mcp-tunnels)

## What was exercised

| Stage | Status | Evidence |
|---|---|---|
| Java and packaged server | Verified | Started from 01c8b1a, 152 tests including 23 packaged. The completed increment passed 153 tests including 24 packaged checks, with zero skipped. Java 25.0.4, Maven 3.10.3, MCP Java SDK 1.1.5. The local MCP harness observed 2025-11-25. The existing SDK client also negotiated that revision. |
| Installed Codex | Verified | Isolated app-server thread per profile. Actual discovery, author search and draft lookup followed by passage reads, audience and guard viewpoints on both sides of S6, director preview and denied review. Successful calls accepted Tomoe’s sole initialization revision, 2025-11-25. No model turn. The app-server's status listing does not report its original requested revision. |
| Literary exchange | Verified evidence path | The observation records a red cloak; a cited passage obscures the face. The guard hears an attributed account. Across S6 the audience gains confirmation while the guard’s registered experience stays testimony. A separate author citation identifies the passenger. Belief and a personal sighting by the guard remain unresolved. The director returns only approved wording. |
| Saved editorial judgment | Verified | Witness is unassessed. Balanced has comparisons and zero supported issues. The first brooch lead is a proposed interpretation. Its handle cannot be used for the later covered draft. Unknown independent counts remain unknown when a companion is absent. |
| Prepared tunnel upstream | Prepared | Each local profile pins its own config, copied packaged JAR, Java executable, original invented snapshot and allowed review inputs. A replaced config, snapshot or changed pin fails startup. The Java child receives an empty environment and a dedicated native-library temp directory. |
| ChatGPT desktop/web and mobile | Blocked | No authorized live synthetic test, connected tunnel, installed personal plugin, model turn or observed host behavior. The first unverified step is the personal workspace’s custom-server permission. Tool selection, conversation isolation, changing-value proof, mobile and behavior during disconnect need observation on those surfaces. |

The author can discover the two newly registered, individually pinned, one-paragraph external drafts by label in status. Each label includes the edition. A zero-finding review formerly had no citation to its draft. Its summary now supplies `scope.firstDraftPassage` when passage access is granted; an external passage supplies its operator-approved source label and paragraph. Only the passage call releases the random detail. Archive search does not index external drafts. Both details are generated independently on every preparation. The original ferry SQLite bytes and accepted review pins stay intact.

The diagnostic counts all newline-framed **response bytes** through the author exchange, including discovery, repeated results and protocol overhead. It separately requests a Markdown packet capped at 2,000 tokens and recounts the returned bytes using the 005 CLI with the same verified BurrToken 1.1.0 / Llama 3.1 vocabulary. Opaque citation labels vary by session, so exact counts can vary. Empty and mismatched tokenizer configurations disable strict context while search and passage lookup still work. The Codex check separately measures its own app-server JSON response frames. One measured run returned 24,915 bytes in the local author exchange and 169 Burr tokens in the separate packet. The Codex author and director RPC responses totaled 17,586 and 3,412 bytes respectively. Neither measurement establishes ChatGPT billing or savings.

On restart, the old reference fails. A new narrow lookup resolves the same source edition, paragraph and wording on an unchanged scope. A changed archive invalidates even a live handle, and a fresh generated edition has different codes and citation labels. The disconnected parcel challenge uses a separate passage whose value was checked absent from earlier wire output. These are deterministic tool assertions; record any wrong tool choice, unsupported claim, correction, reused source or inability to isolate a fresh **ChatGPT** chat separately. The local answer verifier checks the printed value and source location. Only the host’s call details show that it actually invoked the plugin.

## Before offering one real scene

010 authorizes whole named projects. Ten returned rows, a search filter, a cutoff for a narrative view or a 2,000-token packet limit cannot prevent repeated retrieval of other material in those projects. Keep the current assistant launcher dedicated to the invented fixture.

For a first real scene, after separate authorization, start with an independent verified read-only restore. Select one binder item explicitly and verify its first and last paragraph locally. Use the existing 009A draft-only packet workflow on that selection with reference scope `none`; inspect the manifest's draft list and empty references, then read the complete Markdown before deciding whether to attach it. Send only that approved file. It exposes its entire contents, including headings and source labels, to the chosen recipient. No live archive is reachable through the attachment. See [editorial packet commands](EDITORIAL-COMPARISON.md).

If interactive retrieval becomes necessary, create a separate projection containing only the selected wording and a neutral label. The regression constructs one from one resolved invented source paragraph in a new one-item synthetic project. The resulting scope counts one eligible revision, returns only that paragraph even with two neighbors requested, yields zero cross-book alias hits, withholds graph traversal, and rejects an earlier full-archive citation. Do not transplant graph, alias, review or count tables from the broad archive. A real projection and any real-book activation require separate review.
