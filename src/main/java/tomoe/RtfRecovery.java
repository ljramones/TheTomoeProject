package tomoe;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Transcode font-dependent byte runs and simple table rows before the normal Swing RTF read. */
final class RtfRecovery {
    // Noncharacters are never inferred from visible punctuation, tabs or spaces.
    static final char ROW_START = '\ufdd0', CELL_END = '\ufdd1', ROW_END = '\ufdd2';
    private static final Pattern TOKEN = Pattern.compile(
            "\\\\(?:([A-Za-z]+)(-?\\d+)? ?|'([A-Fa-f0-9]{2})|([\\s\\S]))|([{}])|([^\\\\{}]+)");
    private static final Pattern DESTINATION = Pattern.compile("\\{(\\\\\\*)?\\\\([A-Za-z]+)");
    private static final Set<String> METADATA = Set.of("fonttbl", "colortbl", "stylesheet", "info",
            "expandedcolortbl", "generator", "listtable", "listoverridetable", "levelmarker", "latentstyles", "rsidtbl");
    private static final Set<String> TEXT_CONTROLS = Set.of("par", "line", "tab", "page", "sect", "column",
            "emdash", "endash", "emspace", "enspace", "qmspace", "bullet", "lquote", "rquote",
            "ldblquote", "rdblquote", "ltrmark", "rtlmark", "zwj", "zwnj");
    private static final Map<Integer, String> CHARSETS = Map.of(
            0, "windows-1252", 1, "windows-1252", 77, "x-MacRoman", 128, "windows-31j",
            134, "GBK", 136, "Big5", 178, "windows-1256", 204, "windows-1251");

    private final String source;
    private final RtfTables tables;
    private int propertiesDepth = -1;
    private final StringBuilder out = new StringBuilder();
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final Map<Integer, Integer> fonts = new HashMap<>();
    private final Map<Integer, Integer> codePages = new HashMap<>();
    private record State(Integer font, int uc, boolean hidden, boolean deleted) {}
    private final ArrayDeque<State> groups = new ArrayDeque<>();
    private State state = new State(null, 1, false, false);
    private int defaultFont, fallback;
    private boolean row, cellBody;
    private int columns, cells, previousEdge;

    RtfRecovery(String source, boolean complex) {
        this.source = source;
        this.tables = complex ? new RtfTables(out) : null;
    }

    String render(String text) throws ScanFailure { return tables == null ? text : tables.render(text); }

    String rewrite() throws ScanFailure {
        Matcher t = TOKEN.matcher(source);
        int pos = 0;
        while (t.find()) {
            if (pos != t.start() || out.length() > TextExtractor.MAX_BYTES) throw invalid();
            pos = t.end();
            if (t.group(5) != null) {
                flush();
                fallback = 0; // an RTF group delimiter ends the Unicode fallback
                if ("{".equals(t.group(5))) {
                    var dest = DESTINATION.matcher(source).region(t.start(), source.length());
                    if (dest.lookingAt()) {
                        String destination = dest.group(2);
                        if (tables != null && destination.equals("nesttableprops")) {
                            tables.beginProperties();
                            propertiesDepth = groups.size()+1;
                            pos = dest.end();
                            t.region(pos, source.length());
                        } else if (tables != null && destination.equals("nonesttables")) {
                            if (!tables.maySkipFallback()) throw new TextExtractor.Unsupported("Orphan nested table fallback.");
                            pos = TextExtractor.groupEnd(source, t.start());
                            t.region(pos, source.length());
                            continue;
                        } else if (METADATA.contains(destination)) {
                            pos = TextExtractor.groupEnd(source, t.start());
                            if ("fonttbl".equals(destination)) readFonts(dest.end(), pos - 1);
                            t.region(pos, source.length());
                            continue;
                        }
                        if (dest.group(1) != null && !"nesttableprops".equals(destination)) {
                            throw new TextExtractor.Unsupported("Unsupported optional RTF destination.");
                        }
                    }
                    if (groups.size() >= 512) throw invalid();
                    groups.push(state);
                    out.append('{');
                } else {
                    if (groups.isEmpty()) throw invalid();
                    if (groups.size() == propertiesDepth) {
                        tables.endProperties();
                        propertiesDepth = -1;
                    }
                    state = groups.pop();
                    out.append('}');
                    if (groups.isEmpty() && pos != source.length()) throw invalid();
                }
            } else if (t.group(6) != null) {
                String literal = t.group(6);
                for (int i = 0; i < literal.length(); i++) {
                    char c = literal.charAt(i);
                    if (c != '\r' && c != '\n') acceptByte(c);
                }
            } else if (t.group(3) != null) {
                acceptByte(Integer.parseInt(t.group(3), 16));
            } else if (t.group(4) != null && "\\{}".contains(t.group(4))) {
                acceptByte(t.group(4).charAt(0));
            } else {
                flush();
                if ("bin".equals(t.group(1))) throw new TextExtractor.Unsupported("Unsupported binary RTF data.");
                if (fallback > 0) fallback--;
                else if (t.group(1) != null) control(t.group(1), t.group(2));
                else if ("'".equals(t.group(4))) throw invalid();
                else if (!hidden()) {
                    if (!"*".equals(t.group(4))) bodyPosition();
                    out.append(t.group());
                }
            }
        }
        flush();
        if (pos != source.length() || !groups.isEmpty() || row || out.length() > TextExtractor.MAX_BYTES) throw invalid();
        if (tables != null) tables.finish();
        return out.toString();
    }

    private void readFonts(int start, int end) throws ScanFailure {
        var t = TOKEN.matcher(source).region(start, end);
        Integer id = null;
        while (t.find()) {
            if ("{".equals(t.group(5)) && source.startsWith("{\\*", t.start())) {
                t.region(TextExtractor.groupEnd(source, t.start()), end);
            } else if ("f".equals(t.group(1))) {
                id = number(t.group(2));
                if (fonts.putIfAbsent(id, 0) != null) throw invalid();
            } else if ("fcharset".equals(t.group(1))) {
                if (id == null) throw invalid();
                fonts.put(id, number(t.group(2)));
            } else if ("cpg".equals(t.group(1))) {
                if (id == null) throw invalid();
                codePages.put(id, number(t.group(2)));
            }
        }
    }

    private void acceptByte(int b) {
        if (fallback > 0) fallback--;
        else if (!hidden()) bytes.write(b);
    }

    private boolean hidden() { return state.hidden || state.deleted; }

    private void flush() throws ScanFailure {
        if (bytes.size() == 0) return;
        bodyPosition();
        int font = state.font == null ? defaultFont : state.font;
        Integer charset = fonts.get(font);
        if (charset == null && !fonts.isEmpty()) throw new TextExtractor.Unsupported("Undefined active RTF font.");
        String encoding = CHARSETS.get(charset == null ? 0 : charset);
        if (codePages.containsKey(font)) {
            encoding = switch (codePages.get(font)) {
                case 932 -> "windows-31j";
                case 936 -> "GBK";
                case 950 -> "Big5";
                case 10000 -> "x-MacRoman";
                case 1251, 1252, 1256 -> "windows-" + codePages.get(font);
                default -> null;
            };
        }
        if (encoding == null) throw new TextExtractor.Unsupported("Unsupported active font encoding.");
        try {
            var chars = Charset.forName(encoding).newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray()));
            for (int i = 0; i < chars.length(); i++) {
                char c = chars.charAt(i);
                if (Character.isISOControl(c) && c != '\t') throw invalid();
                if (c >= 128) unicode(c);
                else {
                    if (c == '\\' || c == '{' || c == '}') out.append('\\');
                    out.append(c);
                }
            }
        } catch (CharacterCodingException e) {
            throw new TextExtractor.Unsupported("Undecodable byte sequence in active RTF font.");
        }
        bytes.reset();
    }

    private void control(String word, String arg) throws ScanFailure {
        if (tables != null && tables.control(word, arg, hidden())) return;
        switch (word) {
            case "rtf" -> {
                if (!"1".equals(arg)) throw invalid();
                out.append("\\rtf1\\uc0 ");
            }
            case "deff" -> defaultFont = number(arg);
            case "f" -> state = new State(number(arg), state.uc, state.hidden, state.deleted);
            case "plain" -> state = new State(null, state.uc, false, false);
            case "v" -> state = new State(state.font, state.uc, !"0".equals(arg), state.deleted);
            case "deleted" -> state = new State(state.font, state.uc, state.hidden, !"0".equals(arg));
            case "uc" -> {
                int count = number(arg);
                if (count < 0 || count > 255) throw invalid();
                state = new State(state.font, count, state.hidden, state.deleted);
            }
            case "u" -> {
                int value = number(arg);
                TextExtractor.checkUnicode(value);
                if (!hidden()) {
                    bodyPosition();
                    unicode((char) value);
                }
                fallback = state.uc;
            }
            case "nestcell", "nestrow", "nesttableprops" -> throw new TextExtractor.Unsupported("Nested RTF table.");
            case "clmgf", "clmrg", "clvmgf", "clvmrg" -> throw new TextExtractor.Unsupported("Merged RTF table cells.");
            case "rtlrow" -> throw new TextExtractor.Unsupported("Right-to-left RTF table.");
            case "itap" -> {
                int level = number(arg);
                if (level < 0 || level > 1) throw new TextExtractor.Unsupported("Nested RTF table.");
            }
            case "trowd" -> {
                if (row || hidden()) throw invalid();
                row = true;
                columns = cells = 0;
                cellBody = false;
                previousEdge = Integer.MIN_VALUE;
                unicode(ROW_START);
            }
            case "cellx" -> {
                int edge = number(arg);
                if (!row || cells != 0 || cellBody || edge <= previousEdge) throw invalid();
                previousEdge = edge;
                columns++;
            }
            case "cell" -> {
                if (!row || hidden() || ++cells > columns) throw invalid();
                unicode(CELL_END);
            }
            case "row" -> {
                if (!row || columns == 0 || cells != columns || hidden()) throw invalid();
                row = false;
                unicode(ROW_END);
                out.append("\\par ");
            }
            case "intbl" -> {
                if (!row && !"0".equals(arg)) throw invalid();
            }
            case "af", "dbch", "hich", "loch", "fcharset", "cpg" ->
                    throw new TextExtractor.Unsupported("Unsupported RTF font selection.");
            default -> {
                // Let the existing checks and Swing interpret the remaining RTF vocabulary.
                TextExtractor.checkControl(word, arg);
                if (!hidden()) {
                    if (TEXT_CONTROLS.contains(word)) bodyPosition();
                    out.append('\\').append(word).append(arg == null ? "" : arg).append(' ');
                }
            }
        }
    }

    static boolean boundary(int c) { return c >= ROW_START && c <= ROW_END; }

    private void bodyPosition() throws ScanFailure {
        if (tables != null) { tables.visible(); return; }
        if (row && (columns == 0 || cells == columns)) throw invalid();
        if (row) cellBody = true;
    }

    private void unicode(char c) throws ScanFailure {
        if (out.length() + 9 > TextExtractor.MAX_BYTES) throw new TextExtractor.Unsupported("Expanded RTF exceeds 32 MiB.");
        out.append("\\u").append((int) (short) c).append(' ');
    }

    static int number(String value) throws ScanFailure {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException e) { throw invalid(); }
    }

    private static ScanFailure invalid() { return new ScanFailure("Malformed or inconsistent RTF layout."); }
}
