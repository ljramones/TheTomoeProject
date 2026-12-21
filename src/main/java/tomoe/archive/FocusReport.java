package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import java.util.regex.*;

/** Local author-facing templates and a separate engineering ledger. Only counts reach stdout. */
final class FocusReport {
    record Finding(String question, String basis, String answer, List<String> checks) {}
    record Source(String ref, String text) {}
    final List<Finding> findings = new ArrayList<>();
    final Map<String, Source> sources = new LinkedHashMap<>();
    String comparison;
    JsonObject director;
    String cite(String ref, String text) {
        for (var e : sources.entrySet())
            if (e.getValue().ref.equals(ref))
                return e.getKey();
        String id = "P" + (sources.size() + 1);
        sources.put(id, new Source(ref, text));
        return id;
    }
    void add(String q, String basis, String answer, String... refs) {
        findings.add(new Finding(q, basis, answer, List.of(refs)));
    }
    static String sentence(String text, int start, int end) {
        int a = start, b = end;
        while (a > 0 && ".!?。！？\n".indexOf(text.charAt(a - 1)) < 0) a--;
        while (b < text.length() && ".!?。！？\n".indexOf(text.charAt(b)) < 0) b++;
        if (b < text.length())
            b++;
        String s = text.substring(a, b).strip();
        return s.length() <= 260 ? s : text.substring(start, end);
    }
    record LocalFact(String model, String task, String source, Fact fact) {}
    static String key(LocalFact x) {
        var f = x.fact;
        var qualifiers = new TreeMap<>(f.qualifiers());
        var positions = new TreeMap<String, List<FocusAnswers.Span>>();
        positions.put("subject", FocusAnswers.positions(f, f.subject()));
        positions.put("value", FocusAnswers.positions(f, f.value()));
        qualifiers.forEach((role, value) -> {
            if (!Set.of("account", "modality", "polarity").contains(role))
                positions.put(role, FocusAnswers.positions(f, value));
        });
        return JSON.toJson(List.of(x.source, f.kind(), f.subject(), f.value(), qualifiers, positions));
    }
    static boolean checked(Window w, Fact f) {
        for (var p : f.evidence()) {
            var b = w.blocks().stream().filter(v -> v.id().equals(p.id())).findFirst();
            if (b.isEmpty() || p.offset() < 0 || !b.get().text().startsWith(p.quote(), p.offset()))
                return false;
        }
        return !f.evidence().isEmpty();
    }
    Map<String, Object> pilot(Database db) throws Exception {
        var windows = db.rows("select id,spec from focus_window where split='pilot' order by id");
        var facts = new ArrayList<LocalFact>();
        var byModel = new TreeMap<String, Set<String>>();
        int checks = 0, unbound = 0, unknownAccounts = 0;
        String anchor = null, anchorQuote = null, anchorRef = null;
        int rejectedFocused = 0, unsupportedQuote = 0;
        var selected = windows.isEmpty() ? null : FocusStudy.locate(db);
        for (var row : windows) {
            Window w = JSON.fromJson(str(row, "spec"), Window.class);
            if (!FocusStudy.allowed(db, w))
                throw new IllegalArgumentException("Stale or restricted pilot");
            var b = w.blocks().getFirst();
            String ref = cite(w.rev() + ":p" + b.n(), b.text());

            if (selected != null && w.rev().equals(selected.rev()) && b.n() == selected.paragraph()) {
                anchor = selected.wording();
                anchorRef = ref;
                anchorQuote = sentence(b.text(), selected.offset(), selected.offset() + anchor.length());
            }
            for (var r : db.rows("select model,task,result from focus_run where w=? and pass='primary' order by "
                                 + "model,task",
                         row.get("id"))) {
                String task = str(r, "task");
                var armKeys = byModel.computeIfAbsent(
                        str(r, "model") + "/" + (Set.of("java", "combined").contains(task) ? task : "focused"),
                        k -> new HashSet<>());
                for (var candidate : FocusMetrics.candidates(JSON.fromJson(str(r, "result"), JsonObject.class))) {
                    var f = candidate.accepted();
                    if (f == null) {
                        if (candidate.stage().equals("validation")
                                && !Set.of("combined", "java").contains(str(r, "task"))) {
                            rejectedFocused++;
                            if (Set.of("missing quote", "invalid offset", "invalid reference", "invalid roles",
                                           "unsupported qualifier")
                                            .contains(candidate.reason()))
                                unsupportedQuote++;
                        }
                        continue;
                    }
                    if (!checked(w, f))
                        throw new IllegalStateException("Stored citation mismatch");
                    checks++;
                    if (!FocusAnswers.usableRoles(f))
                        unbound++;
                    if ("unknown".equals(f.qualifiers().getOrDefault("account", "unknown")))
                        unknownAccounts++;
                    var x = new LocalFact(str(r, "model"), task, ref, f);
                    facts.add(x);
                    armKeys.add(key(x));
                }
            }
        }
        if (windows.isEmpty()) {
            comparison = "No unique eligible Book Two anchor was selected. The ferry demonstration is available "
                    + "separately.";
            return fields("windows", 0);
        }
        if (anchor == null)
            throw new IllegalStateException();
        boolean family = anchor.toLowerCase(Locale.ROOT).startsWith("not ");
        add(family ? "Which relationship is actually denied here?"
                   : "What change should carry into the next beat?",
                "Source wording",
                "“" + anchorQuote + "” "
                        + (family ? "This is a denial by the speaker. A different family connection is not "
                                                + "established by these words."
                                  : "This passage supports the action described here. A later holder, use "
                                                + "or location needs its own evidence."),
                anchorRef);
        var reports = facts.stream()
                              .filter(x
                                      -> x.task.equals("speech")
                                              && x.fact.qualifiers().getOrDefault("account", "").equals("speech"))
                              .toList();
        var report = reports.stream()
                             .filter(x
                                     -> x.fact.qualifiers().containsKey("holder")
                                             && x.fact.qualifiers().containsKey("audience")
                                             && FocusAnswers.usableRoles(x.fact))
                             .findFirst();
        if (report.isPresent()) {
            var x = report.get();
            var f = x.fact;
            add("Whose account can the next speaker repeat?", "Attributed reading to check",
                    "The extraction assigns “" + f.evidence().getFirst().quote() + "” to "
                            + f.qualifiers().get("holder") + " and names " + f.qualifiers().get("audience")
                            + (" as listener. A witnessed event or a listener’s belief needs independent "
                                    + "evidence."),
                    x.source);
        } else {
            // Prefer a short literal utterance over an invented attribution.
            boolean added = false;
            for (var e : sources.entrySet()) {
                var m = Pattern.compile("[“\"]([^”\"\n]{4,180})[”\"]").matcher(e.getValue().text);
                if (m.find()) {
                    add("What can another character safely quote?", "Attributed wording",
                            "The passage gives the line “" + m.group(1)
                                    + ("”. Who heard and believed it is not established by the extracted roles in "
                                            + "the reviewed scenes."),
                            e.getKey());
                    added = true;
                    break;
                }
            }
            if (!added)
                add("Could someone recount this as an eyewitness?", "Missing evidence",
                        "An observer who witnessed “" + anchor
                                + "” and later reported it is not established in the reviewed scenes.",
                        anchorRef);
        }
        var javaKeys = new HashSet<String>();
        var combined = new HashSet<String>();
        var focused = new LinkedHashMap<String, LocalFact>();
        for (var x : facts) {
            if (x.task.equals("java"))
                javaKeys.add(key(x));
            else if (x.task.equals("combined"))
                combined.add(key(x));
            else
                focused.putIfAbsent(key(x), x);
        }
        var additional =
                focused.values()
                        .stream()
                        .filter(x
                                -> !javaKeys.contains(key(x))
                                        && !LoreFacts.KINDS.subList(0, 5).contains(x.fact.kind())
                                        && FocusAnswers.usableRoles(x.fact))
                        .sorted(Comparator.comparingInt(x -> x.fact.evidence().getFirst().quote().length()))
                        .toList();
        if (!additional.isEmpty()) {
            var x = additional.getFirst();
            var f = x.fact;
            var wording = f.evidence().getFirst().quote();
            if (wording.length() > 180)
                wording = f.value();
            add("Which detail did the focused pass bring back?", "Possible interpretation",
                    "In “" + wording + "” the pass connects “" + f.subject() + "” with “" + f.value()
                            + "”. Java’s unseeded patterns supplied no matching reading. "
                            + (combined.contains(key(x))
                                            ? "The combined pass also proposed this reading."
                                            : "The combined pass did not return the same qualified reading."),
                    x.source);
        }
        add("What must stay undecided for the next scene?", "Missing transition",
                family ? "A denial leaves the actual relationship open. A passage naming the relationship "
                                + "would settle that question. The audience’s first permission to learn it "
                                + "is not established in the reviewed scenes."
                       : "Placing the object elsewhere requires another action that moves it. A later transfer "
                                + "and permission to identify a concealed figure are not established in the "
                                + "reviewed scenes.",
                anchorRef);
        comparison = additional.isEmpty() ? "Focused extraction added no independently usable relationship or "
                        + "state reading beyond Java in these windows."
                                          : "The additional reading above is an author-only lead. Its quoted "
                        + "wording was checked against the archived revision.";
        if (db.number("select count(*) from focus_run r join focus_window w on r.w=w.id where w.split='pilot' and "
                    + "model!='java' and task!='combined'")
                == 0)
            comparison = "This report uses Java and literal source search. Focused extraction has not been "
                    + "measured here.";
        if (unsupportedQuote > 0)
            comparison += " Some focused proposals failed the literal evidence or role checks and were excluded.";
        else if (rejectedFocused > 0)
            comparison += " Some focused proposals failed the record format checks and were excluded.";
        comparison += " The scene has no reviewed answer key. Agreement does not establish literary accuracy or "
                + "authorize a reveal.";
        var disagreement = new TreeMap<String, Integer>();
        for (var a : byModel.entrySet())
            for (var b : byModel.entrySet())
                if (a.getKey().compareTo(b.getKey()) < 0) {
                    var diff = new HashSet<>(a.getValue());
                    diff.removeAll(b.getValue());
                    var reverse = new HashSet<>(b.getValue());
                    reverse.removeAll(a.getValue());
                    disagreement.put(a.getKey() + " vs " + b.getKey(), diff.size() + reverse.size());
                }
        return fields("windows", windows.size(), "scenes", 1, "citationsRechecked", checks, "ambiguousRoleFacts",
                unbound, "unspecifiedAccount", unknownAccounts, "distinctQualifiedFactDisagreements", disagreement,
                "focusedAdditionalNonMentionCandidates", additional.size(), "independentAccuracy", null);
    }
    static JsonObject operation(Database db, String op, JsonObject q) throws Exception {
        return JSON.toJsonTree(NarrativeCommand.execute(db, op, q)).getAsJsonObject();
    }
    static JsonObject object(Object... p) {
        return JSON.toJsonTree(fields(p)).getAsJsonObject();
    }
    String source(Database db, JsonObject row) throws Exception {
        String ref = row.getAsJsonObject("citation").get("ref").getAsString();
        return cite(ref, GraphStore.window(db, ref).blocks().getFirst().text());
    }
    void ferry(Database db) throws Exception {
        var book = new NarrativeBook(db);
        var witness = book.get("S3", "beat");
        var hearing = operation(db, "view",
                object("telling", "main", "placement", "pS3", "boundary", "after", "view", "character",
                        "character", NarrativeBook.roles(witness).get("listener")))
                              .getAsJsonArray("rows");
        if (hearing.size() != 1 || !hearing.get(0).getAsJsonObject().get("basis").getAsString().equals("heard"))
            throw new IllegalArgumentException();
        var row = hearing.get(0).getAsJsonObject();
        add("Can the guard say he recognized the passenger?", "Attributed report",
                row.get("speaker").getAsString() + " told the " + row.get("recipient").getAsString()
                        + " what was reported: “" + row.get("text").getAsString()
                        + "” His own sighting and belief are not established in the reviewed scenes.",
                source(db, row));
        director = operation(db, "view",
                object("telling", "main", "placement", "pS2", "boundary", "after", "view", "director"));
        var brief = director.getAsJsonArray("rows").get(0).getAsJsonObject();
        add("What can the camera show at midnight?", "Approved direction", brief.get("text").getAsString(),
                source(db, brief));
        var g = book.graph();
        var items = new TreeSet<String>();
        for (var claim : g.claims.values())
            if (claim.fact().kind().equals("transfer") && claim.fact().value().equals("cloak")
                    && g.status(claim).equals("established") && claim.roles().containsKey("value"))
                items.add(g.root(claim.roles().get("value")));
        if (items.size() != 1)
            throw new IllegalArgumentException("The fixture needs one resolved cloak");
        var state = operation(db, "view",
                object("telling", "main", "placement", "pS2", "boundary", "after", "view", "author", "item",
                        items.first()))
                            .getAsJsonObject("possession");
        if (state.get("status").getAsString().equals("derived")
                && state.getAsJsonArray("possibleHolders").size() == 1) {
            var tx = state.getAsJsonArray("evidence").get(0).getAsJsonObject().getAsJsonObject("transfer");
            String ref = tx.get("ref").getAsString();
            add("Who can have the cloak at midnight?", "Conditional state",
                    tx.getAsJsonObject("original").getAsJsonObject("qualifiers").get("recipient").getAsString()
                            + " holds it under the registered assumption that "
                            + state.get("assumption").getAsString()
                            + ". The loan leaves the wearer's identity open.",
                    cite(ref, GraphStore.window(db, ref).blocks().getFirst().text()), source(db, brief));
        }
        var before = operation(db, "first",
                object("telling", "main", "placement", "pS6", "boundary", "before", "view", "audience", "thread",
                        "mystery"));
        var after = operation(db, "first",
                object("telling", "main", "placement", "pS6", "boundary", "after", "view", "audience", "thread",
                        "mystery"));
        var confirmation = after.getAsJsonArray("rows")
                                   .asList()
                                   .stream()
                                   .map(JsonElement::getAsJsonObject)
                                   .filter(r -> r.get("basis").getAsString().equals("confirm"))
                                   .findFirst()
                                   .orElseThrow();
        if (before.getAsJsonArray("rows")
                        .asList()
                        .stream()
                        .map(JsonElement::getAsJsonObject)
                        .anyMatch(r -> r.get("basis").getAsString().equals("confirm")))
            throw new IllegalArgumentException();
        add("When does the audience learn who crossed?", "Established disclosure",
                confirmation.get("text").getAsString()
                        + (" The confirmation enters at the later reveal. The guard has a separate knowledge "
                                + "record."),
                source(db, confirmation));
        comparison = "This Java-only example uses the ferry’s previously registered listener, disclosure and "
                + "screen decisions. Those supplied records receive no automatic extraction credit.";
    }
    static String safe(String text) {
        return NarrativeCommand.line(text);
    }
    String markdown() {
        var s = new StringBuilder(
                "# Notes for the next scene\n\nLocal author view. The Check links open the cited passages.\n\n");
        for (var f : findings) {
            s.append("## ")
                    .append(f.question)
                    .append("\n\n**")
                    .append(f.basis)
                    .append(".** ")
                    .append(safe(f.answer))
                    .append("\n\nCheck ");
            for (String id : f.checks) s.append("[").append(id).append("](").append(id).append(".txt) ");
            s.append("\n\n");
        }
        return s.append(comparison).append("\n").toString();
    }
    static Object write(Database db, String[] args) throws Exception {
        if (args.length != 5 || !Set.of("study", "ferry").contains(args[3]))
            throw new IllegalArgumentException();
        Path out = Database.safePath(Path.of(args[4]));
        if (!out.startsWith(Path.of("workfiles/reports").toAbsolutePath()) || Files.exists(out))
            throw new IllegalArgumentException();
        var report = new FocusReport();
        var files = new LinkedHashMap<String, String>();
        db.transaction(false, () -> {
            if (args[3].equals("ferry"))
                report.ferry(db);
            else {
                var metrics = FocusMetrics.evaluate(db);
                metrics.put("privateCompatibility", report.pilot(db));
                files.put("technical.json", JSON.toJson(metrics) + "\n");
                files.put("technical.md", FocusTechnical.markdown(metrics));
            }
            return null;
        });
        files.put("literary.json",
                JSON.toJson(fields("answers", report.findings, "comparison", report.comparison, "sources",
                        report.sources.keySet()))
                        + "\n");
        files.put("literary.md", report.markdown());
        if (report.director != null) {
            files.put("director.md", NarrativeCommand.markdown(report.director, "view") + "\n");
            files.put("director.json", JSON.toJson(report.director) + "\n");
        }
        report.sources.forEach((id, s) -> files.put(id + ".txt", s.ref + "\n\n" + s.text + "\n"));
        Path stage = Files.createTempDirectory(out.getParent(), ".focus-report-",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try {
            for (var f : files.entrySet())
                Files.writeString(Database.reserve(stage.resolve(f.getKey())), f.getValue());
            Files.move(stage, out);
        } finally {
            if (Files.exists(stage)) {
                for (String name : files.keySet()) Files.deleteIfExists(stage.resolve(name));
                Files.delete(stage);
            }
        }
        return fields("answers", report.findings.size(), "evidenceFiles", report.sources.size());
    }
}
