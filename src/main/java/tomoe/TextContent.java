package tomoe;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Shared exact extraction and derived comparison representation. */
public record TextContent(String raw, List<String> paragraphs, String normalized, int words) {
    private static final Pattern LINE_END = Pattern.compile("\\r\\n|[\\r\\n\\u0085\\u2028\\u2029]");
    private static final Pattern HORIZONTAL = Pattern.compile("\\h+");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*(?:['’][\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*)*");

    public static TextContent of(String raw) {
        var paragraphs = Arrays.asList(LINE_END.split(raw, -1));
        String normalized = paragraphs.stream().map(p -> {
            String nfc = Normalizer.normalize(p, Normalizer.Form.NFC);
            return HORIZONTAL.matcher(nfc).replaceAll(" ").strip();
        }).collect(Collectors.joining("\n"));
        return new TextContent(raw, paragraphs, normalized, wordCount(normalized));
    }

    List<String> linesWithEndings() {
        var lines = new ArrayList<String>();
        var ends = LINE_END.matcher(raw);
        int start = 0;
        while (ends.find()) {
            lines.add(raw.substring(start, ends.end()));
            start = ends.end();
        }
        lines.add(raw.substring(start));
        return lines;
    }

    public static boolean blankBody(String normalized) {
        return TableAddress.searchable(normalized).codePoints().allMatch(c -> Character.isWhitespace(c) || RtfRecovery.boundary(c));
    }

    static int wordCount(String text) {
        return Math.toIntExact(WORD.matcher(TableAddress.searchable(text)).results().count());
    }
}
