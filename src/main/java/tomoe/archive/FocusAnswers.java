package tomoe.archive;

import static tomoe.archive.LoreFacts.*;
import java.util.*;

/** A candidate can survive quote validation without establishing a usable role or an event. */
final class FocusAnswers {
    record Span(String block, int offset, int length) {}
    record Answer(String basis, String text, Fact fact, List<Span> spans) {}
    static List<Span> positions(Fact f, String surface) {
        var found = new LinkedHashSet<Span>();
        if (!surface.isEmpty())
            for (var p : f.evidence()) {
                for (int i = p.quote().indexOf(surface); i >= 0; i = p.quote().indexOf(surface, i + 1))
                    found.add(new Span(p.id(), p.offset() + i, surface.length()));
            }
        return List.copyOf(found);
    }
    static boolean usableRoles(Fact f) {
        var surfaces = new ArrayList<>(List.of(f.subject()));
        if (!f.value().isEmpty())
            surfaces.add(f.value());
        for (var e : f.qualifiers().entrySet())
            if (!Set.of("account", "modality", "polarity").contains(e.getKey()))
                surfaces.add(e.getValue());
        return surfaces.stream().allMatch(s -> positions(f, s).size() == 1);
    }
    static Answer project(String task, Fact f, boolean approvedVisual) {
        if (!FocusEvidence.TYPES.get(task).contains(f.kind()) || !usableRoles(f))
            return null;
        var q = f.qualifiers();
        String account = q.getOrDefault("account", "unknown"), modality = q.getOrDefault("modality", "unknown"),
               polarity = q.getOrDefault("polarity", "unknown"), basis, text;
        boolean asserted =
                account.equals("narration") && modality.equals("asserted") && polarity.equals("positive");
        switch (task) {
            case "mentions" -> {
                if (!f.kind().equals("alias") || !asserted)
                    return null;
                basis = "explicit alias candidate";
                text = f.subject() + " is described as " + f.value() + ".";
            }
            case "speech" -> {
                if (account.equals("speech")) {
                    basis = "reported";
                    String speaker = q.get("holder"), listener = q.get("audience");
                    text = (speaker == null ? "Speaker unknown" : speaker) + " · "
                            + (listener == null ? "listener unknown" : "to " + listener) + " · cited wording “"
                            + f.evidence().getFirst().quote() + "”";
                } else if (asserted && f.kind().equals("observation") && q.containsKey("observer")) {
                    basis = "observed";
                    text = q.get("observer") + " saw " + f.value() + ".";
                } else
                    return null;
            }
            case "state" -> {
                if (f.kind().equals("transfer")) {
                    if (!q.containsKey("recipient"))
                        return null;
                    basis = asserted                   ? "completed transfer"
                            : account.equals("plan")   ? "plan"
                            : account.equals("speech") ? "reported"
                                                       : "uncertain";
                    text = f.subject() + " → " + q.get("recipient") + " · " + f.value()
                            + (q.containsKey("time") ? " · " + q.get("time") : "");
                } else {
                    if (!asserted)
                        return null;
                    basis = "relationship candidate";
                    text = f.subject() + " · " + f.kind() + " · " + f.value();
                }
            }
            case "visible" -> {
                if (!approvedVisual || !account.equals("narration") || !modality.equals("asserted")
                        || polarity.equals("unknown"))
                    return null;
                basis = polarity.equals("negative") ? "visibility restriction" : "visible detail";
                text = f.subject() + " · " + f.value();
            }
            default -> throw new IllegalArgumentException();
        }
        return new Answer(basis, text, f,
                f.evidence().stream().map(p -> new Span(p.id(), p.offset(), p.quote().length())).toList());
    }
}
