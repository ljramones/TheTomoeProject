package tomoe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/** A double row-start is impossible in the legacy flat layout and cannot occur in authored text. */
public final class TableAddress {
    static final String START = "\ufdd0\ufdd0";
    static final char END = '\ufdd2';
    private static final Pattern HEADER = Pattern.compile(START + "([0-9.,/:>@]+)" + END);

    private TableAddress() {}

    public static String searchable(String text) {
        return text.contains(START) ? HEADER.matcher(text).replaceAll("\ufdd0") : text;
    }

    public static String display(String text) {
        return text.contains(START) ? HEADER.matcher(text).replaceAll(m -> "[cell " + m.group(1) + "]") : text;
    }

    /** Addresses of matching cell fragments in this paragraph, including enclosing cells. */
    public static List<String> matches(String raw, String phrase, UnaryOperator<String> fold) {
        var addresses = new ArrayList<String>();
        var headers = HEADER.matcher(raw);
        while (headers.find()) {
            int end = headers.end();
            while (end < raw.length() && !RtfRecovery.boundary(raw.charAt(end))) end++;
            if (fold.apply(raw.substring(headers.end(), end)).contains(phrase)) addresses.add(headers.group(1));
        }
        return addresses.stream().distinct().toList();
    }
}
