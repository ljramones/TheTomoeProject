package tomoe;

import javax.swing.text.BadLocationException;
import javax.swing.text.rtf.RTFEditorKit;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TextExtractor {
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");
    private static final Pattern C1 = Pattern.compile("[\\u0080-\\u009f]");
    private static final Set<String> RTF_METADATA = Set.of("expandedcolortbl", "generator",
            "listtable", "listoverridetable", "levelmarker", "latentstyles", "rsidtbl");
    static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final Pattern RTF_TOKEN = Pattern.compile("[{}]|\\\\(?:([a-zA-Z]+)(-?\\d+)?|'([a-fA-F0-9]{2})|(?s:.))");
    private static final Pattern LINK_INSTRUCTION = Pattern.compile(
            "\\s*(\\{\\\\\\*\\\\fldinst\\s*\\{?\\s*HYPERLINK(?=\\s))");
    private static final Pattern LINK_RESULT = Pattern.compile("\\s*(\\{\\\\fldrslt(?![A-Za-z]))");
    private static final Pattern PICTURE_BODY = Pattern.compile("\\s*(\\{\\\\pict(?![A-Za-z]))");
    private static final Pattern COMPLEX_TABLE = Pattern.compile(
            "\\\\(?:nestcell|nestrow|nesttableprops|clmgf|clmrg|clvmgf|clvmrg|itap(?:[2-9]|[1-9][0-9]+))(?![a-zA-Z])");
    private static final Set<String> RECOVERY_CONTROLS = Set.of("trowd", "intbl", "cell", "cellx", "row",
            "nestrow", "nestcell", "nesttableprops", "itap", "clmgf", "clmrg", "clvmgf", "clvmrg", "rtlrow",
            "af", "dbch", "hich", "loch", "v", "deleted");
    private static final Set<String> COMPLEX_RTF = Set.of("bin", "object", "pict", "nonshppict", "field", "footnote",
            "annotation", "upr", "NeXTGraphic", "header", "footer", "headerl", "headerr",
            "headerf", "footerl", "footerr", "footerf", "shp", "mac", "pc", "pca", "next");

    static final class Unsupported extends ScanFailure {
        Unsupported(String reason) { super(reason); }
    }

    static TextContent read(Directory pkg, Inventory.DataFile file) throws IOException, ScanFailure {
        // The inventory supplies the relative path; no binder ID or title is used for lookups.
        byte[] bytes = readBytes(pkg, Path.of(file.path()));
        if (file.size() != null && file.size() != bytes.length) {
            throw new ScanFailure("File size changed during comparison.");
        }
        return decode(file, bytes);
    }

    static TextContent decode(Inventory.DataFile file, byte[] bytes) throws ScanFailure {
        String text = switch (file.format()) {
            case "txt" -> plainText(bytes);
            case "rtf" -> bytes.length == 0 ? "" : rtf(bytes);
            default -> throw new Unsupported("Unsupported text format.");
        };
        if (text.codePoints().anyMatch(c -> Character.isISOControl(c) && "\t\r\n\u0085".indexOf(c) < 0)) {
            throw new ScanFailure("Unexpected control characters in extracted text.");
        }
        if ("txt".equals(file.format()) && text.codePoints().anyMatch(RtfRecovery::boundary)) {
            throw new Unsupported("Plain text contains a reserved table boundary.");
        }
        return TextContent.of(text);
    }

    static byte[] readBytes(Directory parent, Path relative) throws IOException, ScanFailure {
        if (relative.getNameCount() > 1) {
            try (Directory child = parent.child(relative.getName(0))) {
                return readBytes(child, relative.subpath(1, relative.getNameCount()));
            }
        }
        var attrs = parent.attributes(relative);
        if (!attrs.isRegularFile()) throw new ScanFailure("File is no longer regular.");
        if (attrs.size() > MAX_BYTES) throw new ScanFailure("Text file exceeds the 32 MiB extraction limit.");
        try (var stream = parent.read(relative)) {
            byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new ScanFailure("Text file exceeds the 32 MiB extraction limit.");
            return bytes;
        }
    }

    static String plainText(byte[] bytes) throws ScanFailure {
        var charset = StandardCharsets.UTF_8;
        if (bytes.length >= 2 && ((bytes[0] == -2 && bytes[1] == -1) || (bytes[0] == -1 && bytes[1] == -2))) {
            charset = StandardCharsets.UTF_16;
        }
        try {
            String result = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return charset == StandardCharsets.UTF_8 && result.startsWith("\ufeff") ? result.substring(1) : result;
        } catch (CharacterCodingException e) {
            throw new ScanFailure("Invalid UTF-8 or BOM-marked UTF-16 text.");
        }
    }

    static String rtf(byte[] bytes) throws ScanFailure {
        // Keep the byte representation reversible for the JDK's byte-oriented parser.
        String source = new String(bytes, StandardCharsets.ISO_8859_1).stripTrailing();
        String marker = "TomoeEndOfBody";
        String body = prepareBodyGroups(source);
        String marked;
        RtfRecovery recovery = null;
        try {
            marked = prepareRtf(body, marker, false);
        } catch (NeedsRecovery e) {
            recovery = new RtfRecovery(body, false);
            String rewritten;
            try {
                rewritten = recovery.rewrite();
            } catch (ScanFailure original) {
                if (!COMPLEX_TABLE.matcher(body).find()) throw original;
                recovery = new RtfRecovery(body, true);
                rewritten = recovery.rewrite();
            }
            marked = prepareRtf(rewritten, marker, true);
        }
        var parser = new RTFEditorKit();
        var doc = parser.createDefaultDocument();
        try {
            parser.read(new ByteArrayInputStream(marked.getBytes(StandardCharsets.ISO_8859_1)), doc, 0);
            String text = doc.getText(0, doc.getLength());
            text = C1.matcher(text).replaceAll(m -> new String(new byte[]{(byte) m.group().charAt(0)}, WINDOWS_1252));
            if (!text.endsWith(marker + "\n") || text.contains("\ufffd")
                    || text.codePoints().anyMatch(c -> c >= 0xd800 && c <= 0xdfff)) throw invalidRtf();
            String extracted = text.substring(0, text.length() - marker.length() - 1);
            return recovery == null ? extracted : recovery.render(extracted);
        } catch (IOException | BadLocationException | RuntimeException e) {
            throw invalidRtf();
        }
    }

    /** Render only the display part of a hyperlink and represent a wrapped inline image as U+FFFC. */
    private static String prepareBodyGroups(String source) throws ScanFailure {
        if (!source.contains("\\field") && !source.contains("\\shppict")) return source;
        var result = new StringBuilder();
        int copied = 0;
        var tokens = RTF_TOKEN.matcher(source);
        while (tokens.find()) {
            if ("shppict".equals(tokens.group(1))) {
                int wrapper = tokens.start() - 3;
                var picture = PICTURE_BODY.matcher(source).region(tokens.end(), source.length());
                if (wrapper < copied || !source.startsWith("{\\*\\shppict", wrapper) || !picture.lookingAt()) {
                    throw new Unsupported("Unsupported RTF picture wrapper.");
                }
                int end = closingBrace(source, groupEnd(source, picture.start(1))) + 1;
                result.append(source, copied, wrapper).append("{\\uc1\\u-4?}");
                copied = end;
                tokens.region(end, source.length());
                continue;
            }
            if (!"field".equals(tokens.group(1))) continue;
            var instruction = LINK_INSTRUCTION.matcher(source).region(tokens.end(), source.length());
            if (tokens.start() == 0 || source.charAt(tokens.start() - 1) != '{' || !instruction.lookingAt()) {
                throw new Unsupported("Unsupported RTF field.");
            }
            int afterInstruction = groupEnd(source, instruction.start(1));
            var display = LINK_RESULT.matcher(source).region(afterInstruction, source.length());
            if (!display.lookingAt()) throw new Unsupported("Hyperlink has no cached display group.");
            closingBrace(source, groupEnd(source, display.start(1)));
            result.append(source, copied, tokens.start());
            copied = display.start(1);
            // Continue validating any fields inside the display text.
            tokens.region(copied, source.length());
        }
        return result.append(source, copied, source.length()).toString();
    }

    private static int closingBrace(String source, int afterChild) throws ScanFailure {
        int i = afterChild;
        while (i < source.length() && Character.isWhitespace(source.charAt(i))) i++;
        if (i >= source.length() || source.charAt(i) != '}') throw invalidRtf();
        return i;
    }

    static int groupEnd(String source, int start) throws ScanFailure {
        int depth = 0;
        var tokens = RTF_TOKEN.matcher(source).region(start, source.length());
        while (tokens.find()) {
            if ("bin".equals(tokens.group(1))) throw new Unsupported("Unsupported binary RTF data.");
            if (tokens.group().equals("{")) depth++;
            if (tokens.group().equals("}") && --depth == 0) return tokens.end();
        }
        throw invalidRtf();
    }

    private static String prepareRtf(String source, String marker, boolean recovered) throws ScanFailure {
        if (!source.startsWith("{\\rtf1") || source.length() < 7 || Character.isDigit(source.charAt(6))) {
            throw new ScanFailure("Expected an RTF version 1 document.");
        }
        // Swing recovers silently from truncated groups and drops some text-bearing destinations.
        // Check structure and known unsupported constructs before accepting its output.
        int depth = 0;
        boolean optionalDestination = false;
        StringBuilder prepared = new StringBuilder(source.length());
        var tokens = RTF_TOKEN.matcher(source);
        while (tokens.find()) {
            String control = tokens.group(1);
            if (optionalDestination && (control == null || !RTF_METADATA.contains(control))) {
                if (!recovered && ("falt".equals(control) || "fname".equals(control) || "panose".equals(control) || "nesttableprops".equals(control))) {
                    throw new NeedsRecovery();
                }
                throw new Unsupported("Unsupported optional RTF destination.");
            }
            optionalDestination = tokens.group().equals("\\*");
            switch (tokens.group()) {
                case "{" -> depth++;
                case "}" -> {
                    if (--depth == 0 && tokens.end() != source.length()) throw invalidRtf();
                }
                case "\\'" -> throw invalidRtf();
                default -> {
                    if ("u".equals(control) && recovered) break; // checked or generated by RtfRecovery
                    if (control != null) checkControl(control, tokens.group(2));
                }
            }
            // The JDK's legacy \\ansi table drops some smart quotes. Its ansicpg table
            // passes these bytes through, so decode that range with the declared Western charset.
            if (tokens.group().equals("\\ansi")) tokens.appendReplacement(prepared, Matcher.quoteReplacement("\\ansicpg1252"));
        }
        tokens.appendTail(prepared);
        if (depth != 0 || !source.endsWith("}")) throw invalidRtf();

        // Swing appends a synthetic LF to an unterminated paragraph. A marker in a final
        // group distinguishes it from an authored final \par, even in an empty document.
        prepared.setLength(prepared.length() - 1);
        return prepared.insert(6, "\\ansicpg1252").append('{').append(marker).append("}}").toString();
    }

    private static final class NeedsRecovery extends ScanFailure {
        NeedsRecovery() { super("RTF needs font or table processing."); }
    }

    static void checkControl(String control, String argument) throws ScanFailure {
        if (RECOVERY_CONTROLS.contains(control) || ("cpg".equals(control) && !"1252".equals(argument))
                || (control.equals("fcharset") && !"0".equals(argument) && !"1".equals(argument))) {
            throw new NeedsRecovery();
        }
        if (COMPLEX_RTF.contains(control)) throw new Unsupported("Unsupported RTF destination or character set.");
        if ((control.equals("ansicpg") || control.equals("cpg")) && !"1252".equals(argument)) {
            throw new Unsupported("Unsupported RTF code page.");
        }
        if (control.equals("u")) {
            try {
                int value = Integer.parseInt(argument);
                checkUnicode(value);
            } catch (NumberFormatException e) {
                throw invalidRtf();
            }
        }
    }

    static void checkUnicode(int value) throws ScanFailure {
        if (value < -32768 || value > 65535 || (value >= 128 && value <= 159)) throw invalidRtf();
        if (RtfRecovery.boundary((char) value)) throw new Unsupported("Authored text contains a reserved table boundary.");
    }

    private static ScanFailure invalidRtf() {
        return new ScanFailure("Malformed or incompletely decoded RTF.");
    }
}
