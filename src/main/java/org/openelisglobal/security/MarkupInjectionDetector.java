package org.openelisglobal.security;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.ProcessingInstruction;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

/**
 * Finds markup that would run script if a value were ever written into a page
 * without escaping. It looks only for markup a browser executes: script-capable
 * elements, event-handler attributes inside a tag, script URLs inside a tag
 * attribute, and a value that is itself a script URL.
 *
 * Laboratory text stays untouched on purpose: a bare {@code <} or {@code >}
 * ({@code <5}, {@code >1:64}), words such as {@code onset=2 days} or
 * {@code expression (gene)}, base64 data URIs for photos, and accented text
 * never match, because none of them forms a tag or a script URL.
 *
 * A value that is a well-formed XML document (the order entry's sample XML, a
 * FHIR narrative) is read as XML instead: each attribute value, text node,
 * comment and processing instruction is checked on its own, together with
 * script-capable element names and on* attribute names, so user text inside an
 * attribute such as {@code collector='Dr N onsite=yes'} is not mistaken for an
 * event handler. A value that is JSON (a form field some controllers parse
 * again) is read as JSON, so an escaped {@code <script} inside it is seen as
 * the {@code <script} it becomes. JSON is read leniently (single quotes,
 * comments, NaN), so nothing a stricter reader accepts escapes the check; what
 * even the lenient reader cannot parse is read as text.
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
     * How many documents inside documents are opened before the rest is read as
     * text.
     */
    private static final int MAX_NESTING = 5;

    private static final Pattern UNINSPECTED_NAME = Pattern.compile("(?i).*(password|passwd|_csrf).*");

    private static final JsonFactory LENIENT_JSON = JsonFactory.builder().enable(JsonReadFeature.ALLOW_JAVA_COMMENTS,
            JsonReadFeature.ALLOW_YAML_COMMENTS, JsonReadFeature.ALLOW_SINGLE_QUOTES,
            JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES, JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS,
            JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER, JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS,
            JsonReadFeature.ALLOW_LEADING_DECIMAL_POINT_FOR_NUMBERS, JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS,
            JsonReadFeature.ALLOW_MISSING_VALUES, JsonReadFeature.ALLOW_TRAILING_COMMA).build();

    private static final Pattern LOOKS_LIKE_JSON = Pattern.compile("^\\s*([\\[{][\\s\\S]*[\\]}]|\"[\\s\\S]*\")\\s*$");

    /** Elements that run or embed active content wherever they appear. */
    private static final Pattern ACTIVE_ELEMENT = Pattern.compile(
            "</?(script|iframe|frame|frameset|object|embed|applet|svg|math|style|noscript)(?![a-z0-9-])",
            Pattern.CASE_INSENSITIVE);

    /**
     * Elements that are harmful through their attributes (a base or form target, a
     * meta refresh, a stylesheet link); a bare word such as "<base pair" has no
     * attribute and is left alone.
     */
    private static final Pattern ATTRIBUTE_ELEMENT = Pattern.compile("<(base|meta|link|form)(?![a-z0-9-])[^<>]*=",
            Pattern.CASE_INSENSITIVE);

    /**
     * An on* event-handler attribute inside a tag, e.g.
     * {@code <img src=x onerror=...>}.
     */
    private static final Pattern EVENT_HANDLER = Pattern.compile("<[a-z!/?][^<>]*?[\\s\"'/]on[a-z]+\\s*=",
            Pattern.CASE_INSENSITIVE);

    /** A script URL in a tag attribute, e.g. {@code <a href="javascript:...">}. */
    private static final Pattern SCRIPT_URL_IN_TAG = Pattern.compile(
            "<[a-z][^<>]*?(href|src|action|formaction|data|background|poster|srcdoc|lowsrc|dynsrc|xlink:href|content)"
                    + "\\s*=\\s*[\"'`]?\\s*(javascript|vbscript|livescript|data\\s*:\\s*text/html)",
            Pattern.CASE_INSENSITIVE);

    /** A value that is a script URL, for fields later used as a link. */
    private static final Pattern SCRIPT_URL_VALUE = Pattern.compile("^(javascript|vbscript|livescript)\\s*:",
            Pattern.CASE_INSENSITIVE);

    /**
     * Characters a browser drops anywhere in a URL ("java&#9;script:" still runs).
     */
    private static final Pattern URL_DROPPED_CHARS = Pattern.compile("[\\x00-\\x1f\\x7f]");

    /** Characters a browser trims from the start of a URL. */
    private static final Pattern URL_LEADING_CHARS = Pattern.compile("^[\\x00-\\x20]+");

    private static final Pattern LOOKS_LIKE_XML = Pattern
            .compile("^\\s*(<\\?xml|<[A-Za-z_][\\w.:-]*[\\s/>])[\\s\\S]*>\\s*$");

    private static final Set<String> ACTIVE_ELEMENT_NAMES = Set.of("script", "iframe", "frame", "frameset", "object",
            "embed", "applet", "svg", "math", "style", "noscript");

    /**
     * Harmful only through an attribute, as in the text rule: a FHIR resource's
     * {@code <meta>}, {@code <link>} or {@code <form>} holds child elements and
     * passes.
     */
    private static final Set<String> ATTRIBUTE_ELEMENT_NAMES = Set.of("base", "meta", "link", "form");

    private static final Pattern EVENT_ATTRIBUTE_NAME = Pattern.compile("^on[a-z]+$", Pattern.CASE_INSENSITIVE);

    private static final DocumentBuilderFactory XML_FACTORY = secureXmlFactory();

    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x[0-9a-f]+|[0-9]+);?", Pattern.CASE_INSENSITIVE);

    private MarkupInjectionDetector() {
    }

    /**
     * Whether a field is left unread: a password is never displayed, and a CSRF
     * token is not user text.
     */
    public static boolean isUninspectedName(String name) {
        return name != null && UNINSPECTED_NAME.matcher(name).matches();
    }

    /**
     * Checks a request value: a well-formed XML document is read node by node, a
     * JSON document token by token, anything else as text (see
     * {@link #findViolation(String)}).
     *
     * @return the name of the rule the value breaks, or {@code null}
     */
    public static String findViolationInValue(String value) {
        return findViolationInValue(value, 0);
    }

    /**
     * Checks every field name and string value of a JSON body, detecting its
     * Unicode encoding the way the JSON reader does.
     *
     * @return the first violation, or {@code null}
     */
    public static Violation findViolationInJson(byte[] json) {
        if (json.length == 0) {
            return null;
        }
        try (JsonParser parser = LENIENT_JSON.createParser(json)) {
            return findViolationInJson(parser, 0);
        } catch (IOException unreadable) {
            return asBody(findViolation(new String(json, StandardCharsets.UTF_8)));
        }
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
            return findViolationInJson(parser, 0);
        } catch (IOException unreadable) {
            return asBody(findViolation(json));
        }
    }

    private static Violation asBody(String rule) {
        return rule == null ? null : new Violation(BODY, rule);
    }

    private static String findViolationInValue(String value, int depth) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (depth < MAX_NESTING) {
            if (value.indexOf('<') >= 0 && LOOKS_LIKE_XML.matcher(value).matches()) {
                Document document = parseXml(value);
                if (document != null) {
                    String rule = findViolationInXml(document);
                    return rule != null ? rule : findScriptUrlInTag(value);
                }
            }
            if (LOOKS_LIKE_JSON.matcher(value).matches()) {
                try (JsonParser parser = LENIENT_JSON.createParser(value)) {
                    Violation violation = findViolationInJson(parser, depth + 1);
                    return violation == null ? null : violation.rule();
                } catch (IOException notJson) {
                    return findViolation(value);
                }
            }
        }
        return findViolation(value);
    }

    /**
     * Reads a JSON document to its end. An array item has no field name, so it is
     * always read, even next to a password field.
     */
    private static Violation findViolationInJson(JsonParser parser, int depth) throws IOException {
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
     * @return the name of the rule the value breaks, or {@code null} when the value
     *         is safe to store
     */
    public static String findViolation(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (value.indexOf('<') >= 0) {
            if (ACTIVE_ELEMENT.matcher(value).find()) {
                return "active-element";
            }
            if (ATTRIBUTE_ELEMENT.matcher(value).find()) {
                return "attribute-element";
            }
            if (EVENT_HANDLER.matcher(value).find()) {
                return "event-handler";
            }
        }
        String compact = URL_DROPPED_CHARS.matcher(decodeEntities(value)).replaceAll("");
        if (compact.indexOf('<') >= 0 && SCRIPT_URL_IN_TAG.matcher(compact).find()) {
            return "script-url";
        }
        if (SCRIPT_URL_VALUE.matcher(URL_LEADING_CHARS.matcher(compact).replaceAll("")).find()) {
            return "script-url";
        }
        return null;
    }

    /**
     * A script URL in a tag attribute, read from the raw text. An XML reader turns
     * a tab or newline in an attribute into a space, which a browser reading the
     * same text as HTML would drop instead ({@code href="java<tab>script:"} runs),
     * so a value read as XML is also checked as written.
     */
    private static String findScriptUrlInTag(String value) {
        String compact = URL_DROPPED_CHARS.matcher(decodeEntities(value)).replaceAll("");
        return SCRIPT_URL_IN_TAG.matcher(compact).find() ? "script-url" : null;
    }

    /**
     * Reads every node of a parsed XML value. A comment or processing instruction
     * is checked too: an HTML parser ends {@code <!-->} and {@code <?x >} at their
     * first {@code >}, so markup after it would run.
     */
    private static String findViolationInXml(Node node) {
        switch (node.getNodeType()) {
        case Node.DOCUMENT_NODE:
            for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
                String rule = findViolationInXml(child);
                if (rule != null) {
                    return rule;
                }
            }
            return null;
        case Node.COMMENT_NODE:
            return findViolation(node.getNodeValue());
        case Node.PROCESSING_INSTRUCTION_NODE:
            ProcessingInstruction instruction = (ProcessingInstruction) node;
            return findViolation(instruction.getTarget() + " " + instruction.getData());
        case Node.ELEMENT_NODE:
            String name = (node.getLocalName() == null ? node.getNodeName() : node.getLocalName())
                    .toLowerCase(Locale.ROOT);
            if (ACTIVE_ELEMENT_NAMES.contains(name)) {
                return "active-element";
            }
            NamedNodeMap attributes = node.getAttributes();
            for (int i = 0; i < attributes.getLength(); i++) {
                Attr attribute = (Attr) attributes.item(i);
                if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                    continue;
                }
                if (ATTRIBUTE_ELEMENT_NAMES.contains(name)) {
                    return "attribute-element";
                }
                String attributeName = attribute.getLocalName() == null ? attribute.getName()
                        : attribute.getLocalName();
                if (EVENT_ATTRIBUTE_NAME.matcher(attributeName).matches()) {
                    return "event-handler";
                }
                String rule = findViolation(attribute.getValue());
                if (rule != null) {
                    return rule;
                }
            }
            for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
                String rule = findViolationInXml(child);
                if (rule != null) {
                    return rule;
                }
            }
            return null;
        case Node.TEXT_NODE:
        case Node.CDATA_SECTION_NODE:
            return findViolation(node.getNodeValue());
        default:
            return null;
        }
    }

    private static Document parseXml(String value) {
        try {
            DocumentBuilder builder = XML_FACTORY.newDocumentBuilder();
            builder.setErrorHandler(SILENT_ERRORS);
            return builder.parse(new InputSource(new StringReader(value)));
        } catch (Exception notXml) {
            return null;
        }
    }

    private static final ErrorHandler SILENT_ERRORS = new ErrorHandler() {
        @Override
        public void warning(SAXParseException exception) {
        }

        @Override
        public void error(SAXParseException exception) throws SAXParseException {
            throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXParseException {
            throw exception;
        }
    };

    private static DocumentBuilderFactory secureXmlFactory() {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("XML parser cannot be secured", e);
        }
        return factory;
    }

    /**
     * Decodes the character references a browser decodes inside an attribute before
     * it reads a URL scheme, so {@code &#106;avascript:} is seen as
     * {@code javascript:}. {@code &lt;} stays encoded: an encoded bracket never
     * opens a tag. Only used for detection; the stored value is unchanged.
     */
    static String decodeEntities(String value) {
        if (value.indexOf('&') < 0) {
            return value;
        }
        Matcher matcher = NUMERIC_ENTITY.matcher(value);
        StringBuilder decoded = new StringBuilder();
        while (matcher.find()) {
            String code = matcher.group(1);
            int codePoint;
            try {
                codePoint = code.charAt(0) == 'x' || code.charAt(0) == 'X' ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code);
            } catch (NumberFormatException e) {
                codePoint = -1;
            }
            boolean decodable = Character.isValidCodePoint(codePoint) && codePoint != '<' && codePoint != '>';
            String replacement = decodable ? new String(Character.toChars(codePoint)) : matcher.group();
            matcher.appendReplacement(decoded, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(decoded);
        return decoded.toString().replace("&colon;", ":").replace("&Tab;", "\t").replace("&NewLine;", "\n")
                .replace("&lpar;", "(").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }
}
