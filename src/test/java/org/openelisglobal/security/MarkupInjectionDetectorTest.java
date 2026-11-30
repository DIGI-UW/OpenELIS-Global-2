package org.openelisglobal.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

public class MarkupInjectionDetectorTest {

    private static final List<String> ATTACKS = List.of( //
            "<script>alert(1)</script>", //
            "<SCRIPT SRC=//evil.example/x.js></SCRIPT>", //
            "Result normal</script><script>alert(1)</script>", //
            "<script\n>alert(1)</script>", //
            "<script/src=//evil.example/x.js>", //
            "<img src=x onerror=alert(1)>", //
            "<IMG SRC=x ONERROR=\"alert(1)\">", //
            "<img/src=x/onerror=alert(1)>", //
            "<img src=x onerror\n=alert(1)>", //
            "<svg onload=alert(1)>", //
            "<svg><animate onbegin=alert(1) attributeName=x></svg>", //
            "<body onload=alert(1)>", //
            "<div style=\"color:red\" onmouseover=alert(1)>hover</div>", //
            "<details open ontoggle=alert(1)>", //
            "<x-custom onclick=alert(1)>click</x-custom>", //
            "<input autofocus onfocus=alert(1)>", //
            "<iframe src=//evil.example></iframe>", //
            "<iframe srcdoc=\"&lt;script&gt;alert(1)&lt;/script&gt;\"></iframe>", //
            "<object data=//evil.example/x.swf></object>", //
            "<embed src=//evil.example/x.swf>", //
            "<applet code=x>", //
            "<math><maction actiontype=statusline>x</maction></math>", //
            "<style>@import 'https://evil.example/x.css';</style>", //
            "<noscript><p title=\"</noscript><img src=x onerror=alert(1)>\">", //
            "<a href=\"javascript:alert(1)\">results</a>", //
            "<a href=\"JaVaScRiPt:alert(1)\">results</a>", //
            "<a href=\"java\tscript:alert(1)\">results</a>", //
            "<a href=\" javascript:alert(1)\">results</a>", //
            "<a href=\"&#106;avascript:alert(1)\">results</a>", //
            "<a href=\"&#x6A;avascript:alert(1)\">results</a>", //
            "<a href=\"&#0000106&#0000097vascript:alert(1)\">results</a>", //
            "<a href=\"javascript&colon;alert(1)\">results</a>", //
            "<a href='vbscript:msgbox(1)'>results</a>", //
            "<a href=\"data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==\">results</a>", //
            "<form action=\"https://evil.example/collect\"><button>Login</button></form>", //
            "<base href=\"https://evil.example/\">", //
            "<meta http-equiv=\"refresh\" content=\"0;url=https://evil.example\">", //
            "<link rel=stylesheet href=//evil.example/x.css>", //
            "javascript:alert(1)", //
            "  JavaScript:alert(document.cookie)", //
            "java\nscript:alert(1)", //
            "&#106;avascript:alert(1)", //
            "vbscript:msgbox(1)");

    private static final List<String> LABORATORY_TEXT = List.of( //
            "onset=2 days, fever and chills", //
            "online=yes; result phoned to ward", //
            "Note: see section on=3", //
            "expression (gene) upregulated", //
            "expression(BRCA1) not detected", //
            "<5", //
            "< 10 copies/mL", //
            ">1:64", //
            "Result <LOD; repeat on a fresh sample", //
            "Result <LOQ online review pending", //
            "HbA1c < 7.0 % and glucose > 11 mmol/L", //
            "a<b and c>d", //
            "<base pair coverage 30x>", //
            "< script handling note", //
            "Patient's <reason onset> unknown", //
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==", //
            "https://openelis-global.org/docs?page=1&lang=fr", //
            "mailto:lab@example.org", //
            "Ékoué N'Guessan, réanalyse prévue à 14h", //
            "Use JavaScript to export the worklist", //
            "javascript is not needed here", //
            "&lt;script&gt;alert(1)&lt;/script&gt;", //
            "&#60;script&#62;alert(1)&#60;/script&#62;", //
            "<b>bold</b> and <i>italic</i>", //
            "<a href=\"https://example.org/results\">results</a>", //
            "<div xmlns=\"http://www.w3.org/1999/xhtml\"><p>Generated narrative</p></div>", //
            "x = 5 & y = 6", //
            "Na+ 140, K+ 4.1, Cl- 101", //
            "HIV-1 RNA <50 copies/mL", //
            "p<0.05 versus baseline", //
            "Growth <10^3 CFU/mL", //
            "Target not detected (Ct <40)", //
            "eGFR <=60 mL/min", //
            "<-- see previous result", //
            "Ref: <1:20; result >1:640", //
            "");

    @Test
    public void attacks_areFound() {
        for (String attack : ATTACKS) {
            assertNotNull("not found: " + attack, MarkupInjectionDetector.findViolation(attack));
        }
    }

    @Test
    public void laboratoryText_passes() {
        for (String text : LABORATORY_TEXT) {
            assertNull("refused: " + text, MarkupInjectionDetector.findViolation(text));
        }
        assertNull(MarkupInjectionDetector.findViolation(null));
    }

    @Test
    public void findViolation_namesTheRule() {
        assertEquals("active-element", MarkupInjectionDetector.findViolation("<script>alert(1)</script>"));
        assertEquals("attribute-element", MarkupInjectionDetector.findViolation("<base href=\"//evil.example/\">"));
        assertEquals("event-handler", MarkupInjectionDetector.findViolation("<img src=x onerror=alert(1)>"));
        assertEquals("script-url", MarkupInjectionDetector.findViolation("<a href=\"javascript:alert(1)\">x</a>"));
        assertEquals("script-url", MarkupInjectionDetector.findViolation("javascript:alert(1)"));
    }

    @Test
    public void decodeEntities_decodesSchemeCharactersButNotBrackets() {
        assertEquals("javascript:", MarkupInjectionDetector.decodeEntities("&#106;avascript&colon;"));
        assertEquals("javascript:", MarkupInjectionDetector.decodeEntities("&#x6a;avascript:"));
        assertEquals("&#60;b&#62;", MarkupInjectionDetector.decodeEntities("&#60;b&#62;"));
        assertEquals("&lt;b&gt;", MarkupInjectionDetector.decodeEntities("&lt;b&gt;"));
        assertEquals("&#99999999;", MarkupInjectionDetector.decodeEntities("&#99999999;"));
    }

    private static final String SAMPLE_XML = "<?xml version=\"1.0\" encoding=\"utf-8\"?><samples requiredBy=''>"
            + "<sample sampleID='4' date='30/11/2026' time='09:15' collector='Dr N onsite=yes' tests='401'"
            + " testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId=''"
            + " initialConditionIds='' storageNotes='onshelf=3, prior &lt;5' collectionConditions='on ice=yes'"
            + " locationDetails='Ward 3 (onc)'/></samples>";

    @Test
    public void sampleXml_withUserTextInItsAttributes_passes() {
        assertNull(MarkupInjectionDetector.findViolationInValue(SAMPLE_XML));
        assertNotNull("read as text, the attribute value would look like a handler",
                MarkupInjectionDetector.findViolation(SAMPLE_XML));
    }

    @Test
    public void xmlValues_withMarkupInsideThem_areFound() {
        String[] attacks = { "<samples><sample collector=\"&lt;script&gt;alert(1)&lt;/script&gt;\"/></samples>",
                "<samples><sample onload=\"alert(1)\"/></samples>",
                "<div xmlns=\"http://www.w3.org/1999/xhtml\"><script>alert(1)</script></div>",
                "<div xmlns=\"http://www.w3.org/1999/xhtml\"><a href=\"&#106;avascript:alert(1)\">x</a></div>",
                "<div><img src=\"x\" onerror=\"alert(1)\"/></div>", "<a><![CDATA[<script>alert(1)</script>]]></a>",
                "<note>javascript:alert(1)</note>", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>" };
        for (String attack : attacks) {
            assertNotNull("not found: " + attack, MarkupInjectionDetector.findViolationInValue(attack));
        }
    }

    @Test
    public void xmlWithADoctype_isNotParsed_andIsReadAsText() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>";
        assertNull(MarkupInjectionDetector.findViolationInValue(xxe));
        String xxeWithScript = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e \"y\">]><x><script>a</script></x>";
        assertNotNull(MarkupInjectionDetector.findViolationInValue(xxeWithScript));
    }

    @Test
    public void narrativeXml_withOrdinaryContent_passes() {
        assertNull(MarkupInjectionDetector.findViolationInValue(
                "<div xmlns=\"http://www.w3.org/1999/xhtml\"><p>Haemoglobin <b>121</b> g/L, ref &lt;150</p>"
                        + "<a href=\"https://openelis-global.org\">info</a></div>"));
        assertNull(MarkupInjectionDetector.findViolationInValue("<b>bold</b>"));
        assertNull(MarkupInjectionDetector.findViolationInValue("<base pair coverage 30x>"));
    }

    @Test
    public void xmlCommentsAndInstructions_thatAnHtmlParserEndsEarly_areRead() {
        String[] attacks = { "<x><!--><img src=x onerror=alert(1)>--></x>",
                "<?xml version=\"1.0\"?><!--><img src=x onerror=alert(1)>--><x/>",
                "<x></x><!-- trailing --><!--><svg onload=alert(1)>-->", "<x><?y ><img src=x onerror=alert(1)>?></x>" };
        for (String attack : attacks) {
            assertNotNull("not found: " + attack, MarkupInjectionDetector.findViolationInValue(attack));
        }
        assertNull(MarkupInjectionDetector.findViolationInValue("<x><!-- prior <5, onset=2 days --><y/></x>"));
    }

    @Test
    public void xmlAttribute_withATabOrNewlineInItsScheme_isFound() {
        assertNotNull(MarkupInjectionDetector.findViolationInValue("<a href=\"java\tscript:alert(1)\">x</a>"));
        assertNotNull(MarkupInjectionDetector.findViolationInValue("<a href=\"java\nscript:alert(1)\">x</a>"));
        assertNotNull(MarkupInjectionDetector.findViolationInValue("<a href=\"java&#9;script:alert(1)\">x</a>"));
    }

    @Test
    public void fhirXml_withMetaLinkAndFormElements_passes() {
        String bundle = "<Bundle xmlns=\"http://hl7.org/fhir\"><meta><lastUpdated value=\"2026-11-30\"/></meta>"
                + "<link><relation value=\"self\"/><url value=\"https://example.org/fhir/Patient\"/></link>"
                + "<entry><resource><Medication><form><text value=\"tablet, onset=2 days\"/></form>"
                + "</Medication></resource></entry></Bundle>";
        assertNull(MarkupInjectionDetector.findViolationInValue(bundle));
        assertEquals("attribute-element",
                MarkupInjectionDetector.findViolationInValue("<x><form action=\"https://evil.example/collect\"/></x>"));
        assertEquals("attribute-element",
                MarkupInjectionDetector.findViolationInValue("<x><base href=\"https://evil.example/\"/></x>"));
    }

    @Test
    public void jsonInsideAValue_isDecodedBeforeItIsRead() {
        String[] attacks = { "{\"1\":\"\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"}",
                "[\"ok\",\"\\u003cimg src=x onerror=alert(1)\\u003e\"]",
                "{\"wad\":\"{\\\"x\\\":\\\"\\\\u003csvg onload=alert(1)\\\\u003e\\\"}\"}",
                "{'note':'\\u003cscript\\u003e'}", "{note: \"\\u003cscript\\u003e\"}",
                "\"\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"", "{\"\\u003cscript\\u003e\":1}",
                "[\"ok\", <script>alert(1)</script>]" };
        for (String attack : attacks) {
            assertNotNull("not found: " + attack, MarkupInjectionDetector.findViolationInValue(attack));
        }
        String[] laboratoryText = { "[{\"id\":\"12\",\"note\":\"onset=2 days <5\"}]", "[see note] onset=2 days",
                "\"quoted note\"", "{\"password\":\"<script>\"}", "{\"values\":[\"<5\",\">1:64\"]}", "[]", "{a<b}" };
        for (String text : laboratoryText) {
            assertNull("refused: " + text, MarkupInjectionDetector.findViolationInValue(text));
        }
    }

    @Test
    public void jsonBodies_areReadLeniently_andAsTextWhenUnreadable() {
        String[] attacks = { "{'note':'<script>alert(1)</script>'}", "{note: \"<script>alert(1)</script>\"}",
                "{\"n\": NaN, \"note\": \"<script>alert(1)</script>\"}",
                "// comment\n{\"note\": \"<script>alert(1)</script>\"}", "{\"a\": 1,, \"note\": \"<svg onload=1>\"}",
                "{\"note\"=>\"<script>alert(1)</script>\"}" };
        for (String attack : attacks) {
            assertNotNull("not found: " + attack,
                    MarkupInjectionDetector.findViolationInJson(attack.getBytes(StandardCharsets.UTF_8)));
        }
        assertNull(MarkupInjectionDetector
                .findViolationInJson("{\"note\": \"onset=2 days\" broken".getBytes(StandardCharsets.UTF_8)));
        assertEquals(MarkupInjectionDetector.ARRAY_ITEM,
                MarkupInjectionDetector.findViolationInJson("[\"<script>\"]".getBytes(StandardCharsets.UTF_8)).field());
    }

    @Test
    public void textValues_areReadAsBefore() {
        assertNotNull(MarkupInjectionDetector.findViolationInValue("<img src=x onerror=alert(1)>"));
        assertNull(MarkupInjectionDetector.findViolationInValue("onset=2 days <5"));
        assertNull(MarkupInjectionDetector.findViolationInValue(null));
    }
}
