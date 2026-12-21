package tomoe.archive;

import com.google.gson.*;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.McpScope.check;
import static tomoe.archive.GraphStore.need;

/** Discovery and validation share the same closed parameter definitions. */
final class McpCatalog {
    final Set<String> caps;
    final int maxPage, maxTokens, neighbors;
    final boolean director;
    final Map<String, McpSchema.Tool> tools = new LinkedHashMap<>();
    McpCatalog(McpScope s) {
        this(s.caps, s.maxPage, s.maxTokens, s.neighbors, s.director);
        add("status", "Discover granted projects, review and placement handles, and limitations.", "", "");
        add("search", "Find grouped paragraph locators within the granted sources. Default is 005 ranking.",
                "query", "query mode project branch role limit cursor");
        add("passage", "Read the exact cited wording, with optional neighbors and complete table context.",
                "reference", "reference neighbors");
        add("context", "Build a deterministic evidence packet with an exact local Burr token count.", "query",
                "query project branch role tokens");
        add("graph",
                "Look up a mention, follow relations or a two-hop path, inspect the timeline, or query "
                        + "possession at an event.",
                "operation", "operation text mention to at carry boundary limit cursor");
        add("narrative",
                s.director ? "Read only the approved screen wording at the fixed cutoff."
                           : "Inspect a registered perspective or first disclosure at a granted placement.",
                s.director ? "" : "placement view",
                s.director ? "" : "placement view character boundary limit cursor");
        add("review",
                "Read a saved review with coverage and the first external draft passage reference, or inspect a finding, reading, or "
                        + "its evidence.",
                "review", "review view reading filter handle limit cursor");
    }
    private McpCatalog(Set<String> caps, int maxPage, int maxTokens, int neighbors, boolean director) {
        this.caps = caps;
        this.maxPage = maxPage;
        this.maxTokens = maxTokens;
        this.neighbors = neighbors;
        this.director = director;
    }
    McpCatalog(boolean exactTokenizer) {
        this(exactTokenizer ? Set.of("status","search","passage","context") : Set.of("status","search","passage"),
                8, 2000, 0, false);
        add("status", "List the two chapter labels in reading order and their boundary references.", "", "");
        add("search", "Find compact locators in the two chapters. Continue with nextOffset and identical arguments.",
                "query", "query chapter limit offset");
        add("passage", "Read one cited part exactly as selected.", "reference", "reference");
        add("context", "Return a strictly budgeted Burr evidence packet from the selected chapters.", "query", "query chapter tokens");
    }
    static List<String> words(String text) {
        return text.isEmpty() ? List.of() : List.of(text.split(" "));
    }
    void add(String name, String desc, String required, String allowed) {
        if (!caps.contains(name))
            return;
        var props = new LinkedHashMap<String, Object>();
        for (String k : words(allowed)) {
            Object prop = switch (k) {
                case "offset" -> number(0, 100000);
                case "limit" -> number(1, maxPage);
                case "tokens" -> number(1, maxTokens);
                case "neighbors" -> number(0, neighbors);
                case "carry" -> Map.of("type", "boolean");
                case "mode" -> enumeration("literal ranked");
                case "boundary" -> enumeration("before after");
                case "reading" -> enumeration("P F draft");
                case "view" ->
                    enumeration(name.equals("review") ? "summary finding leads evidence"
                                                      : "author audience character first");
                case "operation" -> enumeration("lookup relations path timeline state");
                default ->
                    fields("type", "string", "minLength", 1, "maxLength",
                            k.equals("query") || k.equals("filter") ? 512 : 128);
            };
            props.put(k, prop);
        }
        var schema = new McpSchema.JsonSchema("object", props, words(required), false, null, null);
        tools.put("tomoe_" + name,
                new McpSchema.Tool("tomoe_" + name, null, desc, schema, Map.of("type", "object"),
                        new McpSchema.ToolAnnotations(null, true, false, true, false, null), null));
    }
    static Map<String, Object> number(int low, int high) {
        return fields("type", "integer", "minimum", low, "maximum", high);
    }
    static Map<String, Object> enumeration(String values) {
        return fields("type", "string", "enum", words(values));
    }
    String validate(String name, JsonObject args) {
        var tool = tools.get(name);
        check(tool != null);
        var schema = tool.inputSchema();
        check(schema.properties().keySet().containsAll(args.keySet())
                && args.keySet().containsAll(schema.required()));
        for (var e : args.entrySet()) {
            var p = McpScope.obj(schema.properties().get(e.getKey()));
            check(e.getValue().isJsonPrimitive());
            var v = e.getValue().getAsJsonPrimitive();
            switch (need(p, "type")) {
                case "integer" -> {
                    check(v.isNumber());
                    int n = v.getAsBigDecimal().intValueExact();
                    check(n >= p.get("minimum").getAsInt() && n <= p.get("maximum").getAsInt());
                }
                case "boolean" -> check(v.isBoolean());
                case "string" -> {
                    check(v.isString() && !v.getAsString().isBlank()
                            && v.getAsString().length()
                                    <= (p.has("maxLength") ? p.get("maxLength").getAsInt() : 32));
                    if (p.has("enum"))
                        check(p.getAsJsonArray("enum").contains(v));
                }
                default -> throw new IllegalArgumentException();
            }
        }
        String toolName = name.substring(6);
        if (toolName.equals("graph"))
            variants(args, "operation",
                    Map.of("lookup", "text limit cursor", "relations", "mention limit cursor", "timeline",
                            "limit cursor", "state", "mention at carry boundary", "path",
                            "mention to at limit cursor"),
                    "operation");
        if (toolName.equals("review"))
            variants(args, "view",
                    Map.of("summary", "limit cursor", "finding", "handle", "leads", "reading filter limit cursor",
                            "evidence", "reading handle"),
                    "review view");
        if (toolName.equals("narrative") && !director)
            check(!args.has("character") || "character".equals(need(args, "view")));
        return toolName;
    }
    static void variants(JsonObject q, String selector, Map<String, String> allowed, String common) {
        String variant = q.has(selector) ? need(q, selector) : "summary";
        var keys = new HashSet<>(words(common));
        keys.addAll(words(allowed.get(variant)));
        check(keys.containsAll(q.keySet()));
    }
}
