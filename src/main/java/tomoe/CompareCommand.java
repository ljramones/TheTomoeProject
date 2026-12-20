package tomoe;

import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.List;

final class CompareCommand {
    private static final String USAGE = "Usage: java -jar target/tomoe.jar compare <project-A> <project-B>"
            + " [--format json] [--diff A:3 B:7]";

    static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            boolean json = false;
            String first = null, second = null;
            if (args.length < 3) throw new ScanFailure(USAGE);
            for (int i = 3; i < args.length; i++) {
                if (!json && args[i].equals("--format") && i + 1 < args.length && args[i + 1].equals("json")) {
                    json = true;
                    i++;
                } else if (first == null && args[i].equals("--diff") && i + 2 < args.length) {
                    first = args[++i];
                    second = args[++i];
                    if (!first.matches("[AB]:[1-9][0-9]*") || !second.matches("[AB]:[1-9][0-9]*") || first.equals(second)) {
                        throw new ScanFailure("Select two different file IDs for --diff, for example A:3 B:7.");
                    }
                } else throw new ScanFailure(USAGE);
            }
            var a = Extraction.load("A", args[1], null);
            var b = Extraction.load("B", args[2], a.packageKey());
            var sides = List.of(a.side(), b.side());
            var sources = new LinkedHashMap<String, Extraction.Source>();
            for (var side : sides) {
                for (var file : side.files()) sources.put(file.id(), file);
                for (var issue : side.issues()) err.println(side.label() + " " + Reports.warning(issue));
            }
            if (first != null) {
                var left = selected(first, a, b);
                var right = selected(second, a, b);
                var diff = PairDiff.of(first, left, second, right);
                if (json) Reports.json(new DiffReport(1, sides, diff), out);
                else CompareReports.diff(diff, sources, out);
            } else {
                var comparison = Comparison.of(a, b);
                if (json) Reports.json(comparison, out);
                else CompareReports.summary(comparison, sources, out);
            }
            if (out.checkError()) throw new ScanFailure("Failed to write the report.");
            return sides.stream().allMatch(s -> s.issues().isEmpty()) ? 0 : 1;
        } catch (ScanFailure e) {
            err.println("Error: " + Reports.display(e.getMessage()));
            return 2;
        }
    }

    private record DiffReport(int formatVersion, List<Extraction.Side> inputs, PairDiff diff) {}

    private static TextContent selected(String id, Extraction a, Extraction b) throws ScanFailure {
        var input = id.startsWith("A:") ? a : b;
        var text = input.documents().get(id);
        if (text == null) throw new ScanFailure("No extracted text for report ID " + id + ".");
        return text;
    }
}
