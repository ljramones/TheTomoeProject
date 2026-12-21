package tomoe.archive;

import static tomoe.archive.Database.*;
import com.google.gson.*;
import java.util.*;

final class FocusTechnical {
    static String markdown(Map<String, Object> metrics) {
        var data = JSON.toJsonTree(metrics).getAsJsonObject();
        var s = new StringBuilder("# Specialized extraction trial\n\n");
        s.append("Twelve fresh invented cases, three per task. The table uses all primary cases, including failed "
                + "calls. Correct means the required occurrence, surface roles and qualifiers matched the frozen "
                + "rubric. Exact evidence also requires the predeclared wording. A complete answer must survive "
                + "the conservative writing template. Other literal phrasings can miss this small rubric.\n\n");
        var scores = data.getAsJsonObject("scores");
        for (String arm :
                List.of("java", "inkling combined", "inkling focused", "mistral combined", "mistral focused")) {
            int completed = 0, total = 0;
            for (var e : scores.entrySet())
                if (e.getKey().endsWith(" / " + arm)) {
                    var result = e.getValue().getAsJsonObject().getAsJsonObject("all");
                    completed += result.get("completeAnswers").getAsInt();
                    total += result.get("cases").getAsInt();
                }
            if (total > 0)
                s.append("- ")
                        .append(arm)
                        .append(" supported ")
                        .append(completed)
                        .append(" of ")
                        .append(total)
                        .append(" complete writing answers, including justified abstentions.\n");
        }
        s.append("\n");
        s.append("| Task and arm | Cases / parsed | Correct / incorrect / missed | Exact evidence | Valid "
                + "abstentions | Complete answers | Unsupported conclusions / leaks "
                + "|\n|---|---:|---:|---:|---:|---:|---:|\n");
        data.getAsJsonObject("scores").entrySet().forEach(e -> {
            var r = e.getValue().getAsJsonObject().getAsJsonObject("all");
            s.append("| ")
                    .append(e.getKey())
                    .append(" | ")
                    .append(cols(r, "cases", "parsed"))
                    .append(" | ")
                    .append(cols(r, "correct", "incorrect", "missed"))
                    .append(" | ")
                    .append(r.get("exactEvidence"))
                    .append(" | ")
                    .append(r.get("validAbstentions"))
                    .append(" | ")
                    .append(r.get("completeAnswers"))
                    .append(" | ")
                    .append(cols(r, "unsupportedConclusions", "leaks"))
                    .append(" |\n");
        });
        s.append("\n## Calls and cost\n\nAll executed presentations, including uncached probes and reordered "
                + "hints. Dictionary assistance is shown separately. Times include generation and validation. "
                + "The denominator for milliseconds per usable answer is the number of complete primary answers. "
                + "Token totals cover reported native counters.\n\n");
        s.append("| Split and arm | Calls | Native input / output | Accepted / rejected / duplicate | Incomplete "
                + "calls | Seconds | ms / usable answer |\n|---|---:|---:|---:|---:|---:|---:|\n");
        data.getAsJsonObject("costsIncludingProbes").entrySet().forEach(e -> {
            var r = e.getValue().getAsJsonObject();
            s.append("| ")
                    .append(e.getKey())
                    .append(" | ")
                    .append(r.get("calls"))
                    .append(" | ")
                    .append(cols(r, "nativeInput", "nativeOutput"))
                    .append(" | ")
                    .append(cols(r, "accepted", "rejected", "duplicates"))
                    .append(" | ")
                    .append(r.get("unparseableOrUnavailable"))
                    .append(" | ")
                    .append(String.format(Locale.ROOT, "%.2f", r.get("elapsedMs").getAsDouble() / 1000))
                    .append(" | ")
                    .append(r.get("msPerUsableHeldAnswer").isJsonNull() ? "—" : r.get("msPerUsableHeldAnswer"))
                    .append(" |\n");
        });
        s.append("\n## First failures\n\n");
        var totals = new TreeMap<String, Integer>();
        data.getAsJsonObject("firstFailures").entrySet().forEach(e -> {
            String k = e.getKey();
            totals.merge(k.substring(k.lastIndexOf(" / ") + 3), e.getValue().getAsInt(), Integer::sum);
        });
        if (totals.isEmpty())
            s.append("No parseable candidate was rejected.\n");
        totals.forEach((k, v) -> s.append("- ").append(k).append(" — ").append(v).append("\n"));
        s.append("\nThe historical 006 pilot retained 38 of 325 model proposals. First failure for the remaining "
                + "287 is unknown. Those records are separate from this trial.\n\n");
        var probes = data.getAsJsonArray("probes").asList();
        long changes =
                     probes.stream().filter(p -> p.getAsJsonObject().get("changedClaims").getAsBoolean()).count(),
             order = probes.stream().filter(p -> p.getAsJsonObject().get("orderOnly").getAsBoolean()).count();
        s.append("## Stability and real scenes\n\n")
                .append(probes.size())
                .append(" repeat or reordered comparisons, ")
                .append(changes)
                .append(" changed claim sets and ")
                .append(order)
                .append(" changed only the order.\n\n");
        var p = data.getAsJsonObject("privateCompatibility");
        s.append("Authorized manuscript windows: ").append(p.get("windows")).append(". ");
        if (p.has("citationsRechecked"))
            s.append("Validated candidates rechecked against the saved revisions: ")
                    .append(p.get("citationsRechecked"))
                    .append(". Ambiguous role positions: ")
                    .append(p.get("ambiguousRoleFacts"))
                    .append(". Unspecified accounts: ")
                    .append(p.get("unspecifiedAccount"))
                    .append(". ");
        s.append("Real precision, recall and hours saved remain unmeasured.\n\nThe adjacent technical JSON "
                + "contains parsed-only scores, per-target traces, per-arm failures, digest and settings, and "
                + "symmetric differences between the real arms. The local SQLite ledger records each attempted "
                + "call and recognizable candidate.\n");
        s.append("\n## Use in 009\n\nUse reviewed identity links for aliases, cited speaker and listener roles "
                 + "for testimony, and established transfers plus time anchors for possession. For screen details "
                 + "use the approved telling at a cutoff. Keep other extraction candidates as author-only leads "
                 + "until a complete answer can be independently supported.\n");
        return s.toString();
    }
    static String cols(JsonObject r, String... keys) {
        return String.join(" / ", Arrays.stream(keys).map(k -> r.get(k).toString()).toList());
    }
}
