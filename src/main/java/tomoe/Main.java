package tomoe;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class Main {
    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "true");
        var out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        var err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        System.exit(run(args, out, err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length > 0 && args[0].equals("direction")) return tomoe.archive.DirectionCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("screenplay")) return tomoe.archive.ScreenplayCommand.run(args, System.in, out, err);
        if (args.length > 0 && args[0].equals("visual")) return tomoe.archive.VisualCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("studio")) return tomoe.archive.CreativeStudio.run(args, System.in, out, err);
        if (args.length > 0 && args[0].equals("reader")) return tomoe.archive.ChapterReader.run(args, System.in, out, err);
        if (args.length > 0 && args[0].equals("mcp")) return tomoe.archive.McpStdio.run(args, System.in, out, err);
        if (args.length > 0 && args[0].equals("editorial")) return tomoe.archive.EditorialCommand.run(args,out,err);
        if (args.length > 0 && args[0].equals("continuity")) return tomoe.archive.ContinuityCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("focus")) return tomoe.archive.FocusCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("narrative")) return tomoe.archive.NarrativeCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("graph")) return tomoe.archive.GraphCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("lore")) return tomoe.archive.LoreCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("archive")) return tomoe.archive.ArchiveCommand.run(args, out, err);
        if (args.length > 0 && args[0].equals("compare")) return CompareCommand.run(args, out, err);
        boolean json = args.length == 4 && args[2].equals("--format") && args[3].equals("json");
        if ((args.length != 2 && !json) || !args[0].equals("inventory")) {
            err.println("Usage: java -jar target/tomoe.jar inventory <project.scriv|binder.scrivx> [--format json]");
            return 2;
        }
        try {
            var inventory = ScrivenerReader.read(Path.of(args[1]));
            if (json) Reports.json(inventory, out);
            else Reports.tree(inventory, out);
            for (var issue : inventory.issues()) err.println(Reports.warning(issue));
            if (out.checkError()) {
                err.println("Failed to write the report.");
                return 2;
            }
            return inventory.issues().isEmpty() ? 0 : 1;
        } catch (InvalidPathException e) {
            err.println("Invalid project path.");
        } catch (ScanFailure e) {
            err.println("Error: " + Reports.display(e.getMessage()));
        }
        return 2;
    }
}
