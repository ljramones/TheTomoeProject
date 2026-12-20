package tomoe;

import com.github.difflib.DiffUtils;
import com.github.difflib.algorithm.myers.MyersDiffWithLinearSpace;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

record PairDiff(String firstId, String secondId, List<Common> common, List<Change> changes) {
    record Common(int firstStart, int secondStart, int paragraphs) {}
    record Wording(String firstOnly, String secondOnly) {}
    record Change(int firstStart, List<String> firstParagraphs, int secondStart,
                  List<String> secondParagraphs, List<Wording> wording) {}

    private static final Pattern TOKENS = Pattern.compile("(?U)\\s*\\S+|\\s+");

    static PairDiff of(String firstId, TextContent first, String secondId, TextContent second) {
        var a = first.linesWithEndings();
        var b = second.linesWithEndings();
        var patch = DiffUtils.diff(a, b, new MyersDiffWithLinearSpace<>());
        var common = new ArrayList<Common>();
        var changes = new ArrayList<Change>();
        int i = 0, j = 0;
        for (var delta : patch.getDeltas()) {
            var left = delta.getSource();
            var right = delta.getTarget();
            if (left.getPosition() > i) common.add(new Common(i + 1, j + 1, left.getPosition() - i));
            i = left.getPosition() + left.size();
            j = right.getPosition() + right.size();
        }
        if (i < a.size()) common.add(new Common(i + 1, j + 1, a.size() - i));
        // Linear-space Myers may represent a replacement as adjacent inserts and deletes.
        // The gaps between equal runs give one neutral, two-sided change for each replacement.
        i = 0;
        j = 0;
        for (var block : common) {
            int startA = block.firstStart() - 1, startB = block.secondStart() - 1;
            if (startA > i || startB > j) changes.add(change(a, b, i, startA, j, startB));
            i = startA + block.paragraphs();
            j = startB + block.paragraphs();
        }
        if (i < a.size() || j < b.size()) changes.add(change(a, b, i, a.size(), j, b.size()));
        return new PairDiff(firstId, secondId, common, changes);
    }

    private static Change change(List<String> a, List<String> b, int i, int endA, int j, int endB) {
        var left = a.subList(i, endA);
        var right = b.subList(j, endB);
        var wording = new ArrayList<Wording>();
        if (left.size() == 1 && right.size() == 1) {
            var patch = DiffUtils.diff(tokens(left.getFirst()), tokens(right.getFirst()), new MyersDiffWithLinearSpace<>());
            for (var part : patch.getDeltas()) {
                wording.add(new Wording(String.join("", part.getSource().getLines()),
                        String.join("", part.getTarget().getLines())));
            }
        }
        return new Change(i + 1, left, j + 1, right, wording);
    }

    private static List<String> tokens(String text) {
        return TOKENS.matcher(text).results().map(MatchResult::group).toList();
    }
}
