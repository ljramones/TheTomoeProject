package tomoe.archive;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import static tomoe.archive.VisualBook.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.Database.*;

final class VisualEdition {
    final VisualBook b;
    final Path out;
    VisualEdition(VisualBook book, Path dir) {
        b = book;
        out = dir;
    }
    static String e(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
    static String link(String url, String text) {
        return "<a href=\"" + e(url) + "\">" + e(text) + "</a>";
    }
    static String label(String s) {
        return "<div class=label>" + e(s) + "</div>";
    }
    static String chip(String hex) {
        return hex.isEmpty() ? "" : "<span class=chip style=\"background:" + e(hex) + "\"></span>";
    }
    static String img(String path, String alt) {
        return "<img src=\"" + e(path) + "\" alt=\"" + e(alt) + "\">";
    }
    static String plate(String path, String cap) {
        return "<figure class=plate>" + img(path, cap) + "<figcaption>" + e(cap) + "</figcaption></figure>";
    }
    static String page(String title, String body) {
        return "<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport "
               + "content='width=device-width,initial-scale=1'><meta http-equiv=Content-Security-Policy "
               + "content=\"default-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self'; base-uri "
               + "'none'; form-action 'none'\"><title>"
                + e(title) + "</title><link rel=stylesheet href=book.css><body>" + body + "</body></html>";
    }
    String authorHead() {
        return "<a class=skip href='#main'>Skip to content</a><header class=mast><div><a class=brand "
               + "href=index.html><b aria-hidden=true>≈</b>"
                + e(need(b.catalog, "title")) + "</a><nav aria-label='Book navigation'>"
                + link("index.html", "Scene studies") + link("sheets.html", "Design sheets")
                + link("notes.html", "Evidence & decisions")
                + "</nav><small>Author edition</small></div></header><main id=main>";
    }
    String heading(String section, String title) {
        return "<header class=heading><div class=eyebrow>" + e(section) + "</div><h1>" + e(title)
                + "</h1></header>";
    }
    void write(String name, String text) throws Exception {
        Files.writeString(out.resolve(name), text, StandardOpenOption.CREATE_NEW);
    }
    String sceneFile(String id) {
        return id.equals(need(b.catalog, "opening")) ? "index.html" : "scene-" + key(id) + ".html";
    }
    String anchor(String rev) {
        return rev.replace('@', '-');
    }
    static String stateName(String layer) {
        return switch (layer) {
            case "evidence" -> "Literary evidence";
            case "choice" -> "Artistic choice";
            case "state" -> "Scene state";
            case "interpretation" -> "Interpretation";
            default -> "Screen permission";
        };
    }
    String detailsLink(String rev) {
        return link("notes.html#" + anchor(rev), "Evidence & decision");
    }
    String figure(JsonObject d, String rev) throws Exception {
        if (d.has("asset")) {
            var a = d.getAsJsonObject("asset");
            if (!strings(a, "uses").contains("author") || !b.problem(rev).isEmpty()
                    || !rev.equals(b.active(need(d, "id"))))
                return "";
            String file = "study-" + anchor(rev) + ".png";
            if (!Files.exists(out.resolve(file)))
                ImageIO.write(VisualArt.image(b.root, b.catalog, a), "png", out.resolve(file).toFile());
            return img(file, need(d, "value"));
        }
        return d.has("art") ? img(need(d, "art") + ".svg", need(d, "value")) : "";
    }
    void author() throws Exception {
        VisualArt.resource("book.css", out.resolve("book.css"));
        for (String art : VisualArt.TYPES) VisualArt.resource(art + ".svg", out.resolve(art + ".svg"));
        var notes = new StringBuilder(authorHead() + heading("Author's notebook", "Evidence & decisions"));
        for (String id : b.versions.keySet()) {
            var list = b.versions.getAsJsonArray(id);
            for (int i = list.size(); i > 0; i--) {
                String rev = id + "@" + i;
                var d = b.revision(rev);
                String warning = b.problem(rev);
                notes.append("<section class=entry id='" + anchor(rev) + "'>"
                        + label(stateName(need(d, "layer")) + " · Revision " + i + " · " + status(rev)) + "<h2>"
                        + e(need(d, "value")) + "</h2>" + chip(opt(d, "hex")) + e(opt(d, "hex")) + "<p>"
                        + e(need(d, "rationale")) + "</p>");
                if (!warning.isEmpty())
                    notes.append("<p class=alert>" + e(warning) + "</p>");
                for (var c : NarrativeBook.objects(d, "evidence")) {
                    notes.append("<blockquote class=source>" + e(need(c, "quote"))
                            + "</blockquote><p class=proof>"
                            + e(need(c, "project") + " · " + need(c, "title") + " · " + need(c, "branch")
                                    + " · " + need(c, "role")
                                    + (strings(c, "labels").isEmpty()
                                                    ? ""
                                                    : " · " + String.join(", ", strings(c, "labels")))
                                    + " · paragraph " + need(c, "ref").split(":p")[1])
                            + "</p>");
                }
                if (d.has("asset")) {
                    var a = d.getAsJsonObject("asset");
                    notes.append(
                            "<p>Artwork · " + e(need(a, "provenance")) + " " + e(opt(a, "creator")) + "</p>");
                }
                if (i > 1) {
                    var old = list.get(i - 2).getAsJsonObject();
                    notes.append("<p>Previous study · " + chip(opt(old, "hex"))
                            + e(need(old, "value") + " " + opt(old, "hex")) + "</p>");
                }
                for (String dep : strings(d, "depends"))
                    if (!b.active(dep).isEmpty())
                        notes.append("<p>"
                                + link("#" + anchor(b.active(dep)),
                                        "Supporting decision · " + need(b.revision(b.active(dep)), "value"))
                                + "</p>");
                if (d.has("reason"))
                    notes.append("<p>Adaptation decision · " + e(need(d, "reason")) + "</p>");
                notes.append("</section>");
            }
        }
        write("notes.html", page("Evidence & decisions", notes + "</main>"));
        var index = new StringBuilder(
                authorHead() + heading("Field reference", "Design sheets") + "<div class=strip>");
        for (var sheet : b.sheets.values()) {
            String id = need(sheet, "id"), name = need(sheet, "name"), kind = need(sheet, "kind");
            var body = new StringBuilder(authorHead() + heading(kind + " sheet", name));
            String first = "";
            for (String design : b.versions.keySet()) {
                var list = b.versions.getAsJsonArray(design);
                for (int i = list.size(); i > 0; i--) {
                    String r = design + "@" + i;
                    var d = b.revision(r);
                    if (!id.equals(need(d, "sheet")))
                        continue;
                    String art = figure(d, r);
                    if (first.isEmpty() && !art.isEmpty())
                        first = art;
                    body.append("<section class=entry>" + label(stateName(need(d, "layer")) + " · " + status(r))
                            + "<h3>" + chip(opt(d, "hex")) + e(need(d, "value")) + "</h3>");
                    if (!art.isEmpty())
                        body.append("<figure class=plate style='max-width:620px'>" + art
                                + "<figcaption>Illustrative design study</figcaption></figure>");
                    body.append("<p>" + e(need(d, "rationale")) + "</p>"
                            + (d.has("period") ? "<p>Period · " + e(need(d, "period")) + "</p>" : "")
                            + detailsLink(r) + "</section>");
                }
            }
            index.append("<article class=tile>" + first + label(kind) + "<h3>"
                    + link("sheet-" + id + ".html", name) + "</h3></article>");
            write("sheet-" + id + ".html", page(name, body + "</main>"));
        }
        write("sheets.html", page("Design sheets", index + "</div></main>"));
        for (var s : b.scenes.values()) authorScene(s);
        var files = new TreeMap<String, String>();
        try (var stream = Files.list(out)) {
            for (Path f : stream.toList()) files.put(f.getFileName().toString(), EditorialPacket.fileHash(f));
        }
        save(out.resolve("manifest.json"),
                obj(fields("version", 1, "snapshot", b.scope.digest, "projects", b.scope.projects, "catalog",
                        b.catalog, "history", b.history, "files", files)));
    }
    String status(String rev) {
        String id = rev.split("@")[0];
        if (rev.equals(b.active(id)))
            return b.problem(rev).isEmpty() ? "Approved" : "Needs review";
        for (var a : NarrativeBook.objects(b.history, "actions"))
            if ("approve".equals(need(a, "action")) && rev.equals(need(a, "target")))
                return "Superseded";
        return "Proposed";
    }
    void authorScene(JsonObject s) throws Exception {
        String name = need(s, "name");
        var body = new StringBuilder(authorHead()
                + heading(need(s, "period") + " / "
                                + (s.has("tellingLabel") ? need(s, "tellingLabel") : "Scene study"),
                        name));
        body.append("<nav class=tabs aria-label='Telling and moment'>");
        for (var v : b.scenes.values())
            body.append("<a href='" + sceneFile(need(v, "id")) + "' " + (v == s ? "aria-current=page" : "")
                    + ">" + e(need(v, "tab")) + "</a>");
        body.append("</nav>");
        JsonObject beat = null;
        try {
            beat = b.beat(s);
        } catch (IllegalArgumentException ex) {
            body.append("<p class=alert>This beat is absent from the selected telling.</p>");
        }
        var entries = new LinkedHashSet<String>();
        var conflicts = new ArrayList<String>();
        var pending = new ArrayList<String>();
        if (beat != null)
            for (String id : strings(s, "uses")) {
                if (!b.versions.has(id))
                    continue;
                String r = b.active(id);
                if (r.isEmpty()) {
                    pending.add(id + "@" + b.versions.getAsJsonArray(id).size());
                    continue;
                }
                var d = b.revision(r);
                var matches = b.variants(s, need(d, "sheet"), need(d, "feature"), beat);
                if (matches.size() > 1)
                    for (String m : matches)
                        if (!conflicts.contains(m))
                            conflicts.add(m);
                entries.addAll(matches);
            }
        String hero = "", hex = "", swatch = "";
        for (String r : entries) {
            var d = b.revision(r);
            if (d.has("art") && hero.isEmpty())
                hero = need(d, "art");
            if (d.has("hex") && !conflicts.contains(r)) {
                hex = need(d, "hex");
                swatch = need(d, "value");
            }
        }
        body.append("<div class=spread><div>");
        if (!hero.isEmpty())
            body.append(plate(hero + ".svg", "Illustrative study · " + name));
        for (String r : entries)
            if (b.revision(r).has("asset")) {
                String study = figure(b.revision(r), r);
                if (!study.isEmpty())
                    body.append("<figure class=plate style='max-width:360px'>" + study
                            + "<figcaption>Approved author study</figcaption></figure>");
            }
        var lines = beat == null ? List.<String>of() : b.directions(s);
        if (!lines.isEmpty())
            body.append("<div class=brief>" + label("Approved framing") + "<blockquote>"
                    + e(String.join(" ", lines)) + "</blockquote></div>");
        body.append("</div><aside>");
        if (!hex.isEmpty())
            body.append("<div class=panel>" + label("Costume · production swatch") + "<h3>" + chip(hex)
                    + e(swatch) + "</h3><p class=art-note>" + e(hex) + " · Artistic choice</p></div>");
        for (String r : entries)
            if ("layout".equals(opt(b.revision(r), "art"))) {
                body.append(plate("layout.svg", "Proposed ferry layout"));
                break;
            }
        if (!pending.isEmpty() || !conflicts.isEmpty()) {
            body.append("<div class=panel>" + label("Decision needed"));
            for (String r : pending)
                body.append("<p>" + link("notes.html#" + anchor(r), need(b.revision(r), "value")) + "</p>");
            for (String r : conflicts)
                body.append("<p>Equally applicable · "
                        + link("notes.html#" + anchor(r), need(b.revision(r), "value")) + "</p>");
            body.append("</div>");
        }
        body.append("</aside></div><h2>Scene notes</h2><div class=strip>");
        for (String r : entries) {
            var d = b.revision(r);
            String warning = b.problem(r);
            body.append("<article class=tile>" + label(stateName(need(d, "layer"))) + "<h3>"
                    + e(need(d, "value")) + "</h3><p>" + e(need(d, "rationale")) + "</p>"
                    + (warning.isEmpty() ? "" : "<p class=alert>" + e(warning) + "</p>") + detailsLink(r)
                    + "</article>");
        }
        write(sceneFile(need(s, "id")), page(name, body + "</div></main>"));
    }
    void restricted(String sceneId, boolean illustrated) throws Exception {
        var s = b.scene(sceneId);
        b.beat(s);
        List<String> lines = b.directions(s);
        var details = new ArrayList<Object>();
        var questions = new ArrayList<Object>();
        // Begin with this placement's positive grants; never enumerate private designs in the output.
        if (illustrated && b.releases.has(sceneId)) {
            var grants = b.releases.getAsJsonObject(sceneId);
            for (String id : new TreeSet<>(grants.keySet())) {
                var grant = grants.getAsJsonObject(id);
                String rev = need(grant, "revision");
                if (!b.grantCurrent(grant, s))
                    continue;
                var d = b.revision(rev);
                var item =
                        fields("appearance", need(d, "value"), "revision", Integer.parseInt(rev.split("@")[1]));
                if (d.has("hex"))
                    item.put("swatch", need(d, "hex"));
                String stem = "plate-" + (details.size() + questions.size() + 1);
                if (d.has("asset")) {
                    var image = VisualArt.image(b.root, b.catalog, d.getAsJsonObject("asset"));
                    ImageIO.write(image, "png", out.resolve(stem + ".png").toFile());
                    item.put("image", stem + ".png");
                } else if (d.has("art")) {
                    VisualArt.resource(need(d, "art") + ".svg", out.resolve(stem + ".svg"));
                    item.put("image", stem + ".svg");
                }
                if ("state".equals(need(d, "feature")))
                    item.put("state", item.remove("appearance"));
                if ("question".equals(need(d, "feature")))
                    item.put("question", item.remove("appearance"));
                var signature = new LinkedHashMap<>(item);
                signature.remove("image");
                if (item.containsKey("image"))
                    signature.put(
                            "pixels", EditorialPacket.fileHash(out.resolve(item.get("image").toString())));
                item.put("designRevision", "v-" + hash(signature).substring(0, 16));
                if (item.containsKey("question"))
                    questions.add(item);
                else
                    details.add(item);
            }
        }
        var projection =
                obj(fields("version", 1, "framing", lines, "designs", details, "questions", questions));
        save(out.resolve("scene.json"), projection);
        renderCard(projection);
    }
    void renderCard(JsonObject card) throws Exception {
        var lines = strings(card, "framing");
        var designs = NarrativeBook.objects(card, "designs");
        String text = String.join("\n", lines);
        var body = new StringBuilder("<main class=frame>");
        var cards = new ArrayList<>(designs);
        cards.addAll(NarrativeBook.objects(card, "questions"));
        if (cards.isEmpty())
            body.append("<div class=solo>"
                    + e(text.isEmpty() ? "No approved screen detail at this cutoff." : text) + "</div>");
        else {
            body.append(heading("Visual direction", "Scene card") + "<div class=brief>" + label("Framing")
                    + "<blockquote>" + e(text) + "</blockquote></div><div class=strip>");
            for (var d : cards) {
                String wording = need(d,
                        d.has("question")        ? "question"
                                : d.has("state") ? "state"
                                                 : "appearance");
                String caption = wording + " · version " + d.get("revision")
                        + (d.has("swatch") ? " · " + need(d, "swatch") : "");
                text += "\n" + caption + " (" + need(d, "designRevision") + ")"
                        + (d.has("image") ? " [" + need(d, "image") + "]" : "");
                body.append("<figure class='tile screen-detail' data-revision='" + need(d, "designRevision")
                        + "'>" + (d.has("image") ? img(need(d, "image"), wording) : "") + "<figcaption>"
                        + chip(opt(d, "swatch")) + e(caption) + "</figcaption></figure>");
            }
            body.append("</div>");
        }
        write("scene.txt", text.strip() + "\n");
        VisualArt.resource("book.css", out.resolve("book.css"));
        write("index.html", page("Scene card", body + "</main>"));
    }
}
