package tomoe.archive;

import static tomoe.archive.ContinuitySource.*;
import static tomoe.archive.ContinuityReview.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.util.*;

final class ContinuityRecords {
    final ContinuityReview r;
    final ContinuitySource src;
    final JsonObject q;
    final NarrativeBook book;
    final List<Quote> clauses;
    ContinuityRecords(ContinuityReview r) throws Exception {
        this.r = r;
        src = r.src;
        q = src.request;
        book = new NarrativeBook(src.db, src);
        clauses = src.draft.stream().flatMap(p -> sentences(p, "Draft").stream()).toList();
    }
    static boolean exists(Database db, String table) throws Exception {
        return db.number("select count(*) from sqlite_master where type='table' and name=?", table) == 1;
    }
    Quote evidence(JsonObject span, String basis) {
        String ref = need(span, "ref"), text = need(span, "quote");
        int at = integer(span, "offset");
        return src.eligible(ref, at, text) ? quote(src.available.get(ref), at, at + text.length(), basis) : null;
    }
    Quote claim(EntityGraph.Claim c, String basis) {
        for (var p : c.fact().evidence())
            for (var b : c.w().blocks())
                if (b.id().equals(p.id())) {
                    var para = src.available.get(c.w().rev() + ":p" + b.n());
                    if (para != null && src.eligible(para.ref(), p.offset(), p.quote()))
                        return quote(para, p.offset(), p.offset() + p.quote().length(), basis);
                }
        return null;
    }
    void run() throws Exception {
        if (q.has("identity"))
            identity();
        if (q.has("item") && q.has("wearer") && q.has("storyEvent"))
            possession();
        if (!q.has("telling") || !q.has("placement") || clauses.isEmpty())
            return;
        var telling = book.get(need(q, "telling"), "telling");
        var original = objects(telling, "placements");
        var v = new NarrativeView(book, telling, original);
        int pos = v.index(need(q, "placement"));
        if (pos < 0)
            throw new IllegalArgumentException();
        if (q.has("viewpoint") && q.has("thread"))
            knowledge(v, pos);
        disclosure(v, pos);
        var edit = q.has("edit") ? q.getAsJsonObject("edit") : null;
        if (edit == null && q.has("replaces")) {
            var b = v.beat(original.get(pos));
            if (objects(b, "spans")
                            .stream()
                            .anyMatch(s
                                    -> need(s, "ref").startsWith(need(q, "replaces") + ":")
                                            && !hasLiteral(need(s, "quote"))))
                edit = ContinuityCommand.object("action", "cut", "placement", id(original.get(pos)));
        }
        if (edit != null)
            impact(v, edit);
    }
    boolean hasLiteral(String text) {
        return src.draft.stream().anyMatch(p -> p.text().contains(text));
    }
    void identity() throws Exception {
        var binding = q.getAsJsonObject("identity");
        var g = book.graph();
        String a = need(binding, "left"), b = need(binding, "right");
        var left = g.mentions.get(a);
        var right = g.mentions.get(b);
        if (left == null || right == null)
            return;
        for (var s : clauses) {
            String separate = left.text() + " and " + right.text() + " were different people";
            if (!ContinuityProse.bare(s).equalsIgnoreCase(separate))
                continue;
            r.at(s);
            r.detected(ID);
            if (a.equals(b) || !g.same(a, b))
                continue;
            var evidence = new ArrayList<Quote>();
            for (var m : List.of(left, right))
                evidence.add(quote(src.available.get(m.ref()), m.offset(), m.offset() + m.text().length(),
                        "Reviewed identity occurrence"));
            var links = g.active.stream().filter(d -> d.action().equals("link") && g.same(a, d.a())).toList();
            if (links.isEmpty())
                continue;
            r.eligible(ID);
            r.compared(ID, true);
            r.add(ID, "identity " + a + b, "Check this", "Check the two identities", s, evidence,
                    "A reviewed link joins these occurrences. The draft calls them different people.",
                    "Does the sentence refer to these people or to namesakes?",
                    "Draft roles supplied for these two occurrences.", JSON.toJson(links));
        }
    }
    void possession() throws Exception {
        var g = book.graph();
        String item = need(q, "item"), wearer = need(q, "wearer"), at = need(q, "storyEvent");
        if (!g.mentions.containsKey(item) || !g.mentions.containsKey(wearer) || !g.claims.containsKey(at))
            return;
        var clock = new StoryTime(g);
        boolean carry = q.has("persistPossession") && q.get("persistPossession").getAsBoolean();
        var state = JSON.toJsonTree(clock.possession(ContinuityCommand.object(
                                            "at", at, "item", item, "boundary", "after", "carry", carry)))
                            .getAsJsonObject();
        boolean counterTransfer = false;
        for (var s : clauses) {
            r.at(s);
            var internal = ContinuityProse.transfer(s);
            if (internal != null
                    && Arrays.asList(internal.object().split(" "))
                            .getLast()
                            .equals(norm(g.mentions.get(item).text())))
                counterTransfer = true;
            var use = ContinuityProse.USE.matcher(ContinuityProse.bare(s));
            if (counterTransfer || !use.matches() || !g.mentions.get(wearer).text().equals(use.group(1))
                    || !(norm(use.group(2)).equals(norm(g.mentions.get(item).text()))
                            || norm(use.group(2)).endsWith(" " + norm(g.mentions.get(item).text()))))
                continue;
            if (!Set.of("derived", "established").contains(need(state, "status")))
                continue;
            var holders = strings(state, "possibleHolders");
            if (holders.size() != 1)
                continue;
            var ev = new ArrayList<Quote>();
            for (var c : g.claims.values())
                if ("established".equals(g.status(c)) && c.fact().kind().equals("transfer")
                        && c.roles().containsKey("value") && g.same(c.roles().get("value"), item)) {
                    boolean prior = clock.before(c.id(), at) || c.id().equals(at),
                            later = clock.before(at, c.id());
                    if (prior || later) {
                        var e = claim(c, prior ? "Earlier · reviewed transfer" : "Later · reviewed transfer");
                        if (e != null)
                            ev.add(e);
                    }
                }
            if (ev.isEmpty())
                continue;
            r.eligible(PROP);
            r.compared(PROP, true);
            if (!g.same(wearer, holders.getFirst())) {
                // Replace a lexical locator for this use with the stronger reviewed comparison.
                int before = r.cards.size();
                r.cards.removeIf(card
                        -> card.family().equals(PROP) && card.anchor().ref().equals(s.ref())
                                && card.anchor().start() == s.start());
                r.coverage.get(PROP).issues -= before - r.cards.size();
                r.add(PROP, "registered " + item, "Check this", "Check the recorded loan", s, ev,
                        "The established transfers and their story-time order put the object with a different "
                                + "holder.",
                        "Was there an intervening handoff, or is this another object?",
                        "Possession continues until a counter-transfer.", JSON.toJson(state));
            }
        }
    }
    void knowledge(NarrativeView v, int pos) throws Exception {
        var req = ContinuityCommand.object("view", "character", "character", need(q, "viewpoint"), "thread",
                need(q, "thread"), "placement", id(v.order.get(pos)), "boundary",
                q.has("boundary") ? need(q, "boundary") : "after", "limit", Integer.MAX_VALUE);
        var projection = JSON.toJsonTree(v.query(req, false)).getAsJsonObject();
        var rows = objects(projection, "rows");
        for (var s : clauses) {
            if (!q.has("statement") || !need(q, "statement").equals(s.text())
                    || clauses.stream().filter(c -> c.text().equals(s.text())).count() != 1)
                continue;
            r.at(s);
            boolean saw = s.text().matches("(?iu).*[“\"‘]?I (?:saw|witnessed)\\b.*");
            boolean heard = s.text().matches("(?iu).*(?:told me|I heard)\\b.*");
            if (!saw && !heard)
                continue;
            r.detected(KNOW);
            var reports = rows.stream()
                                  .filter(x
                                          -> need(x, "basis").equals("heard") && !x.get("speaker").isJsonNull()
                                                  && !x.get("recipient").isJsonNull())
                                  .toList();
            if (reports.isEmpty())
                continue;
            var ev = new ArrayList<Quote>();
            for (var x : reports) {
                var c = x.getAsJsonObject("citation");
                var p = src.available.get(need(c, "ref"));
                int a = integer(c, "offset"), b = a + integer(c, "length");
                if (p != null && b <= p.text().length() && src.eligible(p.ref(), a, p.text().substring(a, b)))
                    ev.add(quote(p, a, b, "Earlier or current · reviewed communication"));
            }
            if (ev.isEmpty())
                continue;
            r.eligible(KNOW);
            r.compared(KNOW, true);
            if (saw && rows.stream().noneMatch(x -> need(x, "basis").equals("observed")))
                r.add(KNOW, "firsthand " + need(q, "thread"), "Check this", "Check the firsthand account", s, ev,
                        "The reviewed record supports hearing an account. A personal sighting is not established "
                                + "at this story point.",
                        "Did the speaker also witness it, or are they repeating what they heard?",
                        "The selected viewpoint and thread apply to this first-person statement.",
                        JSON.toJson(rows));
            else
                r.resolved.add(
                        "The account can be attributed to the reviewed communication. Belief remains open.");
        }
    }
    void disclosure(NarrativeView v, int pos) throws Exception {
        for (var d : v.decisions)
            for (var signal : objects(d, "signals")) {
                if (!need(signal, "basis").equals("confirm"))
                    continue;
                String prop = proposition(d, signal);
                if (v.allowedAt(prop, pos))
                    continue;
                var policy = book.get(need(v.telling, "policy"), "telling");
                var boundary = policy.getAsJsonObject("boundaries").get(prop).getAsString();
                int boundaryIndex = v.index(boundary);
                if (boundaryIndex < 0)
                    continue;
                var milestone = v.beat(v.order.get(boundaryIndex));
                if (!v.usable(milestone))
                    continue;
                var b = book.get(need(d, "beat"), "beat");
                if (!book.currentWithoutOverlay(b))
                    continue;
                var span = objects(b, "spans").get(integer(signal, "span"));
                if (!src.available.containsKey(need(span, "ref")))
                    continue;
                for (var s : clauses) {
                    r.at(s);
                    String wording = norm(s.text());
                    // A non-identifying sentence adjacent to a registered reveal does not carry that reveal.
                    var named = java.util.regex.Pattern.compile("\\b\\p{Lu}[\\p{L}’'-]+\\b")
                                        .matcher(need(signal, "text"));
                    boolean sharedName =
                            named.results()
                                    .map(m -> norm(m.group()))
                                    .filter(n
                                            -> !Set.of("the", "a", "at", "later", "she", "he", "they").contains(n))
                                    .anyMatch(n -> (" " + wording + " ").contains(" " + n + " "));
                    if (wording.isEmpty()
                            || !norm(need(span, "quote")).equals(wording)
                                    && !norm(need(signal, "text")).equals(wording)
                                    && !(sharedName
                                            && Arrays.stream(need(span, "quote").split("(?<=[.!?])\\s+"))
                                                    .anyMatch(part -> norm(part).equals(wording))))
                        continue;
                    var e = evidence(objects(milestone, "spans").getFirst(), "Declared disclosure boundary");
                    if (e == null)
                        continue;
                    if (r.cards.stream().anyMatch(c -> c.family().equals(REVEAL) && c.anchor().equals(s)))
                        continue;
                    r.detected(REVEAL);
                    r.eligible(REVEAL);
                    r.compared(REVEAL, true);
                    r.add(REVEAL, "boundary " + prop, "Check this", "Check the timing of this reveal", s,
                            List.of(e),
                            "This wording matches a registered confirmation. The selected telling reserves it "
                                    + "until after the cited milestone.",
                            "Should the confirmation move, or should the disclosure decision change?",
                            "The boundary is an author decision. Matching prose does not independently prove the "
                                    + "underlying event.",
                            JSON.toJson(List.of(d, policy)));
                }
            }
    }
    void impact(NarrativeView v, JsonObject edit) throws Exception {
        var orig = new NarrativeBook(src.db);
        var baseline = new NarrativeImpact(new NarrativeView(orig, v.telling, v.order));
        var order = NarrativeImpact.edit(v.order, ContinuityCommand.object("edit", edit));
        var proposal = new NarrativeImpact(new NarrativeView(book, v.telling, order));
        var selectedBeats = new HashSet<String>();
        for (var p : v.order)
            if (edit.has("placement") ? id(p).equals(need(edit, "placement"))
                                      : opt(p, "scene").equals(need(edit, "scene")))
                selectedBeats.add(need(p, "beat"));
        r.at(clauses.getFirst());
        r.detected(REVEAL);
        r.eligible(REVEAL);
        r.compared(REVEAL, true);
        for (var entry : proposal.effects.entrySet()) {
            var fx = entry.getValue();
            if (baseline.effects.containsKey(entry.getKey()) || !fx.kind().equals("required")
                    || fx.where() == null)
                continue;
            if (Collections.disjoint(selectedBeats, fx.chain()) && !entry.getKey().startsWith("boundary/"))
                continue;
            var p = order.stream().filter(x -> id(x).equals(fx.where())).findFirst().orElseThrow();
            var ev = new ArrayList<Quote>();
            for (var s : objects(v.beat(p), "spans")) {
                var e = evidence(s, "Dependent beat in the proposed telling");
                if (e != null)
                    ev.add(e);
            }
            if (!ev.isEmpty())
                r.add(REVEAL, entry.getKey(), "Check this", "Check the later beat", clauses.getFirst(), ev,
                        fx.reason(), "Which earlier beat will provide the required setup or disclosure boundary?",
                        "Compared with the registered telling. This draft has no newly approved setup.",
                        JSON.toJson(fx));
        }
    }
}
