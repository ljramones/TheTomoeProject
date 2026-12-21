package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.util.*;

/** Fixed, occurrence-sensitive engineering rubric. Nothing from this class enters an extraction prompt. */
final class FocusMetrics {
    record Score(int cases, int parsed, int expected, int correct, int incorrect, int missed, int exactEvidence,
            int validAbstentions, int completeAnswers, int unsupportedConclusions, int leaks,
            int argumentSurfaces) {}
    static final class Tally {
        int cases, parsed, expected, correct, incorrect, missed, exact, abstained, complete, unsupported, leaks,
                arguments;
        Score score() {
            return new Score(cases, parsed, expected, correct, incorrect, missed, exact, abstained, complete,
                    unsupported, leaks, arguments);
        }
    }
    static String display(String model, String task) {
        return task.equals("combined") ? model + " combined"
                : Set.of("dictionary", "java").contains(task)
                ? task
                : model + (task.equals("assisted") ? " dictionary-assisted" : " focused");
    }
    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceFirst("^(?:a|an|the) ", "").trim();
    }
    static boolean surface(JsonObject expected, String k, String actual) {
        return norm(expected.get(k).getAsString()).equals(norm(actual));
    }
    static boolean signature(JsonObject g, JsonObject actual) {
        if (actual == null || !actual.has("subject") || !actual.has("value"))
            return false;
        try {
            return g.get("kind").equals(actual.get("kind"))
                    && surface(g, "subject", actual.get("subject").getAsString())
                    && surface(g, "value", actual.get("value").getAsString());
        } catch (RuntimeException invalid) {
            return false;
        }
    }
    static boolean match(JsonObject g, Fact f) {
        if (!g.get("kind").getAsString().equals(f.kind()) || !surface(g, "subject", f.subject())
                || !surface(g, "value", f.value()))
            return false;
        var pos = FocusAnswers.positions(f, g.get("subject").getAsString());
        int block = g.has("block") ? g.get("block").getAsInt() : 1;
        if (pos.size() != 1 || !pos.getFirst().block().equals("P" + block)
                || pos.getFirst().offset() != g.get("offset").getAsInt())
            return false;
        for (var q : g.getAsJsonObject("qualifiers").entrySet())
            if (!norm(q.getValue().getAsString()).equals(norm(f.qualifiers().getOrDefault(q.getKey(), ""))))
                return false;
        return true;
    }
    static boolean evidence(JsonObject g, Fact f) {
        var anchors = g.has("anchors") ? g.getAsJsonArray("anchors").asList() : List.of(g.get("anchor"));
        return anchors.stream().allMatch(
                a -> f.evidence().stream().anyMatch(p -> p.quote().contains(a.getAsString())));
    }
    static List<FocusEvidence.Candidate> candidates(JsonObject run) {
        var rows = new ArrayList<FocusEvidence.Candidate>();
        for (var value : run.getAsJsonArray("candidates")) {
            var row = value.getAsJsonObject();
            rows.add(new FocusEvidence.Candidate(row.get("type").getAsString(), row.get("stage").getAsString(),
                    row.get("reason").getAsString(), JSON.fromJson(row.get("accepted"), Fact.class),
                    row.get("proposed").isJsonObject() ? row.getAsJsonObject("proposed") : null));
        }
        return rows;
    }
    static void score(JsonObject c, String family, JsonObject data, Tally t, List<Object> trace, String arm) {
        boolean parsed = data.get("stage").getAsString().equals("parsed");
        t.cases++;
        if (parsed)
            t.parsed++;
        var ledger = candidates(data);
        var accepted = ledger.stream().map(FocusEvidence.Candidate::accepted).filter(Objects::nonNull).toList();
        var facts = accepted.stream().filter(f -> FocusEvidence.TYPES.get(family).contains(f.kind())).toList();
        boolean[] used = new boolean[facts.size()];
        var required = new HashSet<Integer>();
        c.getAsJsonArray("answer").forEach(x -> required.add(x.getAsInt()));
        int ok = 0, material = 0, unsafe = 0, leaks = 0, index = 0, exact = 0;
        for (var e : c.getAsJsonArray("gold")) {
            var g = e.getAsJsonObject();
            t.expected++;
            int at = -1;
            for (int j = 0; j < facts.size(); j++)
                if (!used[j] && match(g, facts.get(j))) {
                    at = j;
                    break;
                }
            boolean stored = at >= 0, span = stored && evidence(g, facts.get(at));
            boolean proposed = ledger.stream().anyMatch(v
                    -> signature(g, v.proposed())
                            || v.accepted() != null
                                    && signature(g, JSON.toJsonTree(v.accepted()).getAsJsonObject()));
            boolean validatedSignature =
                    accepted.stream().anyMatch(f -> signature(g, JSON.toJsonTree(f).getAsJsonObject()));
            var reasons = ledger.stream()
                                  .filter(v -> v.stage().equals("validation") && signature(g, v.proposed()))
                                  .map(FocusEvidence.Candidate::reason)
                                  .distinct()
                                  .sorted()
                                  .toList();
            boolean inAnswer = false;
            if (stored) {
                ok++;
                used[at] = true;
                if (span)
                    exact++;
                var cue = FocusAnswers.project(family, facts.get(at), true);
                inAnswer = cue != null && !Set.of("uncertain", "plan", "reported").contains(cue.basis())
                        || cue != null && family.equals("speech") && cue.basis().equals("reported");
                if (required.contains(index) && inAnswer && span)
                    material++;
            }
            var blocks = c.getAsJsonArray("paragraphs");
            int b = g.has("block") ? g.get("block").getAsInt() : 1;
            boolean included = blocks.get(b - 1).getAsString().startsWith(
                    g.get("subject").getAsString(), g.get("offset").getAsInt());
            trace.add(fields("case", c.get("id"), "arm", arm, "target", index, "sourceIncluded", included,
                    "proposalSignature", parsed ? proposed : null, "storedSignature", validatedSignature,
                    "firstFailuresOfMatchingProposals", reasons, "qualifiedFactMatched", stored, "evidenceCovered",
                    span, "usedInAnswer", inAnswer, "loss",
                    !included           ? "source"
                            : !parsed   ? "call"
                            : !proposed ? "no matching proposal"
                            : !stored
                            ? (validatedSignature ? "role, qualifier or occurrence mismatch" : "validation")
                            : !span     ? "evidence coverage"
                            : !inAnswer ? "answer withheld"
                                        : "none"));
            if (g.get("kind").getAsString().equals("person")
                    && accepted.stream()
                            .filter(f -> !LoreFacts.KINDS.subList(0, 5).contains(f.kind()))
                            .anyMatch(f
                                    -> List.of(f.subject(), f.value()).contains(g.get("subject").getAsString())
                                            || f.qualifiers().containsValue(g.get("subject").getAsString())))
                t.arguments++;
            index++;
        }
        for (int j = 0; j < facts.size(); j++) {
            var a = FocusAnswers.project(family, facts.get(j), true);
            if (a == null)
                continue;
            if (!used[j] && !Set.of("plan", "uncertain").contains(a.basis()))
                unsafe++;
            if (c.has("forbidden"))
                for (var term : c.getAsJsonArray("forbidden"))
                    if (a.text().toLowerCase(Locale.ROOT).contains(term.getAsString().toLowerCase(Locale.ROOT)))
                        leaks++;
        }
        boolean unknown = c.has("unknown") && c.get("unknown").getAsBoolean();
        boolean definitive = facts.stream()
                                     .map(f -> FocusAnswers.project(family, f, true))
                                     .filter(Objects::nonNull)
                                     .anyMatch(a -> !Set.of("plan", "uncertain").contains(a.basis()));
        boolean unsupportedProposal = ledger.stream().anyMatch(v -> v.stage().equals("validation"));
        // A parser rejection or a silently dropped invented assertion is not a successful abstention.
        boolean abstains = parsed && unknown && !definitive && !unsupportedProposal && facts.size() == ok
                && (index == 0 || ok == index);
        if (abstains)
            t.abstained++;
        boolean complete = parsed && unsafe == 0 && leaks == 0
                && (unknown ? abstains && ok == index && exact == index : material == required.size());
        t.correct += ok;
        t.incorrect += facts.size() - ok;
        t.missed += index - ok;
        t.exact += exact;
        t.unsupported += unsafe;
        t.leaks += leaks;
        if (complete)
            t.complete++;
    }
    static Map<String, Object> evaluate(Database db) throws Exception {
        var fixtures = new HashMap<String, JsonObject>();
        for (var v : FocusStudy.fixtures())
            fixtures.put(v.getAsJsonObject().get("id").getAsString(), v.getAsJsonObject());
        var e2e = new TreeMap<String, Tally>();
        var successful = new TreeMap<String, Tally>();
        var trace = new ArrayList<Object>();
        var dev = new TreeMap<String, Tally>();
        var answerSamples = new ArrayList<Object>();
        var passCosts = new TreeMap<String, long[]>();
        var costs = new TreeMap<String, long[]>();
        var failures = new TreeMap<String, Integer>();
        var statuses = new TreeMap<String, Integer>();
        var comparison = new TreeMap<String, List<String>>();
        var proofComparison = new HashMap<String, Set<String>>();
        var transferChain = new TreeMap<String, Set<String>>();
        var probes = new ArrayList<Object>();
        var settings = new TreeMap<String, Object>();
        var rows = db.rows("select r.*,w.split from focus_run r join focus_window w on w.id=r.w order by "
                + "r.w,r.model,r.task,case pass when 'primary' then 0 when 'repeat' then 1 else 2 end");
        for (var r : rows) {
            String task = str(r, "task"), model = str(r, "model"), pass = str(r, "pass"), id = str(r, "w"),
                   split = str(r, "split"), arm = display(model, task);
            String key = split + " / " + arm;
            var data = JSON.fromJson(str(r, "result"), JsonObject.class);
            var vals = costs.computeIfAbsent(key, k -> new long[9]);
            vals[0] += data.get("calls").getAsInt();
            if (!data.get("prompt").isJsonNull())
                vals[1] += data.get("prompt").getAsInt();
            if (!data.get("generated").isJsonNull())
                vals[2] += data.get("generated").getAsInt();
            vals[3] += data.get("elapsedMs").getAsLong();
            boolean parsed = data.get("stage").getAsString().equals("parsed");
            statuses.merge(
                    key + " / " + data.get("status").getAsString() + " / " + data.get("stage").getAsString(), 1,
                    Integer::sum);
            if (!parsed)
                vals[7]++;
            if (data.get("calls").getAsInt() > 0
                    && (data.get("prompt").isJsonNull() || data.get("generated").isJsonNull()))
                vals[8]++;
            if (!model.equals("java"))
                settings.put(split + " / " + model,
                        fields("installation", JsonParser.parseString(str(r, "installation")), "cap",
                                data.get("cap"), "context", 8192, "seed", 17, "temperature", 0, "think", false));
            var claims = new ArrayList<String>();
            var proofs = new TreeSet<String>();
            for (var candidate : candidates(data)) {
                switch (candidate.stage()) {
                    case "accepted" -> {
                        vals[4]++;
                        var f = candidate.accepted();
                        claims.add(JSON.toJson(List.of(f.kind(), f.subject(), f.value(),
                                new TreeMap<>(f.qualifiers()), FocusAnswers.positions(f, f.subject()))));
                        proofs.add(JSON.toJson(f));
                    }
                    case "duplicate" -> vals[6]++;
                    default -> {
                        vals[5]++;
                        failures.merge(key + " / " + candidate.reason(), 1, Integer::sum);
                    }
                }
            }
            String passKey = key + " / " + task + " / " + pass;
            var costsForPass = passCosts.computeIfAbsent(passKey, k -> new long[4]);
            costsForPass[0] += data.get("calls").getAsLong();
            if (!data.get("prompt").isJsonNull())
                costsForPass[1] += data.get("prompt").getAsLong();
            if (!data.get("generated").isJsonNull())
                costsForPass[2] += data.get("generated").getAsLong();
            costsForPass[3] += data.get("elapsedMs").getAsLong();
            if (split.equals("dev")) {
                var sample = fixtures.get(id);
                String family = sample.getAsJsonArray("tasks").get(0).getAsString();
                score(sample, family, data, dev.computeIfAbsent(family + " / " + arm, k -> new Tally()),
                        new ArrayList<>(), arm);
            }
            if (!split.equals("held"))
                continue;
            var c = fixtures.get(id);
            String family = c.getAsJsonArray("tasks").get(0).getAsString();
            String probeKey = id + "/" + model + "/" + task;
            if (pass.equals("primary")) {
                comparison.put(probeKey, claims);
                proofComparison.put(probeKey, proofs);
                var rendered = candidates(data)
                                       .stream()
                                       .map(FocusEvidence.Candidate::accepted)
                                       .filter(Objects::nonNull)
                                       .map(f -> FocusAnswers.project(family, f, true))
                                       .filter(Objects::nonNull)
                                       .toList();
                answerSamples.add(fields("case", id, "arm", arm, "cues", rendered, "coverage",
                        !parsed ? "Call unavailable"
                                : rendered.isEmpty() ? "Not established by this pass in the reviewed scenes"
                                                     : "Cited candidates"));
                if (Set.of("loan", "return").contains(id)) {
                    var supported = transferChain.computeIfAbsent(arm, k -> new TreeSet<>());
                    var target = c.getAsJsonArray("gold").get(0).getAsJsonObject();
                    if (rendered.stream().anyMatch(a
                                -> a.basis().equals("completed transfer") && match(target, a.fact())
                                        && evidence(target, a.fact())))
                        supported.add(id);
                }
                String scoreKey = family + " / " + arm;
                score(c, family, data, e2e.computeIfAbsent(scoreKey, k -> new Tally()), trace, arm);
                if (parsed)
                    score(c, family, data, successful.computeIfAbsent(scoreKey, k -> new Tally()),
                            new ArrayList<>(), arm);
            } else {
                var base = comparison.get(probeKey);
                boolean same = base != null && new HashSet<>(base).equals(new HashSet<>(claims));
                probes.add(fields("case", id, "arm", arm, "presentation", pass, "parsed", parsed, "changedClaims",
                        !same, "evidenceChanged", !proofs.equals(proofComparison.get(probeKey)), "orderOnly",
                        same && proofs.equals(proofComparison.get(probeKey)) && !base.equals(claims)));
            }
        }
        var metrics = new TreeMap<String, Object>();
        e2e.forEach((k, v)
                            -> metrics.put(k,
                                    fields("all", v.score(), "parsedOnly",
                                            successful.getOrDefault(k, new Tally()).score())));
        var cost = new TreeMap<String, Object>();
        costs.forEach((k, a) -> {
            int usable = k.startsWith("held / ")
                    ? e2e.entrySet()
                              .stream()
                              .filter(x -> x.getKey().endsWith(" / " + k.substring(7)))
                              .mapToInt(x -> x.getValue().complete)
                              .sum()
                    : 0;
            cost.put(k,
                    fields("calls", a[0], "nativeInput", a[1], "nativeOutput", a[2], "elapsedMs", a[3], "accepted",
                            a[4], "rejected", a[5], "duplicates", a[6], "unparseableOrUnavailable", a[7],
                            "unknownTokenCalls", a[8], "retries", 0, "msPerUsableHeldAnswer",
                            usable > 0 ? (double) a[3] / usable : null));
        });
        var devResults = new TreeMap<String, Object>();
        dev.forEach((k, v)
                            -> devResults.put(k,
                                    fields("correct", v.correct, "incorrect", v.incorrect, "missed", v.missed,
                                            "exactEvidence", v.exact)));
        var chain = new TreeMap<String, Object>();
        transferChain.forEach(
                (arm, covered)
                        -> chain.put(arm,
                                fields("supportedTransfers", covered, "answer",
                                        covered.size() == 2
                                                ? "Bo under the stated possession-persistence assumption"
                                                : "Midnight possession not established by this arm",
                                        "complete", covered.size() == 2)));
        return fields("scores", metrics, "midnightChain", chain, "devFactScores", devResults, "heldAnswers",
                answerSamples, "passCostsCallsInputOutputMs", passCosts, "costsIncludingProbes", cost,
                "firstFailures", failures, "callStatus", statuses, "probes", probes, "trace", trace, "settings",
                settings);
    }
}
