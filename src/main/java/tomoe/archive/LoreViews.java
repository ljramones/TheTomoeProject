package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.util.*;

/** These projections require explicit author-selected identities and revision scopes. */
final class LoreViews {
    static Set<String> participants(Fact f) {
        var names = new LinkedHashSet<String>();
        names.add(f.subject());
        if (!f.value().isEmpty())
            names.add(f.value());
        for (String role : List.of("recipient", "holder", "observer", "audience", "owner"))
            if (f.qualifiers().containsKey(role))
                names.add(f.qualifiers().get(role));
        return names;
    }
    static String mentionHandle(Window w, Fact f, String name) {
        var positions = new TreeSet<String>();
        for (var proof : f.evidence()) {
            var block = w.blocks().stream().filter(b -> b.id().equals(proof.id())).findFirst().orElseThrow();
            int at = -1;
            while ((at = proof.quote().indexOf(name, at + 1)) >= 0)
                positions.add(block.n() + "/" + (proof.offset() + at));
        }
        // An ambiguous quote remains local to that proposal. Never infer which namesake it meant.
        String anchor = positions.size() == 1 ? positions.first() : JSON.toJson(f);
        return "m-"
                + LoreStore.hash(w.occurrence() + "\n" + w.rev() + "\n" + name + "\n" + anchor).substring(0, 24);
    }
    static List<Object> browse(Database db, String arm, String selector, boolean find, int offset)
            throws Exception {
        if (offset < 0)
            throw new IllegalArgumentException();
        var handles = new HashSet<>(Arrays.asList(selector.split(",")));
        var result = new ArrayList<Object>();
        int skipped = 0;
        for (var r : db.rows(LoreCommand.CLAIMS + LoreCommand.LATEST + " AND r.arm=? ORDER BY c.id", arm)) {
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (!LoreStore.current(db, w))
                continue;
            var f = JSON.fromJson(str(r, r.get("correction") == null ? "fact" : "correction"), Fact.class);
            boolean match = false;
            String handle = null;
            for (String n : participants(f)) {
                String h = mentionHandle(w, f, n);
                if (find ? n.equalsIgnoreCase(selector) : handles.contains(h)) {
                    match = true;
                    handle = h;
                    break;
                }
            }
            if (match && skipped++ >= offset)
                result.add(find ? fields("handle", handle, "project", w.project(), "revision", w.rev(), "review",
                                          r.get("review"), "claim", r.get("id"))
                                : LoreCommand.card(r, w, true));
            if (result.size() == 10)
                break;
        }
        return result;
    }
    static List<String> shot(Database db, String allowedRevision, List<Integer> approved,
            List<String> permittedDetails) throws Exception {
        var details = new LinkedHashSet<String>();
        for (int id : approved) {
            var r = db.rows(LoreCommand.CLAIMS + " AND c.id=?", id).getFirst();
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (!LoreStore.current(db, w) || r.get("reveal") != null || !w.rev().equals(allowedRevision)
                    || !Set.of("accept", "correct").contains(r.get("review")))
                continue;
            var f = JSON.fromJson(str(r, r.get("correction") == null ? "fact" : "correction"), Fact.class);
            if (!"asserted".equals(f.qualifiers().getOrDefault("modality", "asserted"))
                    || !"narration".equals(f.qualifiers().getOrDefault("account", "narration")))
                continue;
            if (Set.of("visible_state", "appearance", "observation").contains(f.kind()))
                for (String literal : permittedDetails)
                    if (!literal.isBlank() && f.evidence().stream().anyMatch(p -> p.quote().contains(literal)))
                        details.add(literal);
        }
        return List.copyOf(details);
    }
    static Map<String, Object> editor(Database db, String arm, Set<String> independent, Set<String> derivative,
            String actor, String item, boolean betweenTransfers, String privateDraft) throws Exception {
        if (privateDraft.isBlank() || actor.isBlank() || item.isBlank())
            throw new IllegalArgumentException();
        var refs = new LinkedHashSet<String>();
        var recipients = new HashSet<String>();
        var returners = new HashSet<String>();
        for (var r : db.rows(LoreCommand.CLAIMS + LoreCommand.LATEST + " AND r.arm=? ORDER BY c.id", arm)) {
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (!independent.contains(w.rev()) || derivative.contains(w.rev()) || !LoreStore.current(db, w)
                    || "reject".equals(r.get("review")))
                continue;
            var f = JSON.fromJson(str(r, r.get("correction") == null ? "fact" : "correction"), Fact.class);
            if ("transfer".equals(f.kind())) {
                if (!(f.value().equals(item) || f.value().endsWith(" " + item)))
                    continue;
                if (!"positive".equals(f.qualifiers().getOrDefault("polarity", "positive"))
                        || !"asserted".equals(f.qualifiers().getOrDefault("modality", "asserted"))
                        || !"narration".equals(f.qualifiers().getOrDefault("account", "narration")))
                    continue;
                String recipient = f.qualifiers().get("recipient");
                if (actor.equals(f.subject()))
                    recipients.add(recipient);
                else if (actor.equals(recipient))
                    returners.add(f.subject());
                else
                    continue;
            } else if (!"speech".equals(f.qualifiers().get("account")) || !participants(f).contains(actor))
                continue;
            for (var e : f.evidence())
                refs.add(w.rev() + ":p"
                        + w.blocks().stream().filter(b -> b.id().equals(e.id())).findFirst().orElseThrow().n());
        }
        return fields("possibleUnexplainedChange",
                betweenTransfers && privateDraft.contains(actor) && privateDraft.contains(item)
                        && !Collections.disjoint(recipients, returners),
                "evidence", refs);
    }
}
