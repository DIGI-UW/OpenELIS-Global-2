package org.openelisglobal.security;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds markup that would run script if a value were ever written into a page
 * without escaping, as element content or inside a quoted attribute. A value is
 * read the way a browser's HTML tokenizer reads it, in one pass: tags with
 * quoted and unquoted attributes, comments with their early closes
 * ({@code <!-->}, {@code --!>}), {@code <?...>}, {@code <!...>} and CDATA as
 * bogus comments, and the raw text of {@code textarea}, {@code title},
 * {@code xmp}, {@code noembed}, {@code noframes} and {@code plaintext}. Quoting
 * and comment tricks are therefore seen as the browser sees them, and no input
 * makes the check slower than linear. Refused:
 * <ul>
 * <li>a script-capable element ({@code script}, {@code iframe}, {@code svg},
 * ...), opening or closing;</li>
 * <li>an on* attribute with a value inside a tag, unless the word names no
 * event ({@code onset=});</li>
 * <li>a known event-handler attribute after a quote, which would break out of a
 * quoted attribute the value is written into ({@code " onfocus=...});</li>
 * <li>an attribute value or a text run that is a script URL
 * ({@code javascript:}, entity-encoded or split by a tab or newline
 * included);</li>
 * <li>{@code base}, {@code meta}, {@code link} or {@code form} with the
 * attribute that makes them harmful ({@code href}, {@code http-equiv},
 * {@code action}, ...);</li>
 * <li>a DOCTYPE, which could declare entities that an XML reader downstream
 * expands into markup.</li>
 * </ul>
 *
 * Character references are decoded where a browser decodes them, and decoded
 * text, attribute values, comments and raw text are read again as markup: a
 * value stored after one decoding (the order's sample XML is read by an XML
 * reader, for one) can be rendered as markup later. Text that still decodes
 * into more text after a few rounds is refused.
 *
 * Laboratory text stays untouched on purpose: a {@code <} that opens no tag
 * ({@code <5}, {@code < 10}, {@code p<0.05}), words after a {@code <} that name
 * no event ({@code <LOD; onset=2 days}), base64 photos and accented text pass.
 * The order's sample XML passes because its attributes are read as attributes.
 *
 * A value that is JSON (a form field some controllers parse again) is read as
 * it is and again as JSON, so a bracket written as a unicode escape inside it
 * is seen as the bracket it becomes. JSON is read leniently (single quotes,
 * comments, NaN), so nothing a stricter reader accepts escapes the check; what
 * even the lenient reader cannot parse is also read with its backslash escapes
 * decoded.
 */
public final class MarkupInjectionDetector {

    /** A rule a value breaks, and the field that holds the value. */
    public record Violation(String field, String rule) {
    }

    /** The field name reported for a JSON array item, which has none. */
    static final String ARRAY_ITEM = "[array item]";

    /** The field name reported for a request body read as one value. */
    static final String BODY = "[body]";

    /**
     * How many JSON documents inside values are opened before the value is refused.
     */
    private static final int MAX_JSON_NESTING = 5;

    /** How many times decoded text is read again before it is refused. */
    private static final int MAX_DECODING_DEPTH = 4;

    private static final Pattern UNINSPECTED_NAME = Pattern.compile("(?i).*(password|passwd|_csrf).*");

    private static final Set<String> ACTIVE_ELEMENTS = Set.of("script", "iframe", "object", "embed", "applet", "svg",
            "math", "style", "noscript", "portal", "fencedframe");

    /** Elements whose content a browser reads as text up to their own end tag. */
    private static final Set<String> RAW_TEXT_ELEMENTS = Set.of("textarea", "title", "xmp", "noembed", "noframes",
            "plaintext");

    /**
     * Harmful only through these attributes: {@code <base pair coverage>} and
     * {@code <link id=12>} pass.
     */
    private static final Map<String, Set<String>> ELEMENT_RISK_ATTRIBUTES = Map.of("base", Set.of("href", "target"),
            "meta", Set.of("http-equiv", "content", "charset"), "link", Set.of("href", "rel", "imagesrcset"), "form",
            Set.of("action", "target"));

    /**
     * Words that look like on* attributes in laboratory text but name no event, so
     * a browser never runs them.
     */
    private static final Set<String> INERT_ON_WORDS = Set.of("onset", "onsets", "online", "only", "once", "one", "ones",
            "onc", "onco", "oncology", "oncologic", "oncological", "oncologist", "oncotic", "oncogene", "oncogenes",
            "oncogenic", "onchocerca", "onchocerciasis", "onychomycosis", "onycholysis", "onfile", "onsite", "ongoing",
            "onto", "onward", "onwards", "onboard", "onion", "onions", "onus", "onlay", "onlays");

    /**
     * Event-handler attributes browsers run, for a quote that breaks out of an
     * attribute; there is no tag in front of it, so only real handler names count.
     * Vendor-prefixed handlers are matched by prefix.
     */
    private static final Set<String> EVENT_HANDLERS = Set.of("onabort", "onactivate", "onafterprint",
            "onanimationcancel", "onanimationend", "onanimationiteration", "onanimationstart", "onauxclick",
            "onbeforeactivate", "onbeforecopy", "onbeforecut", "onbeforedeactivate", "onbeforeinput", "onbeforematch",
            "onbeforepaste", "onbeforeprint", "onafterscriptexecute", "onbeforescriptexecute", "onbeforetoggle",
            "onbeforeunload", "onbegin", "onblur", "onbounce", "oncancel", "oncanplay", "oncanplaythrough", "onchange",
            "onclick", "onclose", "oncommand", "oncontentvisibilityautostatechange", "oncontextlost", "oncontextmenu",
            "oncontextrestored", "oncopy", "oncuechange", "oncut", "ondblclick", "ondeactivate", "ondrag", "ondragend",
            "ondragenter", "ondragexit", "ondragleave", "ondragover", "ondragstart", "ondrop", "ondurationchange",
            "onemptied", "onend", "onended", "onerror", "onfinish", "onfocus", "onfocusin", "onfocusout", "onformdata",
            "onfullscreenchange", "onfullscreenerror", "ongotpointercapture", "onhashchange", "oninput", "oninvalid",
            "onkeydown", "onkeypress", "onkeyup", "onlanguagechange", "onload", "onloadeddata", "onloadedmetadata",
            "onloadend", "onloadstart", "onlostpointercapture", "onmessage", "onmessageerror", "onmousedown",
            "onmouseenter", "onmouseleave", "onmousemove", "onmouseout", "onmouseover", "onmouseup", "onmousewheel",
            "onmove", "onoffline", "ononline", "onpagehide", "onpagereveal", "onpageshow", "onpageswap", "onpaste",
            "onpause", "onplay", "onplaying", "onpointercancel", "onpointerdown", "onpointerenter", "onpointerleave",
            "onpointermove", "onpointerout", "onpointerover", "onpointerrawupdate", "onpointerup", "onpopstate",
            "onprogress", "onratechange", "onrejectionhandled", "onrepeat", "onreset", "onresize", "onscroll",
            "onscrollend", "onscrollsnapchange", "onscrollsnapchanging", "onsearch", "onsecuritypolicyviolation",
            "onseeked", "onseeking", "onselect", "onselectionchange", "onselectstart", "onshow", "onslotchange",
            "onstalled", "onstart", "onstorage", "onsubmit", "onsuspend", "ontimeupdate", "ontoggle", "ontouchcancel",
            "ontouchend", "ontouchmove", "ontouchstart", "ontransitioncancel", "ontransitionend", "ontransitionrun",
            "ontransitionstart", "onunhandledrejection", "onunload", "onvolumechange", "onwaiting", "onwheel",
            "onzoom");

    private static final List<String> VENDOR_HANDLER_PREFIXES = List.of("onwebkit", "onmoz", "onms");

    /** The named character references that produce ASCII punctuation or spacing. */
    private static final Map<String, String> NAMED_REFERENCES = Map.ofEntries(Map.entry("Tab", "\t"),
            Map.entry("NewLine", "\n"), Map.entry("excl", "!"), Map.entry("quot", "\""), Map.entry("QUOT", "\""),
            Map.entry("num", "#"), Map.entry("dollar", "$"), Map.entry("percnt", "%"), Map.entry("amp", "&"),
            Map.entry("AMP", "&"), Map.entry("apos", "'"), Map.entry("lpar", "("), Map.entry("rpar", ")"),
            Map.entry("ast", "*"), Map.entry("midast", "*"), Map.entry("plus", "+"), Map.entry("comma", ","),
            Map.entry("period", "."), Map.entry("sol", "/"), Map.entry("colon", ":"), Map.entry("semi", ";"),
            Map.entry("lt", "<"), Map.entry("LT", "<"), Map.entry("equals", "="), Map.entry("gt", ">"),
            Map.entry("GT", ">"), Map.entry("quest", "?"), Map.entry("commat", "@"), Map.entry("lsqb", "["),
            Map.entry("lbrack", "["), Map.entry("bsol", "\\"), Map.entry("rsqb", "]"), Map.entry("rbrack", "]"),
            Map.entry("Hat", "^"), Map.entry("lowbar", "_"), Map.entry("UnderBar", "_"), Map.entry("grave", "`"),
            Map.entry("DiacriticalGrave", "`"), Map.entry("lcub", "{"), Map.entry("lbrace", "{"),
            Map.entry("verbar", "|"), Map.entry("vert", "|"), Map.entry("VerticalLine", "|"), Map.entry("rcub", "}"),
            Map.entry("rbrace", "}"), Map.entry("nbsp", " "), Map.entry("NonBreakingSpace", " "));

    /** References a browser decodes without their semicolon, longest first. */
    private static final List<String> LEGACY_REFERENCES = List.of("nbsp", "quot", "QUOT", "amp", "AMP", "lt", "LT",
            "gt", "GT");

    private static final JsonFactory LENIENT_JSON = JsonFactory.builder().enable(JsonReadFeature.ALLOW_JAVA_COMMENTS,
            JsonReadFeature.ALLOW_YAML_COMMENTS, JsonReadFeature.ALLOW_SINGLE_QUOTES,
            JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES, JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS,
            JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER, JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS,
            JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS, JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS,
            JsonReadFeature.ALLOW_MISSING_VALUES, JsonReadFeature.ALLOW_TRAILING_COMMA).build();

    /**
     * Present exactly when Spring can bind a YAML body (it registers its YAML
     * converter on the same class), {@code null} otherwise.
     */
    private static final JsonFactory YAML = yamlFactory();

    private MarkupInjectionDetector() {
    }

    private static JsonFactory yamlFactory() {
        try {
            return (JsonFactory) Class.forName("com.fasterxml.jackson.dataformat.yaml.YAMLFactory")
                    .getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    /** Whether YAML bodies can reach a controller, and so must be read. */
    public static boolean readsYaml() {
        return YAML != null;
    }

    /**
     * Whether a field is left unread: a password is never displayed, and a CSRF
     * token is not user text.
     */
    public static boolean isUninspectedName(String name) {
        return name != null && UNINSPECTED_NAME.matcher(name).matches();
    }

    /**
     * Checks a request value as markup and, when it is JSON, every name and string
     * inside it too.
     *
     * @return the name of the rule the value breaks, or {@code null}
     */
    public static String findViolationInValue(String value) {
        return findViolationInValue(value, 0);
    }

    /**
     * @return the name of the rule the value breaks, or {@code null} when the value
     *         is safe to store
     */
    public static String findViolation(String value) {
        return scan(value, false);
    }

    /**
     * Checks the text of binary content (a file holding NUL characters, an image or
     * a PDF read as text). Only the limit on repeated decoding is left out: its
     * random bytes would trip it, and decoded text is still read up to that limit.
     * Every other rule, the DOCTYPE one included, applies.
     *
     * @return the name of the rule the text breaks, or {@code null}
     */
    public static String findViolationInBinary(String text) {
        return scan(text, true);
    }

    private static String scan(String value, boolean binary) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        Deque<Fragment> pending = new ArrayDeque<>();
        pending.push(new Fragment(value, 0, false));
        while (!pending.isEmpty()) {
            String rule = new Tokenizer(pending.pop(), pending, binary, false).run();
            if (rule != null) {
                return rule;
            }
        }
        return null;
    }

    /**
     * Checks every field name and string value of a JSON body, detecting its
     * Unicode encoding the way the JSON reader does.
     *
     * @return the first violation, or {@code null}
     */
    public static Violation findViolationInJson(byte[] json) {
        return findViolationInDocument(LENIENT_JSON, json);
    }

    /**
     * Checks every field name and string value of a JSON body already decoded with
     * the charset its request declared.
     *
     * @return the first violation, or {@code null}
     */
    public static Violation findViolationInJson(String json) {
        if (json.isEmpty()) {
            return null;
        }
        try (JsonParser parser = LENIENT_JSON.createParser(json)) {
            return findViolationInTokens(parser, 0);
        } catch (IOException | RuntimeException unreadable) {
            return asBody(findViolationInUnreadable(json));
        }
    }

    /**
     * Checks every key and string value of a YAML body, as Spring's YAML converter
     * would bind it. Without the YAML reader, the body is read as text.
     *
     * @return the first violation, or {@code null}
     */
    public static Violation findViolationInYaml(byte[] yaml) {
        if (YAML == null) {
            return asBody(findViolationInUnreadable(new String(yaml, StandardCharsets.UTF_8)));
        }
        return findViolationInDocument(YAML, yaml);
    }

    private static Violation findViolationInDocument(JsonFactory factory, byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try (JsonParser parser = factory.createParser(body)) {
            return findViolationInTokens(parser, 0);
        } catch (IOException | RuntimeException unreadable) {
            return asBody(findViolationInUnreadable(new String(body, StandardCharsets.UTF_8)));
        }
    }

    /**
     * A document no lenient reader parses is read as it is and with its backslash
     * escapes decoded, since a looser reader elsewhere (org.json accepts a
     * semicolon between members) could still turn a unicode escape into a bracket.
     */
    private static String findViolationInUnreadable(String text) {
        String rule = findViolation(text);
        return rule != null ? rule : findViolation(decodeBackslashEscapes(text));
    }

    private static Violation asBody(String rule) {
        return rule == null ? null : new Violation(BODY, rule);
    }

    /**
     * The value is stored as it is, so it is read as markup first; when it is JSON
     * a controller may parse it again, so its contents are read too.
     */
    private static String findViolationInValue(String value, int depth) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        String rule = findViolation(value);
        if (rule != null || !looksLikeJson(value)) {
            return rule;
        }
        if (depth >= MAX_JSON_NESTING) {
            return "nested-markup";
        }
        try (JsonParser parser = LENIENT_JSON.createParser(value)) {
            Violation violation = findViolationInTokens(parser, depth + 1);
            return violation == null ? null : violation.rule();
        } catch (IOException | RuntimeException notJson) {
            return findViolation(decodeBackslashEscapes(value));
        }
    }

    /**
     * Whether a JSON reader would accept the start of the value: Jackson reads the
     * first value and ignores what follows it, so the end of the value does not
     * matter.
     */
    private static boolean looksLikeJson(String value) {
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            return false;
        }
        char first = trimmed.charAt(0);
        return first == '{' || first == '[' || first == '"';
    }

    /**
     * Reads a JSON or YAML document to its end. An array item has no field name, so
     * it is always read, even next to a password field.
     */
    private static Violation findViolationInTokens(JsonParser parser, int depth) throws IOException {
        JsonToken token;
        while ((token = parser.nextToken()) != null) {
            if (token == JsonToken.FIELD_NAME) {
                String rule = findViolation(parser.currentName());
                if (rule != null) {
                    return new Violation(parser.currentName(), rule);
                }
            } else if (token == JsonToken.VALUE_STRING) {
                String field = parser.currentName();
                if (isUninspectedName(field)) {
                    continue;
                }
                String rule = findViolationInValue(parser.getText(), depth);
                if (rule != null) {
                    return new Violation(field == null ? ARRAY_ITEM : field, rule);
                }
            }
        }
        return null;
    }

    /**
     * Decodes the escapes JSON and YAML strings use for characters. Only used for
     * detection.
     */
    static String decodeBackslashEscapes(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        StringBuilder decoded = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 >= value.length()) {
                decoded.append(c);
                i++;
                continue;
            }
            char kind = value.charAt(i + 1);
            int hexDigits = kind == 'u' ? 4 : kind == 'x' ? 2 : 0;
            if (hexDigits > 0 && i + 2 + hexDigits <= value.length()) {
                int code = 0;
                int j = i + 2;
                for (; j < i + 2 + hexDigits; j++) {
                    int digit = asciiDigit(value.charAt(j), true);
                    if (digit < 0) {
                        break;
                    }
                    code = code * 16 + digit;
                }
                if (j == i + 2 + hexDigits) {
                    decoded.append((char) code);
                    i = j;
                    continue;
                }
            }
            switch (kind) {
            case 't':
                decoded.append('\t');
                break;
            case 'n':
                decoded.append('\n');
                break;
            case 'r':
                decoded.append('\r');
                break;
            case '/':
            case '"':
            case '\'':
            case '\\':
                decoded.append(kind);
                break;
            default:
                decoded.append(c).append(kind);
            }
            i += 2;
        }
        return decoded.toString();
    }

    /**
     * Whether a value is a script URL once a browser has trimmed it: leading spaces
     * and control characters go, and a tab, newline or other control character
     * inside is dropped ({@code java<tab>script:} runs). A data URL counts only as
     * HTML ({@code data:text/html,} or {@code ;base64,}), so a note reading "Data:
     * text/html export attached" passes.
     */
    static boolean isScriptUrl(String value) {
        int length = value.length();
        int i = 0;
        while (i < length && value.charAt(i) <= ' ') {
            i++;
        }
        StringBuilder scheme = new StringBuilder(12);
        while (i < length && scheme.length() < 12) {
            char c = toAsciiLower(value.charAt(i++));
            if (c < ' ' || c == 0x7f) {
                continue;
            }
            scheme.append(c);
            if (c == ':') {
                break;
            }
        }
        String found = scheme.toString();
        if (found.equals("javascript:") || found.equals("vbscript:") || found.equals("livescript:")) {
            return true;
        }
        if (!found.equals("data:")) {
            return false;
        }
        while (i < length && value.charAt(i) <= ' ') {
            i++;
        }
        StringBuilder mediaType = new StringBuilder(9);
        while (i < length && mediaType.length() < 9) {
            char c = toAsciiLower(value.charAt(i++));
            if (c < ' ' || c == 0x7f) {
                continue;
            }
            mediaType.append(c);
        }
        if (!mediaType.toString().equals("text/html")) {
            return false;
        }
        while (i < length && value.charAt(i) <= ' ') {
            i++;
        }
        return i >= length || value.charAt(i) == ',' || value.charAt(i) == ';';
    }

    /**
     * Decodes character references the way a browser does: numeric ones with or
     * without their semicolon, the named ones that produce ASCII punctuation, and
     * the legacy names a browser accepts without a semicolon. Only used for
     * detection; the stored value is unchanged.
     */
    static String decodeCharacterReferences(String value) {
        if (value.indexOf('&') < 0) {
            return value;
        }
        StringBuilder decoded = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            int consumed = c == '&' ? decodeReference(value, i, decoded) : 0;
            if (consumed == 0) {
                decoded.append(c);
                i++;
            } else {
                i += consumed;
            }
        }
        return decoded.toString();
    }

    private static int decodeReference(String value, int ampersand, StringBuilder decoded) {
        int length = value.length();
        int i = ampersand + 1;
        if (i < length && value.charAt(i) == '#') {
            i++;
            boolean hex = i < length && (value.charAt(i) == 'x' || value.charAt(i) == 'X');
            if (hex) {
                i++;
            }
            int digitsStart = i;
            long codePoint = 0;
            while (i < length) {
                int digit = asciiDigit(value.charAt(i), hex);
                if (digit < 0) {
                    break;
                }
                codePoint = Math.min(codePoint * (hex ? 16 : 10) + digit, 0x110000);
                i++;
            }
            if (i == digitsStart) {
                return 0;
            }
            if (i < length && value.charAt(i) == ';') {
                i++;
            }
            int character = (int) codePoint;
            if (character == 0 || character > Character.MAX_CODE_POINT
                    || (character >= Character.MIN_SURROGATE && character <= Character.MAX_SURROGATE)) {
                character = 0xfffd;
            }
            decoded.appendCodePoint(character);
            return i - ampersand;
        }
        int nameStart = i;
        while (i < length && i - nameStart < 32 && isAsciiAlphanumeric(value.charAt(i))) {
            i++;
        }
        String name = value.substring(nameStart, i);
        if (i < length && value.charAt(i) == ';' && NAMED_REFERENCES.containsKey(name)) {
            decoded.append(NAMED_REFERENCES.get(name));
            return i + 1 - ampersand;
        }
        for (String legacy : LEGACY_REFERENCES) {
            if (name.startsWith(legacy)) {
                decoded.append(NAMED_REFERENCES.get(legacy));
                return 1 + legacy.length();
            }
        }
        return 0;
    }

    private static int asciiDigit(char c, boolean hex) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (hex && c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (hex && c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static boolean isAsciiAlphanumeric(char c) {
        return isAsciiAlpha(c) || (c >= '0' && c <= '9');
    }

    private static boolean isAsciiAlpha(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static char toAsciiLower(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
    }

    private static boolean isHtmlWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    /** Any on* name inside a tag, unless it is a word that names no event. */
    private static boolean isOnAttribute(String attributeName) {
        if (attributeName.length() <= 2 || !attributeName.startsWith("on") || INERT_ON_WORDS.contains(attributeName)) {
            return false;
        }
        for (int i = 2; i < attributeName.length(); i++) {
            char c = attributeName.charAt(i);
            if (c < 'a' || c > 'z') {
                return false;
            }
        }
        return true;
    }

    private static boolean isEventHandler(String attributeName) {
        if (EVENT_HANDLERS.contains(attributeName)) {
            return true;
        }
        for (String prefix : VENDOR_HANDLER_PREFIXES) {
            if (attributeName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Text to read, how many decodings or nestings produced it, and whether it is
     * page content already (what follows a tag a quote broke out of), which is not
     * read for a further breakout.
     */
    private record Fragment(String text, int depth, boolean content) {
    }

    /**
     * One pass over a fragment, following the HTML tokenizer's data, tag,
     * attribute, comment and raw-text states. Text that needs another reading (a
     * decoded text run, an attribute value, a comment's content, raw text) is
     * queued rather than read recursively. In breakout mode the fragment is read as
     * the rest of a tag whose quoted attribute it has just closed.
     */
    private static final class Tokenizer {
        private final String text;
        private final int length;
        private final int depth;
        private final Deque<Fragment> pending;
        private final boolean binary;
        private final boolean breakout;
        private final boolean content;
        private int pos;

        Tokenizer(Fragment fragment, Deque<Fragment> pending, boolean binary, boolean breakout) {
            this.text = fragment.text();
            this.length = text.length();
            this.depth = fragment.depth();
            this.content = fragment.content();
            this.pending = pending;
            this.binary = binary;
            this.breakout = breakout;
        }

        String run() {
            if (!breakout && !content) {
                String rule = quoteBreakout();
                if (rule == null && text.contains("<![CDATA[")) {
                    rule = readAgain(unwrapCdata(text));
                }
                if (rule != null) {
                    return rule;
                }
            }
            int dataStart = 0;
            while (pos < length) {
                if (text.charAt(pos) != '<' || !opensMarkup(pos)) {
                    pos++;
                    continue;
                }
                String rule = data(dataStart, pos);
                if (rule == null) {
                    rule = markup();
                }
                if (rule != null) {
                    return rule;
                }
                dataStart = pos;
            }
            return data(dataStart, length);
        }

        /**
         * Reads attributes from {@code start} as if a quoted attribute had just closed
         * there.
         */
        String attributesAfterQuote(int start) {
            return attributes(start, "");
        }

        private boolean opensMarkup(int at) {
            if (at + 1 >= length) {
                return false;
            }
            char next = text.charAt(at + 1);
            if (isAsciiAlpha(next) || next == '!' || next == '?') {
                return true;
            }
            return next == '/' && at + 2 < length;
        }

        private String markup() {
            char next = text.charAt(pos + 1);
            if (next == '!') {
                int after = pos + 2;
                if (text.startsWith("--", after)) {
                    return comment(after + 2);
                }
                if (text.regionMatches(true, after, "doctype", 0, 7)) {
                    return "doctype";
                }
                return bogusComment(after);
            }
            if (next == '?') {
                return bogusComment(pos + 1);
            }
            if (next == '/') {
                char third = text.charAt(pos + 2);
                if (isAsciiAlpha(third)) {
                    return tag(pos + 2, true);
                }
                if (third == '>') {
                    pos += 3;
                    return null;
                }
                return bogusComment(pos + 2);
            }
            return tag(pos + 1, false);
        }

        /**
         * A comment ends at the first {@code -->} or {@code --!>}, found in one forward
         * pass so that many unclosed comments cannot make the scan quadratic.
         */
        private String comment(int start) {
            if (start < length && text.charAt(start) == '>') {
                pos = start + 1;
                return null;
            }
            if (start + 1 < length && text.charAt(start) == '-' && text.charAt(start + 1) == '>') {
                pos = start + 2;
                return null;
            }
            int contentEnd = length;
            pos = length;
            int i = start;
            while (i + 2 < length) {
                if (text.charAt(i) == '-' && text.charAt(i + 1) == '-') {
                    if (text.charAt(i + 2) == '>') {
                        contentEnd = i;
                        pos = i + 3;
                        break;
                    }
                    if (text.charAt(i + 2) == '!' && i + 3 < length && text.charAt(i + 3) == '>') {
                        contentEnd = i;
                        pos = i + 4;
                        break;
                    }
                }
                i++;
            }
            return readAgain(text.substring(start, contentEnd));
        }

        private String bogusComment(int start) {
            int close = text.indexOf('>', start);
            int contentEnd = close < 0 ? length : close;
            pos = close < 0 ? length : close + 1;
            return readAgain(text.substring(start, contentEnd));
        }

        private String tag(int nameStart, boolean endTag) {
            int i = nameStart;
            StringBuilder name = new StringBuilder();
            while (i < length) {
                char c = text.charAt(i);
                if (isHtmlWhitespace(c) || c == '/' || c == '>') {
                    break;
                }
                name.append(toAsciiLower(c));
                i++;
            }
            String tagName = name.toString();
            if (ACTIVE_ELEMENTS.contains(tagName)) {
                pos = i;
                return "active-element";
            }
            String rule = attributes(i, tagName);
            if (rule == null && !endTag && RAW_TEXT_ELEMENTS.contains(tagName)) {
                rule = rawText(tagName);
            }
            return rule;
        }

        private String attributes(int start, String tagName) {
            Set<String> riskAttributes = ELEMENT_RISK_ATTRIBUTES.getOrDefault(tagName, Set.of());
            int i = start;
            while (i < length) {
                char c = text.charAt(i);
                if (isHtmlWhitespace(c) || c == '/') {
                    i++;
                    continue;
                }
                if (c == '>') {
                    pos = i + 1;
                    return null;
                }
                StringBuilder attributeName = new StringBuilder();
                if (c == '=') {
                    attributeName.append('=');
                    i++;
                }
                while (i < length) {
                    c = text.charAt(i);
                    if (isHtmlWhitespace(c) || c == '/' || c == '>' || c == '=') {
                        break;
                    }
                    attributeName.append(toAsciiLower(c));
                    i++;
                }
                while (i < length && isHtmlWhitespace(text.charAt(i))) {
                    i++;
                }
                if (i >= length || text.charAt(i) != '=') {
                    continue;
                }
                i++;
                while (i < length && isHtmlWhitespace(text.charAt(i))) {
                    i++;
                }
                String value;
                if (i < length && (text.charAt(i) == '"' || text.charAt(i) == '\'')) {
                    int close = text.indexOf(text.charAt(i), i + 1);
                    int valueEnd = close < 0 ? length : close;
                    value = decodeCharacterReferences(text.substring(i + 1, valueEnd));
                    i = close < 0 ? length : close + 1;
                } else {
                    int valueStart = i;
                    while (i < length && !isHtmlWhitespace(text.charAt(i)) && text.charAt(i) != '>') {
                        i++;
                    }
                    value = decodeCharacterReferences(text.substring(valueStart, i));
                }
                String rule = attribute(riskAttributes, attributeName.toString(), value);
                if (rule != null) {
                    pos = i;
                    return rule;
                }
            }
            pos = length;
            return null;
        }

        private String attribute(Set<String> riskAttributes, String name, String value) {
            if (riskAttributes.contains(name)) {
                return "attribute-element";
            }
            if (breakout ? isEventHandler(name) : isOnAttribute(name)) {
                return "event-handler";
            }
            if (isScriptUrl(value)) {
                return "script-url";
            }
            return breakout ? null : readAgain(value);
        }

        /**
         * A browser reads what follows these elements as text up to their own end tag;
         * markup after that end tag is live again. The text is checked as text, read
         * again as markup for readers that do not know these elements, and the scan
         * resumes at the end tag. Without an end tag (an XML {@code <title/>}, or
         * {@code plaintext}) the rest is text to a browser, so the scan simply goes on
         * reading it as markup, which keeps a document of many such elements from
         * nesting one reading inside another.
         */
        private String rawText(String tagName) {
            int start = pos;
            int end = -1;
            if (!tagName.equals("plaintext")) {
                int search = start;
                while (end < 0) {
                    int close = text.indexOf("</", search);
                    if (close < 0) {
                        break;
                    }
                    int after = close + 2 + tagName.length();
                    if (after < length && text.regionMatches(true, close + 2, tagName, 0, tagName.length())) {
                        char c = text.charAt(after);
                        if (isHtmlWhitespace(c) || c == '/' || c == '>') {
                            end = close;
                        }
                    }
                    search = close + 2;
                }
            }
            if (end < 0) {
                return isScriptUrl(text.substring(start)) ? "script-url" : null;
            }
            String rule = data(start, end);
            if (rule == null) {
                rule = readAgain(text.substring(start, end));
            }
            pos = end;
            return rule;
        }

        private String data(int start, int end) {
            if (start >= end) {
                return null;
            }
            String run = text.substring(start, end);
            if (isScriptUrl(run)) {
                return "script-url";
            }
            if (run.indexOf('&') < 0) {
                return null;
            }
            String decoded = decodeCharacterReferences(run);
            if (decoded.equals(run)) {
                return null;
            }
            if (isScriptUrl(decoded)) {
                return "script-url";
            }
            return readAgain(decoded);
        }

        /**
         * A value written into a quoted attribute ends that attribute at its first
         * matching quote, wherever that quote sits in the value (inside what reads as a
         * comment or another attribute here); what follows is read as the rest of the
         * tag.
         */
        private String quoteBreakout() {
            for (char quote : new char[] { '"', '\'' }) {
                int at = text.indexOf(quote);
                if (at < 0) {
                    continue;
                }
                Tokenizer rest = new Tokenizer(new Fragment(text, depth, false), pending, binary, true);
                String rule = rest.attributesAfterQuote(at + 1);
                if (rule != null) {
                    return rule;
                }
                if (rest.pos < length) {
                    pending.push(new Fragment(text.substring(rest.pos), depth, true));
                }
            }
            return null;
        }

        /**
         * An XML reader joins a CDATA section's text to the text around it, so
         * {@code <![CDATA[<]]>img ...>} reads as a tag to it while a browser reads a
         * comment and text. The value is read again with each section replaced by its
         * text.
         */
        private static String unwrapCdata(String value) {
            StringBuilder unwrapped = new StringBuilder(value.length());
            int i = 0;
            while (i < value.length()) {
                int open = value.indexOf("<![CDATA[", i);
                if (open < 0) {
                    unwrapped.append(value, i, value.length());
                    break;
                }
                unwrapped.append(value, i, open);
                int close = value.indexOf("]]>", open + 9);
                int contentEnd = close < 0 ? value.length() : close;
                unwrapped.append(value, open + 9, contentEnd);
                i = close < 0 ? value.length() : close + 3;
            }
            return unwrapped.toString();
        }

        private String readAgain(String content) {
            if (breakout || (content.indexOf('<') < 0 && content.indexOf('&') < 0)) {
                return null;
            }
            if (depth >= MAX_DECODING_DEPTH) {
                return binary ? null : "nested-markup";
            }
            pending.push(new Fragment(content, depth + 1, false));
            return null;
        }
    }
}
