"""External Markdown comparison views. None of these strings are reader output."""

from bisect import bisect_right
from difflib import SequenceMatcher
from hashlib import sha256
from html.entities import html5
from itertools import accumulate
import re
import string
import unicodedata

from selection import need, signature, tokens

VERSION = "markdown-prose-references-v1"
ENTITY = re.compile(
    r"&(?:#[xX]([0-9A-Fa-f]{1,6})|#([0-9]{1,7})|([A-Za-z][A-Za-z0-9]+));"
)
# These constructs can create literal or non-prose contexts across line/paragraph
# boundaries. This prose importer conservatively retains their original spelling.
MIXED_MARKUP = re.compile(
    r"^ {0,3}(?:`{3,}|~{3,}|>)|</?[A-Za-z][^>\n]*[ >]|<!--|<\?|<!\[|\]\(|^ {0,3}\[[^\]\n]+\]:",
    re.MULTILINE,
)
ATOM = re.compile(r"\s+|[^\W_]+|.", re.DOTALL)


ESCAPE = re.compile(r"\\([" + re.escape(string.punctuation) + "])")
# Only isolated, paired emphasis delimiters around a nonempty single-line span.
# Lists, doubled or unmatched delimiters and intraword stars stay visible.
EMPHASIS = re.compile(r"(?<![\w*\\])\*(?=[^\s*])[^*\\\r\n]+?(?<!\s)\*(?![\w*])")


def prose_blocks(text):
    complex_blocks = bool(MIXED_MARKUP.search(text))
    for block in re.finditer(r"(?:[^\r\n]+(?:\r\n|[\r\n]|$))+", text):
        literal = (
            complex_blocks
            or "`" in block[0]
            or re.search(r"^(?: {4}|\t)", block[0], re.M)
        )
        yield block, literal


def apply_edits(text, edits):
    pieces = []
    cursor = 0
    for edit in sorted(edits, key=lambda e: e["offset"]):
        start = edit["offset"]
        pieces.extend((text[cursor:start], edit["value"]))
        cursor = start + len(edit["spelling"])
    pieces.append(text[cursor:])
    return "".join(pieces)


def entity_value(match):
    if match[3]:
        return html5.get(match[3] + ";")
    number = int(match[1], 16) if match[1] else int(match[2])
    if number <= 0x10FFFF and unicodedata.category(chr(number)) not in {
        "Cc",
        "Cs",
        "Cn",
    }:
        return chr(number)
    return None


def decode(text):
    """Build a comparison view once, leaving literal or ambiguous markup intact."""
    edits, withheld = [], []
    for block, literal in prose_blocks(text):
        for match in ENTITY.finditer(text, block.start(), block.end()):
            i = match.start()
            while i > 0 and text[i - 1] == "\\":
                i -= 1
            value = entity_value(match)
            if value is None or (match.start() - i) % 2:
                continue
            if literal:
                withheld.append(match.start())
            else:
                edits.append(dict(offset=match.start(), spelling=match[0], value=value))
    return apply_edits(text, edits), edits, withheld


def presentation(text, entity_edits):
    """Account for explicit prose markup separately from lexical normalization."""
    markup = []
    for block, literal in prose_blocks(text):
        if literal:
            continue
        for match in ESCAPE.finditer(text, block.start(), block.end()):
            markup.append(
                dict(
                    offset=match.start(),
                    spelling="\\",
                    value="",
                    kind="Markdown escape",
                )
            )
        for match in EMPHASIS.finditer(text, block.start(), block.end()):
            for offset in (match.start(), match.end() - 1):
                markup.append(
                    dict(
                        offset=offset, spelling="*", value="", kind="emphasis delimiter"
                    )
                )
    # Apply both kinds of edit to original offsets. Characters introduced by a
    # reference can never become Markdown syntax or another character reference.
    return apply_edits(text, [*entity_edits, *markup]), markup


def word_spec(words):
    return dict(
        count=len(words),
        first=signature(words[:32]),
        last=signature(words[-32:]),
        full=signature(words),
    )


def read_reference(path, supplied):
    data = path.read_bytes()
    original = data.decode("utf-8")  # retain original line endings
    raw_words = tokens(original)
    legacy = word_spec(raw_words)
    need(
        all(supplied[k] == v for k, v in legacy.items()),
        "An original differs from the supplied signature or anchors",
    )
    decoded, edits, withheld = decode(original)
    words = tokens(decoded)
    visible, markup = presentation(original, edits)
    return dict(
        original=original,
        decoded=decoded,
        visible=visible,
        markup=markup,
        rawWords=raw_words,
        words=words,
        edits=edits,
        withheld=withheld,
        pin=sha256(data).hexdigest(),
        spec=dict(supplied, **word_spec(words)),
    )


def compare_words(words, archive_words):
    same = words == archive_words
    differences = (
        []
        if same
        else [
            [op, i, j, k, m]
            for op, i, j, k, m in SequenceMatcher(
                None, words, archive_words, autojunk=False
            ).get_opcodes()
            if op != "equal"
        ]
    )
    return dict(
        count=len(words),
        equal=same,
        fullSignatureEqual=signature(words) == signature(archive_words),
        firstAnchorEqual=words[:32] == archive_words[:32],
        lastAnchorEqual=words[-32:] == archive_words[-32:],
        differences=differences,
    )


def character_changes(text, archive_text):
    """Lossless character comparison, grouped into spans for local review."""
    if text == archive_text:
        return []
    a, b = ATOM.findall(text), ATOM.findall(archive_text)
    left, right = (
        list(accumulate(map(len, a), initial=0)),
        list(accumulate(map(len, b), initial=0)),
    )
    changes = []
    for op, i, j, k, m in SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        if op == "equal":
            continue
        x, y = "".join(a[i:j]), "".join(b[k:m])
        x_visible, y_visible = "".join(x.split()), "".join(y.split())
        if x_visible == y_visible:
            category = "whitespace"
        elif unicodedata.normalize("NFC", x_visible) == unicodedata.normalize(
            "NFC", y_visible
        ):
            category = "Unicode composition"
        elif all(unicodedata.category(c)[0] in "PS" for c in x_visible + y_visible):
            category = "punctuation or markup"
        else:
            category = "word or character form"
        changes.append(
            dict(
                kind=category, external=[left[i], left[j]], archive=[right[k], right[m]]
            )
        )
    return changes


def alignment(ref, parts):
    paragraphs = [p["text"] for p in parts]
    archive_text = "\n\n".join(paragraphs)
    actual = tokens(archive_text)
    decoded = ref["decoded"]
    raw = compare_words(ref["rawWords"], actual)
    lexical = compare_words(ref["words"], actual)

    # Blank lines delimit Markdown prose paragraphs. A single newline can be a
    # soft wrap. Count boundaries independently of the character comparison.
    lines = ref["visible"].replace("\r\n", "\n").replace("\r", "\n")
    blocks = re.split(r"\n[^\S\n]*\n", lines)
    if len(blocks) != len(paragraphs):
        blocks = [p for p in blocks if p.strip()]
    external_ends = list(accumulate(len(tokens(p)) for p in blocks))
    archive_ends = list(accumulate(len(tokens(p)) for p in paragraphs))
    changes = character_changes(ref["visible"], archive_text)
    starts = list(accumulate((len(p) + 2 for p in paragraphs), initial=0))[:-1]
    for change in changes:
        offset = change["archive"][0]
        change["paragraph"] = bisect_right(starts, offset)
    return dict(
        version=VERSION,
        unicodeVersion=unicodedata.unidata_version,
        transformations=ref["edits"],
        withheld=ref["withheld"],
        markup=ref["markup"],
        visibleTextEqual=ref["visible"] == archive_text,
        spacingEquivalent=ref["visible"].replace("\u00a0", " ")
        == archive_text.replace("\u00a0", " "),
        original=raw,
        decoded=lexical,
        decodedSpec=ref["spec"],
        archiveCount=len(actual),
        externalParagraphs=len(blocks),
        archiveParagraphs=len(parts),
        paragraphAlignment=lexical["equal"] and external_ends == archive_ends,
        externalParagraphWordEnds=external_ends,
        archiveParagraphWordEnds=archive_ends,
        rawTextEqual=ref["original"] == archive_text,
        decodedTextEqual=decoded == archive_text,
        characterChanges=changes,
    )
