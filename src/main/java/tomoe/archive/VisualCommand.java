package tomoe.archive;

import java.io.PrintStream;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.VisualBook.*;
import static tomoe.archive.GraphStore.need;

public final class VisualCommand {
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            require(args.length >= 3, "Use visual COMMAND WORKSPACE [arguments].");
            Path root = Database.safePath(Path.of(args[2]).toAbsolutePath());
            require(Files.isDirectory(root), "Choose an existing workspace.");
            String op = args[1];
            var p = List.of(args).subList(3, args.length);
            int count = switch (op) {
                case "validate" -> 0;
                case "find", "cite", "propose", "sheet", "approve", "revoke", "impact", "author" -> 1;
                case "release", "withdraw", "replay" -> 2;
                case "director" -> 3;
                default -> throw new IllegalArgumentException("Unknown visual command.");
            };
            require(p.size() == count, "Incorrect visual command arguments.");
            try (var channel = FileChannel.open(Database.safePath(root.resolve(".visual.lock")),
                         StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    var lock = channel.lock();
                    var b = new VisualBook(root, op.equals("replay") ? read(Path.of(p.getFirst())) : null)) {
                Object result = switch (op) {
                    case "find" -> b.find(p.getFirst());
                    case "cite" -> b.resolve(p.getFirst());
                    case "sheet" -> {
                        var s = read(Path.of(p.getFirst()));
                        b.checkSheet(s);
                        String id = need(s, "id");
                        require(!b.sheets.containsKey(id), "Sheet already exists.");
                        b.catalog.getAsJsonArray("sheets").add(s);
                        save(root.resolve("book.json"), b.catalog);
                        yield "Sheet created.";
                    }
                    case "propose" -> b.propose(read(Path.of(p.getFirst())));
                    case "approve" -> {
                        b.approve(p.getFirst());
                        yield "Revision approved for author use.";
                    }
                    case "revoke" -> {
                        String id = key(p.getFirst());
                        require(!b.active(id).isEmpty(), "Unknown approval.");
                        b.approvals.remove(id);
                        b.clearGrants(id);
                        b.commit("revoke", id);
                        yield "Approval reversed.";
                    }
                    case "release" -> {
                        b.release(p.getFirst(), p.get(1));
                        yield "Revision released at this placement.";
                    }
                    case "withdraw" -> {
                        var grants = b.releases.getAsJsonObject(p.get(1));
                        require(grants != null && grants.has(p.getFirst()), "No matching release.");
                        grants.remove(p.getFirst());
                        b.commit("withdraw " + p.get(1), p.getFirst());
                        yield "Release withdrawn.";
                    }
                    case "impact" -> b.impact(p.getFirst());
                    case "validate" -> {
                        var issues = new LinkedHashMap<String, String>();
                        for (String id : b.versions.keySet())
                            for (int i = 1; i <= b.versions.getAsJsonArray(id).size(); i++) {
                                String r = id + "@" + i;
                                String why = b.problem(r);
                                if (!why.isEmpty())
                                    issues.put(r, why);
                            }
                        yield fields("designs", b.versions.size(), "review", issues, "releasesNeedingReview",
                                b.staleGrants());
                    }
                    default -> {
                        boolean director = op.equals("director");
                        if (director)
                            require(Set.of("minimal", "illustrated").contains(p.get(1)),
                                    "Select minimal or illustrated.");
                        String name = key(p.getLast());
                        Path dest = root.resolve(name);
                        require(!Files.exists(dest, LinkOption.NOFOLLOW_LINKS),
                                "Choose a fresh output directory.");
                        Path stage = Files.createTempDirectory(root, ".edition-");
                        try {
                            var edition = new VisualEdition(b, stage);
                            if (director)
                                edition.restricted(p.getFirst(), p.get(1).equals("illustrated"));
                            else
                                edition.author();
                            if (op.equals("replay"))
                                require(read(stage.resolve("manifest.json"))
                                                .equals(read(Path.of(p.getFirst()))),
                                        "Original edition inputs or renderer differ.");
                            b.scope.current();
                            Files.move(stage, dest);
                        } finally {
                            if (Files.exists(stage))
                                try (var children = Files.walk(stage)) {
                                    for (Path f : children.sorted(Comparator.reverseOrder()).toList())
                                        Files.delete(f);
                                }
                        }
                        yield "Edition ready.";
                    }
                };
                b.scope.current();
                out.println(result instanceof String s ? s : JSON.toJson(result));
                return 0;
            }
        } catch (Exception ex) {
            err.println(ex.getClass() == IllegalArgumentException.class ? ex.getMessage()
                                                                        : "Visual book unavailable. Check the "
                                                                          + "workspace, pinned snapshot and "
                                                                          + "inputs.");
            return 2;
        }
    }
}
