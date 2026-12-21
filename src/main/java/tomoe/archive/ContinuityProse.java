package tomoe.archive;

import static tomoe.archive.ContinuitySource.*;
import static tomoe.archive.ContinuityReview.*;
import java.util.*;
import java.util.regex.*;

/** Positive rules deliberately use complete clauses. An unparsed intervening action breaks a local chain. */
final class ContinuityProse {
    static final String COUNT = "(\\d{1,6}|zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)";
    static final String WORD = "[\\p{L}][\\p{L}\\p{M}'’-]*";
    static final String NAME = "(\\p{Lu}[\\p{L}\\p{M}'’-]*)";
    static final String ITEM = "(" + WORD + "(?: " + WORD + "){0,2})";
    static final String CONTAINER = "(box|case|chest|pouch|tin|quiver|jar|crate|bag|locker)";
    static final String SEQ =
            "(?:(?i:then|next|before dusk|at midnight|at dawn|at dusk|afterward|immediately afterwards),? )?";
    static Pattern pattern(String s) {
        return Pattern.compile(s, Pattern.UNICODE_CHARACTER_CLASS);
    }
    static final Pattern OPEN = pattern("(?i)(?:the |a |her |his )?(?:(sealed|closed|open) )?" + CONTAINER
            + " (?:held|contained|started with) (?:exactly |only )?" + COUNT + " " + ITEM
            + "(?:,? (without (?:any )?(?:resupply|additions)|with no additions))?");
    static final Pattern CHANGE =
            pattern(SEQ + NAME + " (?i:(removed|withdrew|took|used|spent|added|put|replaced|returned)) " + COUNT
                    + " " + ITEM + " (?i:(?:from|in|into|to) (?:the |that |this )?)" + CONTAINER);
    static final Pattern TRANSFER = pattern(SEQ + NAME + " (?i:(lent|loaned|gave|handed|passed|returned)) "
            + "(?i:the |his |her |their )" + ITEM + " (?i:(?:back )?to) " + NAME);
    static final Pattern INDIRECT = pattern(SEQ + NAME + " (?i:(lent|loaned|gave|handed|passed|returned)) " + NAME
            + " (?i:the |his |her |their )" + ITEM);
    static final Pattern USE =
            pattern(SEQ + NAME + " (?i:(?:wore|fastened|carried|unfolded|opened|used|drew|put on|raised)) "
                    + "(?i:the |that |his |her )" + ITEM
                    + "(?i:(?: at (?:his|her) throat| around (?:his|her) shoulders)?)");
    static final Pattern DATED = pattern("(?i:At) (\\d{2}:\\d{2}) (?i:on) (\\d{4}-\\d{2}-\\d{2}),? " + NAME
            + " (?i:(?:stood|was physically present) in the city of) " + NAME);
    static final Pattern SAME = pattern("(?i:At (?:that|the) (?:very |same )?instant),? (?i:(he|she|they)) "
            + "(?i:(?:stood|was physically present) in the city of) " + NAME);
    static final Pattern DENIAL =
            pattern("(?iu).*\\bnot (?:my|your|his|her) (?:mother|father|brother|sister|daughter|son)\\b.*");
    static final Pattern ASSUMED = pattern("(?iu).*\\b(?:thought|assumed|believed|supposed)\\b.*\\b(?:mother|"
            + "father|brother|sister|daughter|son)\\b.*");
    static final Pattern PLANNED = pattern("(?iu).*\\b(?:planned|intended|promised|wanted|hoped|might|could|would)"
            + "\\b.*\\b(?:lend|give|return|hand|pass)\\b.*");
    static final Pattern ACCOUNT =
            pattern("[“\"](?i:the) (" + WORD + "(?: " + WORD + "){0,2}) (?i:was) (?:(?i:(not)) )?(" + WORD
                    + "),[”\"] (?:(?i:said) " + NAME + "|" + NAME + " (?i:said))");
    static int number(String s) {
        var words = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
                "eleven", "twelve");
        int index = words.indexOf(s.toLowerCase(Locale.ROOT));
        return index >= 0 ? index : Integer.parseInt(s);
    }
    static String bare(Quote s) {
        return s.text().strip().replaceFirst("[.!。！]+$", "").strip().replaceAll("\\s+", " ");
    }
    record Transfer(String giver, String recipient, String object, Quote quote) {}
    static Transfer transfer(Quote s) {
        var m = TRANSFER.matcher(bare(s));
        if (m.matches())
            return new Transfer(m.group(1), m.group(4), norm(m.group(3)), s);
        m = INDIRECT.matcher(bare(s));
        return m.matches() ? new Transfer(m.group(1), m.group(3), norm(m.group(4)), s) : null;
    }
    record Inventory(String container, String unit, boolean closed, int balance, List<Quote> history) {}
    record Instant(String city, Quote quote) {}
    static boolean quotedBefore(String text, int end) {
        boolean quote = false;
        for (int i = 0; i < end; i++) {
            char c = text.charAt(i);
            if (c == '“')
                quote = true;
            else if (c == '”')
                quote = false;
            else if (c == '"')
                quote = !quote;
        }
        return quote;
    }
    static String singular(String s) {
        return norm(s).replaceFirst("(?<=[a-z])s$", "");
    }
    static boolean closed(String s) {
        return "sealed".equalsIgnoreCase(s) || "closed".equalsIgnoreCase(s);
    }
    static void run(ContinuityReview r) {
        var q = r.src.request;
        var transfers = new HashMap<String, List<Transfer>>();
        for (var parts : r.src.independent.values())
            for (var part : parts) {
                var t = transfer(part);
                if (t != null && !quotedBefore(r.src.available.get(part.ref()).text(), part.start()))
                    transfers.computeIfAbsent(t.object, k -> new ArrayList<>()).add(t);
            }
        Quote selected = null;
        if (q.has("priorTransfer")) {
            var prior = q.getAsJsonObject("priorTransfer");
            String ref = GraphStore.need(prior, "ref");
            int offset = NarrativeBook.integer(prior, "offset");
            selected = r.src.independent.getOrDefault(ref, List.of())
                               .stream()
                               .filter(s
                                       -> s.start() == offset && transfer(s) != null
                                               && transfers.getOrDefault(transfer(s).object, List.of())
                                                       .contains(transfer(s)))
                               .findFirst()
                               .orElseThrow(() -> new IllegalArgumentException("Transfer unavailable"));
        }
        boolean carry = q.has("persistPossession") && q.get("persistPossession").getAsBoolean();
        Transfer handoff = selected == null ? null : transfer(selected);
        Inventory stock = null;
        Instant instant = null;
        Quote belief = null;
        Passage previous = null;
        for (var p : r.src.draft) {
            // A change of archived binder item has unknown fictional order.
            if (previous != null && !p.revision().isEmpty()
                    && (!p.revision().equals(previous.revision()) || p.paragraph() != previous.paragraph() + 1)) {
                stock = null;
                handoff = null;
                belief = null;
            }
            previous = p;
            instant = null;
            Quote priorAccount = null;
            String priorSubject = "", priorState = "";
            boolean priorNegated = false;
            for (var s : sentences(p, "Internal draft")) {
                r.at(s);
                String clause = bare(s);
                if (clause.isBlank())
                    continue;
                var account = ACCOUNT.matcher(clause);
                if (account.matches()) {
                    String subject = norm(account.group(1)), state = norm(account.group(3));
                    boolean negated = account.group(2) != null;
                    r.detected(KNOW);
                    if (priorAccount != null && subject.equals(priorSubject) && state.equals(priorState)) {
                        r.compared(KNOW);
                        if (negated != priorNegated)
                            r.add(KNOW, "quoted " + subject, "Competing accounts",
                                    "Check the accounts of the " + subject, s, List.of(priorAccount),
                                    "One quoted line affirms a condition and the other denies it.",
                                    "Are these accounts of the same occasion, and does their disagreement matter?",
                                    "Only the wording is compared. The speakers’ knowledge and the actual "
                                            + "condition remain open.",
                                    "");
                    }
                    priorAccount = s;
                    priorSubject = subject;
                    priorState = state;
                    priorNegated = negated;
                } else
                    priorAccount = null;
                if (quotedBefore(p.text(), s.start())) {
                    stock = null;
                    handoff = null;
                    instant = null;
                    continue;
                }
                var open = OPEN.matcher(clause);
                var change = CHANGE.matcher(clause);
                if (open.matches()) {
                    r.detected(QUANTITY);
                    r.eligible(QUANTITY);
                    stock = new Inventory(norm(open.group(2)), singular(open.group(4)),
                            closed(open.group(1)) || open.group(5) != null, number(open.group(3)),
                            new ArrayList<>(List.of(s)));
                } else if (change.matches()) {
                    r.detected(QUANTITY);
                    if (stock != null && stock.container.equals(norm(change.group(5)))
                            && stock.unit.equals(singular(change.group(4)))) {
                        r.eligible(QUANTITY);
                        r.compared(QUANTITY);
                        int amount = number(change.group(3));
                        boolean addition =
                                Set.of("added", "put", "replaced", "returned").contains(norm(change.group(2)));
                        int balance = stock.balance + (addition ? amount : -amount);
                        if (balance < 0 && stock.balance >= 0) {
                            r.add(QUANTITY, stock.container + "/" + stock.unit,
                                    stock.closed ? "Contradiction" : "Check this",
                                    "Check the count in the " + stock.container, s, stock.history,
                                    "The recorded changes leave " + stock.balance + " before this removal of "
                                            + amount + ".",
                                    stock.closed ? "Which count should change?"
                                                 : "Was there a replenishment between these actions?",
                                    stock.closed
                                            ? "One explicitly bounded inventory and consecutive stated changes."
                                            : "An addition may have happened off page.",
                                    "");
                            if (stock.closed)
                                r.repairs.put(r.cards.getLast().key(),
                                        "If the opening count is correct, reduce this removal to " + stock.balance
                                                + " or fewer.");
                        }
                        stock.history.add(s);
                        stock = new Inventory(stock.container, stock.unit, stock.closed, balance, stock.history);
                    } else
                        stock = null;
                } else
                    stock = null;

                var next = transfer(s);
                var use = USE.matcher(clause);
                if (next != null) {
                    r.detected(PROP);
                    r.eligible(PROP);
                    if (handoff != null && handoff.object.equals(next.object))
                        r.compared(PROP, handoff.quote == selected);
                    handoff = next;
                } else if (use.matches()) {
                    r.detected(PROP);
                    String object = norm(use.group(2)), actor = use.group(1);
                    if (handoff != null && handoff.object.equals(object)) {
                        r.eligible(PROP);
                        r.compared(PROP, handoff.quote == selected);
                        if (!actor.equals(handoff.recipient)) {
                            var evidence = new ArrayList<Quote>();
                            evidence.add(handoff.quote);
                            if (handoff.quote == selected)
                                for (var candidate : transfers.getOrDefault(object, List.of()))
                                    if (candidate.quote != selected)
                                        evidence.add(candidate.quote);
                            boolean persist = carry && evidence.size() == 1;
                            r.add(PROP, object, "Check this", "Check who has the " + object, s, evidence,
                                    evidence.size() > 1 ? "Other handoffs with the same object wording have "
                                                    + "unresolved order or identity."
                                            : persist
                                            ? handoff.recipient + " would still hold the " + object
                                                    + " under the selected persistence assumption."
                                            : "The last stated handoff was from " + handoff.giver + " to "
                                                    + handoff.recipient + ". This use names " + actor + ".",
                                    "Is this the same object, and did it change hands again?",
                                    persist ? "Possession continues until another transfer."
                                            : "No continuing possession assumed.",
                                    "");
                        }
                    } else if (handoff == null)
                        archiveTransfers(r, s, actor, object, transfers);
                } else if (PLANNED.matcher(clause).matches()) {
                    r.detected(PROP);
                    r.resolved.add("A proposed handoff was left outside the possession sequence.");
                } else
                    handoff = null;

                var date = DATED.matcher(clause);
                var same = SAME.matcher(clause);
                if (date.matches()) {
                    r.detected(TIME);
                    try {
                        java.time.LocalTime.parse(date.group(1));
                        java.time.LocalDate.parse(date.group(2));
                        r.eligible(TIME);
                        instant = new Instant(date.group(4), s);
                    } catch (java.time.DateTimeException e) {
                        instant = null;
                    }
                } else if (same.matches() && instant != null) {
                    r.detected(TIME);
                    r.eligible(TIME);
                    r.compared(TIME);
                    if (!instant.city.equals(same.group(2)))
                        r.add(TIME, "simultaneous presence", "Check this",
                                "Check the two cities at the same instant", s, List.of(instant.quote),
                                "The preceding sentence places one person in " + instant.city
                                        + ". This sentence places the apparent same person in " + same.group(2)
                                        + ".",
                                "Is this a second person, a change of time, or an exception?",
                                "Same local subject and ordinary physical presence.", "");
                    instant = null;
                } else
                    instant = null;
                if (ASSUMED.matcher(clause).matches()) {
                    r.detected(ID);
                    belief = s;
                } else if (DENIAL.matcher(clause).matches()) {
                    r.detected(ID);
                    r.readings.putIfAbsent(ID,
                            new ContinuityReview.Reading(s,
                                    "This line uses the language of a kinship denial. On its own it establishes "
                                            + "neither the relationship nor who accepts the account."));
                    if (belief != null) {
                        r.eligible(ID);
                        r.compared(ID);
                        r.resolved.add(
                                "An assumed relationship is followed by a denial. Both remain accounts. See "
                                + belief.ref() + " and " + s.ref() + ".");
                    }
                    belief = null;
                } else
                    belief = null;
            }
        }
    }
    static void archiveTransfers(
            ContinuityReview r, Quote s, String actor, String object, Map<String, List<Transfer>> transfers) {
        // All matching archive statements are locators only. No date or identity follows from ranking.
        var matches = new ArrayList<Quote>();
        for (var t : transfers.getOrDefault(object, List.of()))
            if (actor.equals(t.giver))
                matches.add(t.quote);
        if (!matches.isEmpty()) {
            r.eligible(PROP);
            r.compared(PROP, true);
            r.add(PROP, object, "Check this", "Check which " + object + " appears here", s, matches,
                    "An independent passage describes the same object wording and giver. Its position in story "
                            + "time is unknown.",
                    "Is this the same handoff, and where does it fall relative to this use?",
                    "Matching wording alone establishes neither identity nor order.", "");
        }
    }
}
