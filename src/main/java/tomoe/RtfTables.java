package tomoe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Validates complex row definitions independently of font decoding. Later rows may extend earlier anchors. */
final class RtfTables {
    private static final int MAX_DEPTH = 16, MAX_COLUMNS = 2048, MAX_EVENTS = 100_000;
    private final StringBuilder rtf;
    private final Container root = new Container();
    private final List<Row> stack = new ArrayList<>();
    private final List<Event> events = new ArrayList<>();
    private final List<Cell> verticalStarts = new ArrayList<>();
    private int level = 1;
    private boolean properties, afterNested, inTableParagraph;

    RtfTables(StringBuilder rtf) {
        this.rtf = rtf;
    }

    private static class Container {
        int tables;
        Table last;
    }
    private static final class Table {
        final int number;
        int rows, columns;
        Map<Edges, Cell> above = Map.of();
        Table(int number) {
            this.number = number;
        }
    }
    private record Edges(int left, int right) {}
    private record Definition(int right, int horizontal, int vertical) {}
    private static final class Row {
        final Cell parent;
        Table table;
        int number;
        final List<Cell> cells = new ArrayList<>();
        final List<Definition> defs = new ArrayList<>();
        Cell current;
        int horizontal, vertical, left;
        boolean defined, trailing;
        List<Definition> leading;
        int leadingLeft;
        Row(Table table, Cell parent) {
            this.table = table;
            this.parent = parent;
        }
    }
    private static final class Cell extends Container {
        final Row row;
        final int col;
        int height = 1, width = 1;
        Cell anchor;
        boolean child;
        Cell(Row row, int col) {
            this.row = row;
            this.col = col;
        }

        String address() {
            String path = row.parent == null ? "" : row.parent.address() + "/";
            String own = row.table.number + ":" + row.number + "," + col;
            if (anchor != null)
                own += ">" + anchor.row.number + "," + anchor.col;
            else if (width != 1 || height != 1)
                own += "@" + height + "," + width;
            return path + own;
        }
    }
    private enum Kind { OPEN, CLOSE, END_ROW }
    private record Event(Kind kind, Cell cell) {}

    private static ScanFailure bad(String reason) {
        return new TextExtractor.Unsupported(reason);
    }
    private void event(Kind kind, Cell cell) throws ScanFailure {
        if (events.size() >= MAX_EVENTS) throw bad("Complex table event limit exceeded.");
        events.add(new Event(kind, cell));
        rtf.append("\\u-560 "); // replaced after Swing decodes all text and Unicode fallback
    }
    private Row row() {
        return stack.getLast();
    }
    private Cell cell() throws ScanFailure {
        Row r = row();
        if (r.current == null) {
            if (r.cells.size() >= MAX_COLUMNS || (r.defined && r.cells.size() >= r.defs.size()))
                throw bad("Cell outside the declared table columns.");
            r.current = new Cell(r, r.cells.size() + 1);
            r.cells.add(r.current);
            event(Kind.OPEN, r.current);
        }
        return r.current;
    }
    private void start(int depth) throws ScanFailure {
        if (depth != stack.size() + 1 || depth > MAX_DEPTH)
            throw bad("Nested table depth is inconsistent or excessive.");
        Cell parent = stack.isEmpty() ? null : cell();
        Container owner = parent == null ? root : parent;
        if (parent != null) parent.child = true;
        if (owner.last == null) owner.last = new Table(++owner.tables);
        stack.add(new Row(owner.last, parent));
    }

    void visible() throws ScanFailure {
        afterNested = false;
        if (properties) throw bad("Visible text inside nested table properties.");
        if (level > stack.size() && level > 1) start(level); // definitions may follow nested text
        if (stack.isEmpty() && inTableParagraph) throw bad("Table paragraph without a row definition.");
        if (!stack.isEmpty() && level != stack.size()) throw bad("Paragraph does not identify its enclosing row.");
        if (stack.isEmpty())
            root.last = null;
        else
            cell().last = null;
    }

    void beginProperties() throws ScanFailure {
        if (properties || stack.size() < 2) throw bad("Nested table properties without a child row.");
        properties = true;
    }
    void endProperties() throws ScanFailure {
        if (properties) throw bad("Nested table properties missing a row terminator.");
    }
    boolean maySkipFallback() {
        return afterNested;
    }

    boolean control(String word, String arg, boolean hidden) throws ScanFailure {
        switch (word) {
            case "itap" -> {
                level = RtfRecovery.number(arg);
                if (level < 0 || level > MAX_DEPTH) throw bad("Nested table depth is inconsistent or excessive.");
            }
            case "intbl" -> inTableParagraph = !"0".equals(arg);
            case "pard" -> {
                inTableParagraph = false;
                return false; // retain ordinary paragraph formatting
            }
            case "trowd" -> {
                afterNested = false;
                if (hidden) throw bad("Hidden table row definition.");
                if (!properties) start(Math.max(1, level));
                Row r = row();
                if (r.trailing) throw bad("Duplicate nested row properties.");
                if (properties) {
                    r.trailing = true;
                    if (r.defined) {
                        r.leading = List.copyOf(r.defs);
                        r.leadingLeft = r.left;
                        r.defs.clear();
                    }
                }
                r.defined = true;
                r.left = 0;
            }
            case "trleft", "clmgf", "clmrg", "clvmgf", "clvmrg", "cellx" -> {
                if (stack.isEmpty() || !row().defined)
                    throw bad("Merged cell or column outside a row definition.");
                Row r = row();
                if ((!r.trailing && !r.cells.isEmpty()) || hidden)
                    throw bad("Table properties inside visible cells.");
                switch (word) {
                    case "trleft" -> r.left = RtfRecovery.number(arg);
                    case "cellx" -> {
                        int edge = RtfRecovery.number(arg);
                        int previous = r.defs.isEmpty() ? r.left : r.defs.getLast().right;
                        if (r.defs.size() >= MAX_COLUMNS || edge <= previous)
                            throw bad("Invalid table column boundaries.");
                        r.defs.add(new Definition(edge, r.horizontal, r.vertical));
                        r.horizontal = r.vertical = 0;
                    }
                    case "clmgf", "clmrg" -> {
                        if (r.horizontal != 0) throw bad("Conflicting horizontal merge flags.");
                        r.horizontal = word.equals("clmgf") ? 1 : -1;
                    }
                    default -> {
                        if (r.vertical != 0) throw bad("Conflicting vertical merge flags.");
                        r.vertical = word.equals("clvmgf") ? 1 : -1;
                    }
                }
            }
            case "cell", "nestcell" -> {
                afterNested = false;
                boolean nested = word.equals("nestcell");
                if (nested && level > stack.size()) start(level);
                if (stack.isEmpty() || nested != (stack.size() > 1) || hidden || properties)
                    throw bad("Mismatched nested or outer cell terminator.");
                event(Kind.CLOSE, cell());
                row().current = null;
            }
            case "row", "nestrow" -> {
                boolean nested = word.equals("nestrow");
                if (stack.isEmpty() || nested != (stack.size() > 1) || hidden)
                    throw bad("Nested or outer row terminator without its row.");
                Row r = stack.removeLast();
                validate(r);
                event(Kind.END_ROW, r.parent);
                level = Math.max(1, stack.size());
                properties = false;
                inTableParagraph = !stack.isEmpty();
                afterNested = nested;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static int edgeAt(Row row, int column) {
        return column == 0 ? row.left : row.defs.get(column - 1).right;
    }

    private void validate(Row r) throws ScanFailure {
        if (!r.defined || r.current != null || r.cells.isEmpty() || r.cells.size() != r.defs.size()
                || r.horizontal != 0 || r.vertical != 0)
            throw bad("Unterminated cells or missing table column definitions.");
        if (r.leading != null && (!r.leading.equals(r.defs) || r.left != r.leadingLeft))
            throw bad("Conflicting leading and trailing nested table definitions.");
        // Adjacent Cocoa table grids can switch column counts without intervening prose.
        // Resolve the grid here because a nested row may supply its definitions last.
        if (r.table.rows != 0 && r.table.columns != r.defs.size()) {
            Container owner = r.parent == null ? root : r.parent;
            r.table = owner.last = new Table(++owner.tables);
        }
        r.number = ++r.table.rows;
        r.table.columns = r.defs.size();
        var below = new HashMap<Edges, Cell>();
        for (int start = 0; start < r.cells.size();) {
            Definition first = r.defs.get(start);
            if (first.horizontal == -1) throw bad("Merged continuation without a preceding anchor.");
            int end = start + 1;
            while (end < r.defs.size() && r.defs.get(end).horizontal == -1) end++;
            if (first.horizontal == 1 && end == start + 1) throw bad("Merged anchor without a continuation.");
            var edges = new Edges(edgeAt(r, start), edgeAt(r, end));
            Cell anchor = r.cells.get(start);
            if (first.vertical == -1) {
                anchor = r.table.above.get(edges);
                if (anchor == null || anchor.col != start + 1 || anchor.width != end - start)
                    throw bad("Vertical merge does not align with the previous row's anchor.");
                anchor.height++;
                below.put(edges, anchor);
            } else {
                anchor.width = end - start;
                if (first.vertical == 1) {
                    verticalStarts.add(anchor);
                    below.put(edges, anchor);
                }
            }
            for (int col = start; col < end; col++) {
                Cell slot = r.cells.get(col);
                int vertical = r.defs.get(col).vertical;
                if (vertical != 0 && vertical != first.vertical) throw bad("Inconsistent rectangular merge.");
                if (slot != anchor) {
                    slot.anchor = anchor;
                    if (slot.child) throw bad("Nested table inside a covered merge position.");
                }
            }
            start = end;
        }
        r.table.above = below;
    }

    void finish() throws ScanFailure {
        if (!stack.isEmpty() || properties) throw bad("Truncated nested or merged table row.");
        for (Cell anchor : verticalStarts)
            if (anchor.height == 1) throw bad("Vertical merge anchor without a continuation.");
    }

    /** Fill in immutable coordinates only after all trailing properties and vertical extents are known. */
    String render(String decoded) throws ScanFailure {
        var out = new StringBuilder();
        Cell active = null;
        int index = 0;
        boolean resume = false;
        for (int i = 0; i < decoded.length(); i++) {
            char c = decoded.charAt(i);
            if (c == RtfRecovery.ROW_START) {
                if (index >= events.size()) throw bad("Table markers and decoded events disagree.");
                var e = events.get(index++);
                switch (e.kind) {
                    case OPEN -> {
                        active = e.cell;
                        header(out, active);
                        resume = false;
                    }
                    case CLOSE -> {
                        out.append(RtfRecovery.CELL_END);
                        active = null;
                    }
                    case END_ROW -> {
                        out.append(RtfRecovery.ROW_END).append('\n');
                        active = e.cell;
                        resume = true;
                    }
                }
            } else {
                if (active != null && active.anchor != null)
                    throw bad("Unexpected text in a covered merge position.");
                if (active != null && resume) header(out, active);
                out.append(c);
                resume = c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029';
            }
            if (out.length() > TextExtractor.MAX_BYTES) throw bad("Expanded table exceeds 32 MiB.");
        }
        if (index != events.size()) throw bad("Missing decoded table markers.");
        return out.toString();
    }
    private static void header(StringBuilder out, Cell cell) {
        out.append(TableAddress.START).append(cell.address()).append(TableAddress.END);
    }
}
