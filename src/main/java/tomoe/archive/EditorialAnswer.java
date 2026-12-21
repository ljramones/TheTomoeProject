package tomoe.archive;

import static tomoe.archive.Database.*;
import java.util.*;
import java.util.regex.*;

final class EditorialAnswer {
    record Lead(String question, String anchor, List<String> evidence, String type, String tension,
            String alternative, String repair, List<String> affected) {}
    record Parsed(String status, List<Lead> leads, List<String> quarantine) {}
    static final Pattern REQUEST =
            Pattern.compile("(?im)^\\s*(?:[#*> -]+)?Request\\s*:\\s*[*\u0060 ]*([0-9a-f]{12})[*\u0060 ]*\\s*$");
    static final Pattern ID = Pattern.compile("(?<![\\p{L}\\d])([DRC]\\d+)(?![\\p{L}\\d])");
    static List<String> ids(String value) {
        value = value.replaceAll("\\[([DRC]\\d+)\\]", "$1");
        var ids = new LinkedHashSet<String>();
        var ranges = Pattern.compile("\\b([DRC])(\\d{3,5})\\s*(?:[-–—]|to)\\s*\\1?(\\d{3,5})\\b").matcher(value);
        String expanded = ranges.replaceAll(m -> {
            int a = Integer.parseInt(m.group(2)), b = Integer.parseInt(m.group(3));
            if (b < a || b - a > 1000)
                return " D0 ";
            var s = new StringBuilder();
            for (int i = a; i <= b; i++) s.append(" ").append(m.group(1)).append("%03d".formatted(i));
            return s.toString();
        });
        ID.matcher(expanded).results().forEach(x -> ids.add(x.group(1)));
        return List.copyOf(ids);
    }
    // Markdown often repeats a source line after its ID. If a quotation or an exact
    // packet passage is supplied, the ID on that line must locate the wording.
    static boolean wrongLocation(String value, Map<String, EditorialPacket.Piece> permitted) {
        var marked = Pattern.compile("(?:^|\\s)\\[?([DRC]\\d+)\\]?:?\\s+([^\\n]+)").matcher(value);
        while (marked.find()) {
            var piece = permitted.get(marked.group(1));
            String wording = marked.group(2).strip();
            if (piece == null)
                return true;
            if (!ids(wording).isEmpty())
                continue;
            if (permitted.values().stream().anyMatch(p -> p.text().equals(wording))
                    && !piece.text().contains(wording))
                return true;
            var quotes = Pattern.compile("[“\"]([^”\"\\n]+)[”\"]").matcher(wording);
            if (quotes.results().anyMatch(q -> !piece.text().contains(q.group(1))))
                return true;
        }
        return false;
    }
    static Parsed parse(String raw, EditorialPacket.Manifest m, String arm, boolean transported) {
        var p = Objects.requireNonNull(m.packets().get(arm));
        var identity = REQUEST.matcher(raw.replace("**", ""));
        boolean bound = identity.find();
        if (bound && (!identity.group(1).equals(p.key()) || identity.find()))
            throw new IllegalArgumentException("Request mismatch");
        if (!bound && !transported)
            return new Parsed("unparseable", List.of(), List.of("missing request identity"));
        var permitted = new HashMap<String, EditorialPacket.Piece>();
        m.draft().forEach(d -> permitted.put(d.id(), d));
        m.references().stream().filter(d -> p.ids().contains(d.id())).forEach(d -> permitted.put(d.id(), d));
        for (var c : m.context())
            permitted.put(c.id(), new EditorialPacket.Piece(c.id(), c.ref(), "", 0, c.quote()));
        var leads = new ArrayList<Lead>();
        var quarantine = new ArrayList<String>();
        String clean = raw.replace("**", "").replace("\r\n", "\n");
        var blocks = Pattern.compile("(?m)^#{1,4}\\s+").split(clean);
        for (int n = 1; n < blocks.length; n++) {
            var lines = blocks[n].strip().split("\n");
            String title = lines[0].strip();
            var fields = new LinkedHashMap<String, String>();
            String field = null;
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i].strip().replaceFirst("^[-*]\\s+", "");
                var f = Pattern.compile("(?i)^(draft|evidence|type|tension|alternative|repair)\\s*:\\s*(.*)")
                                .matcher(line);
                if (f.matches()) {
                    field = f.group(1).toLowerCase(Locale.ROOT);
                    fields.put(field, f.group(2));
                } else if (field != null && !line.isEmpty())
                    fields.merge(field, line, (a, b) -> a + " " + b);
            }
            if (fields.isEmpty() && !title.endsWith("?"))
                continue;
            var anchor = ids(fields.getOrDefault("draft", ""));
            var ev = ids(fields.getOrDefault("evidence", ""));
            String reason = null;
            if (anchor.isEmpty() || anchor.stream().anyMatch(id -> !id.startsWith("D")) || ev.isEmpty())
                reason = "uncited or ambiguous issue";
            else if (!permitted.keySet().containsAll(ids(blocks[n])))
                reason = "outside this packet";
            else if (wrongLocation(fields.get("draft"), permitted)
                    || wrongLocation(fields.get("evidence"), permitted))
                reason = "wording at a different location";
            else if (ev.stream().allMatch(id
                             -> anchor.stream().anyMatch(d
                                     -> permitted.get(d).ref().equals(permitted.get(id).ref())
                                             || ContinuitySource.norm(permitted.get(d).text())
                                                     .equals(ContinuitySource.norm(permitted.get(id).text())))))
                reason = "self-corroboration";
            else if (fields.getOrDefault("tension", "").isBlank())
                reason = "missing interpretation";
            else if (n > 5)
                reason = "issue limit";
            if (reason != null) {
                quarantine.add(reason);
                continue;
            }
            ev = ev.stream()
                         .filter(id
                                 -> anchor.stream().noneMatch(d
                                         -> permitted.get(d).ref().equals(permitted.get(id).ref())
                                                 || ContinuitySource.norm(permitted.get(d).text())
                                                         .equals(ContinuitySource.norm(permitted.get(id).text()))))
                         .toList();
            var quoted =
                    Pattern.compile("[“\"]([^”\"\\n]+)[”\"]")
                            .matcher(String.join("\n", title, fields.get("tension"),
                                    fields.getOrDefault("alternative", ""), fields.getOrDefault("repair", "")));
            var cited = new ArrayList<>(anchor);
            cited.addAll(ev);
            if (quoted.results().anyMatch(
                        q -> cited.stream().noneMatch(id -> permitted.get(id).text().contains(q.group(1))))) {
                quarantine.add("unmatched quoted wording");
                continue;
            }
            leads.add(new Lead(title, anchor.getFirst(), ev, fields.getOrDefault("type", "question"),
                    fields.get("tension"), fields.getOrDefault("alternative", "Unspecified."),
                    fields.get("repair"), anchor));
        }
        boolean abstain = Pattern.compile("(?im)^\\s*(?:#+\\s*)?no supported concerns?\\b").matcher(clean).find();
        String status = !leads.isEmpty() ? "leads"
                : !quarantine.isEmpty()  ? "quarantined"
                : abstain                ? "abstained"
                                         : "unparseable";
        return new Parsed(status, leads, quarantine);
    }
}
