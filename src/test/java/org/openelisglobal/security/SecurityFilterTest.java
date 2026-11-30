package org.openelisglobal.security;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockMultipartHttpServletRequest;
import org.springframework.mock.web.MockPart;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

public class SecurityFilterTest {

    private static final String ATTACK = "<img src=x onerror=alert(1)>";
    private static final String LAB_NOTE = "onset=2 days, expression (gene) <5, réanalyse à 14h";

    private final SecurityFilter filter = new SecurityFilter();

    private MockHttpServletResponse run(MockHttpServletRequest request, MockFilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private static MockHttpServletRequest json(String method, String body) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/rest/anything");
        request.setContentType("application/json");
        request.setCharacterEncoding("UTF-8");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private static void assertRefused(MockHttpServletResponse response, MockFilterChain chain) throws Exception {
        assertEquals(400, response.getStatus());
        assertNull("the request must not reach the controller", chain.getRequest());
        assertTrue(response.getContentType().startsWith("application/json"));
        assertTrue(response.getContentAsString().contains(SecurityFilter.MESSAGE_KEY));
    }

    @Test
    public void formField_withMarkup_isRefused() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/SampleEdit");
        request.addParameter("note", ATTACK);
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void formField_withLaboratoryText_reachesTheController() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/SampleEdit");
        request.addParameter("note", LAB_NOTE);
        request.addParameter("result", "<5");
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = run(request, chain);
        assertEquals(200, response.getStatus());
        assertSame(request, chain.getRequest());
    }

    @Test
    public void queryParameter_onGet_withMarkup_isRefused() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/rest/patient-search");
        request.addParameter("lastName", "<script>alert(1)</script>");
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void parameterName_withMarkup_isRefused() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/SampleEdit");
        request.addParameter("<svg onload=alert(1)>", "x");
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void passwordFields_areNotRead() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/ChangePasswordLogin");
        request.addParameter("password", "<script>x");
        request.addParameter("newPassword", "<svg onload=1>");
        request.addParameter("_csrf", "<script>");
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(request, chain).getStatus());
        assertSame(request, chain.getRequest());
    }

    @Test
    public void jsonBody_withMarkupAtAnyDepth_isRefused() throws Exception {
        String[] bodies = { "{\"note\":\"" + ATTACK + "\"}", //
                "{\"order\":{\"patient\":{\"lastName\":\"<script>alert(1)</script>\"}}}", //
                "{\"notes\":[\"ok\",\"<a href='javascript:alert(1)'>x</a>\"]}", //
                "[\"<svg onload=alert(1)>\"]", //
                "\"javascript:alert(1)\"", //
                "{\"note\":\"\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"}", //
                "{\"<img src=x onerror=alert(1)>\":\"value\"}" };
        for (String body : bodies) {
            MockFilterChain chain = new MockFilterChain();
            MockHttpServletResponse response = run(json("POST", body), chain);
            assertEquals("not refused: " + body, 400, response.getStatus());
            assertNull(chain.getRequest());
        }
    }

    @Test
    public void jsonBody_arrayItemAfterAPasswordField_isStillRead() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(json("POST", "[{\"password\":\"x\"},\"<script>alert(1)</script>\"]"), chain), chain);
    }

    @Test
    public void jsonBody_passwordValue_isNotRead() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = run(json("POST", "{\"password\":\"<script>x\",\"note\":\"ok\"}"), chain);
        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }

    @Test
    public void jsonBody_onPutPatchAndDelete_isRead() throws Exception {
        for (String method : new String[] { "PUT", "PATCH", "DELETE" }) {
            MockFilterChain chain = new MockFilterChain();
            assertEquals(method, 400, run(json(method, "{\"note\":\"" + ATTACK + "\"}"), chain).getStatus());
        }
    }

    @Test
    public void vendorJsonBody_isRead() throws Exception {
        MockHttpServletRequest request = json("POST", "{\"text\":{\"div\":\"<script>alert(1)</script>\"}}");
        request.setContentType("application/fhir+json; charset=UTF-8");
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void cleanJsonBody_reachesTheControllerByteForByte() throws Exception {
        String body = "{\"note\":\"" + LAB_NOTE + "\",\"photo\":\"data:image/png;base64,iVBORw0KGgo=\","
                + "\"values\":[\"<5\",\">1:64\"],\"nested\":{\"n\":1,\"b\":true,\"x\":null}}";
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = run(json("POST", body), chain);
        assertEquals(200, response.getStatus());
        HttpServletRequest forwarded = (HttpServletRequest) chain.getRequest();
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), forwarded.getInputStream().readAllBytes());
        StringBuilder read = new StringBuilder();
        forwarded.getReader().lines().forEach(read::append);
        assertEquals(body, read.toString());
    }

    @Test
    public void emptyJsonBody_reachesTheController() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(json("POST", ""), chain).getStatus());
        assertNotNull(chain.getRequest());
    }

    @Test
    public void malformedJson_isLeftToTheController() throws Exception {
        String body = "{\"note\": \"onset=2 days\" broken";
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(json("POST", body), chain).getStatus());
        HttpServletRequest forwarded = (HttpServletRequest) chain.getRequest();
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), forwarded.getInputStream().readAllBytes());
    }

    @Test
    public void malformedJson_withMarkupBeforeTheBreak_isRefused() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(json("POST", "{\"note\": \"<script>alert(1)</script>\" broken"), chain), chain);
    }

    @Test
    public void jsonBody_thatOnlyALenientReaderAccepts_isStillRead() throws Exception {
        String[] bodies = { "{'note':'<script>alert(1)</script>'}", "{note: \"<script>alert(1)</script>\"}",
                "{\"n\": NaN, \"note\": \"<script>alert(1)</script>\"}",
                "/* c */ {\"note\": \"<script>alert(1)</script>\"}" };
        for (String body : bodies) {
            MockFilterChain chain = new MockFilterChain();
            assertEquals("not refused: " + body, 400, run(json("POST", body), chain).getStatus());
        }
    }

    @Test
    public void jsonInsideAField_isDecodedAndRead() throws Exception {
        MockHttpServletRequest form = new MockHttpServletRequest("POST", "/BatchTestReassignment");
        form.setContentType("application/x-www-form-urlencoded");
        form.addParameter("jsonWad", "{\"1\":\"\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"}");
        MockFilterChain formChain = new MockFilterChain();
        assertRefused(run(form, formChain), formChain);

        MockFilterChain jsonChain = new MockFilterChain();
        assertRefused(run(json("POST", "{\"jsonWad\":\"{\\\"1\\\":\\\"\\\\u003cscript\\\\u003e\\\"}\"}"), jsonChain),
                jsonChain);

        MockFilterChain cleanChain = new MockFilterChain();
        String clean = "{\"jsonWad\":\"{\\\"1\\\":\\\"onset=2 days <5\\\",\\\"2\\\":[\\\"12\\\",\\\"13\\\"]}\"}";
        assertEquals(200, run(json("POST", clean), cleanChain).getStatus());
    }

    @Test
    public void jsonBody_inUtf16_isRead() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rest/anything");
        request.setContentType("application/json");
        request.setContent("{\"note\":\"<script>alert(1)</script>\"}".getBytes(StandardCharsets.UTF_16));
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void jsonBody_inADeclaredSingleByteCharset_isDecodedAsDeclared() throws Exception {
        Charset ebcdic = Charset.forName("IBM037");
        MockHttpServletRequest attack = new MockHttpServletRequest("POST", "/rest/anything");
        attack.setContentType("application/json; charset=IBM037");
        attack.setContent("{\"note\":\"<script>alert(1)</script>\"}".getBytes(ebcdic));
        MockFilterChain attackChain = new MockFilterChain();
        assertRefused(run(attack, attackChain), attackChain);

        byte[] latin = ("{\"note\":\"" + LAB_NOTE + "\"}").getBytes(StandardCharsets.ISO_8859_1);
        MockHttpServletRequest clean = new MockHttpServletRequest("POST", "/rest/anything");
        clean.setContentType("application/json; charset=ISO-8859-1");
        clean.setContent(latin);
        MockFilterChain cleanChain = new MockFilterChain();
        assertEquals(200, run(clean, cleanChain).getStatus());
        assertArrayEquals(latin, ((HttpServletRequest) cleanChain.getRequest()).getInputStream().readAllBytes());
    }

    @Test
    public void jsonBody_withAnUnknownCharset_isReadAsDetected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rest/anything");
        request.addHeader("Content-Type", "application/json; charset=no-such-charset");
        request.setContent("{\"note\":\"<script>alert(1)</script>\"}".getBytes(StandardCharsets.UTF_8));
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(request, chain), chain);
    }

    @Test
    public void yamlBody_isReadAsSpringBindsIt() throws Exception {
        MockHttpServletRequest attack = new MockHttpServletRequest("POST", "/rest/reportnonconformingevent");
        attack.setContentType("application/yaml");
        attack.setContent("description: \"\\u003cimg src=x onerror=alert(1)\\u003e\"".getBytes(StandardCharsets.UTF_8));
        MockFilterChain attackChain = new MockFilterChain();
        assertRefused(run(attack, attackChain), attackChain);

        byte[] clean = ("description: \"" + LAB_NOTE + "\"").getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rest/reportnonconformingevent");
        request.setContentType("application/yaml");
        request.setContent(clean);
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(request, chain).getStatus());
        assertArrayEquals(clean, ((HttpServletRequest) chain.getRequest()).getInputStream().readAllBytes());
    }

    private static MockPart filePart(String name, String contentType, byte[] content) {
        MockPart part = new MockPart(name, "blob", content);
        part.getHeaders().setContentType(org.springframework.http.MediaType.parseMediaType(contentType));
        return part;
    }

    private static MockPart filePart(String name, String contentType, String content) {
        return filePart(name, contentType, content.getBytes(StandardCharsets.UTF_8));
    }

    private static MockMultipartHttpServletRequest upload(MockPart... parts) {
        MockMultipartHttpServletRequest upload = new MockMultipartHttpServletRequest();
        upload.setMethod("POST");
        for (MockPart part : parts) {
            upload.addPart(part);
        }
        return upload;
    }

    @Test
    public void multipart_filePart_isReadByItsContent_whateverTypeItDeclares() throws Exception {
        String attack = "{\"description\":\"" + ATTACK + "\"}";
        for (String type : new String[] { "application/json", "text/plain", "application/octet-stream", "image/png",
                "text/html" }) {
            MockFilterChain chain = new MockFilterChain();
            assertRefused(run(upload(filePart("nceData", type, attack)), chain), chain);
        }
        MockFilterChain utf16Chain = new MockFilterChain();
        assertRefused(
                run(upload(filePart("nceData", "text/plain; charset=UTF-16", attack.getBytes(StandardCharsets.UTF_16))),
                        utf16Chain),
                utf16Chain);
        MockFilterChain untypedChain = new MockFilterChain();
        assertRefused(
                run(upload(new MockPart("nceData", "note", attack.getBytes(StandardCharsets.UTF_8))), untypedChain),
                untypedChain);
    }

    @Test
    public void multipart_aNulCharacterOrAWrongCharset_hidesNothing() throws Exception {
        MockFilterChain nulChain = new MockFilterChain();
        assertRefused(
                run(upload(filePart("holidays", "text/csv", "2026-12-25,<img src=x onerror=alert(1)>,false,\0\n")),
                        nulChain),
                nulChain);
        MockFilterChain charsetChain = new MockFilterChain();
        assertRefused(run(
                upload(filePart("holidays", "text/csv; charset=UTF-16BE",
                        "2026-12-25,<img src=x onerror=alert(1)>,false\n".getBytes(StandardCharsets.UTF_8))),
                charsetChain), charsetChain);
    }

    @Test
    public void multipart_binaryAndLaboratoryFiles_pass() throws Exception {
        byte[] png = ("\u0089PNG\r\n\u001a\n\u0000\u0000\u0000\rIHDR&amp;amp;amp;amp;amp;amp;lt;b&gt;\"x' >")
                .getBytes(StandardCharsets.ISO_8859_1);
        MockMultipartHttpServletRequest clean = upload(
                filePart("nceData", "application/json", "{\"description\":\"" + LAB_NOTE + "\"}"),
                filePart("photo", "image/png", png),
                filePart("catalog", "text/csv", "test,result,note\nHIV-1 RNA,<50,\"<LOD; onset=2 days\"\n"));
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(clean, chain).getStatus());
        assertNotNull(chain.getRequest());
    }

    @Test
    public void anonymousBody_overTheLimit_isRefusedUnread() throws Exception {
        byte[] large = ("{\"note\":\"" + "a".repeat(SecurityFilter.ANONYMOUS_BODY_LIMIT) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest declared = json("POST", "");
        declared.setContent(large);
        MockFilterChain declaredChain = new MockFilterChain();
        assertEquals(413, run(declared, declaredChain).getStatus());
        assertNull(declaredChain.getRequest());

        MockHttpServletRequest chunked = new MockHttpServletRequest("POST", "/health/x") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        chunked.setContentType("application/json");
        chunked.setContent(large);
        MockFilterChain chunkedChain = new MockFilterChain();
        assertEquals(413, run(chunked, chunkedChain).getStatus());
        assertNull(chunkedChain.getRequest());
    }

    @Test
    public void authenticatedBody_overTheAnonymousLimit_isRead() throws Exception {
        byte[] large = ("{\"note\":\"" + "a".repeat(SecurityFilter.ANONYMOUS_BODY_LIMIT) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("tech", null,
                List.of(new SimpleGrantedAuthority("ROLE_RESULTS"))));
        try {
            MockHttpServletRequest request = json("POST", "");
            request.setContent(large);
            MockFilterChain chain = new MockFilterChain();
            assertEquals(200, run(request, chain).getStatus());
            assertArrayEquals(large, ((HttpServletRequest) chain.getRequest()).getInputStream().readAllBytes());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void body_onAnyMethod_isRead() throws Exception {
        for (String method : new String[] { "GET", "OPTIONS", "PUT" }) {
            MockFilterChain chain = new MockFilterChain();
            assertEquals(method, 400, run(json(method, "{\"note\":\"" + ATTACK + "\"}"), chain).getStatus());
        }
    }

    @Test
    public void formBody_thatTomcatLeavesUnparsed_isReadAndDecoded() throws Exception {
        for (String body : new String[] { "<img src=x onerror=alert(1)>",
                "prefix=%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E", "a=1&%3Csvg%20onload%3Dalert(1)%3E=2" }) {
            MockHttpServletRequest put = new MockHttpServletRequest("PUT", "/rest/shipping-box/box-label-prefix");
            put.setContentType("application/x-www-form-urlencoded");
            put.setContent(body.getBytes(StandardCharsets.UTF_8));
            MockFilterChain chain = new MockFilterChain();
            assertRefused(run(put, chain), chain);
        }
        MockHttpServletRequest capitalised = new MockHttpServletRequest("POST", "/rest/shipping-box/box-label-prefix");
        capitalised.addHeader("Content-Type", "Application/X-WWW-Form-Urlencoded");
        capitalised.setContent("<img src=x onerror=alert(1)>".getBytes(StandardCharsets.UTF_8));
        MockFilterChain capitalisedChain = new MockFilterChain();
        assertRefused(run(capitalised, capitalisedChain), capitalisedChain);

        MockHttpServletRequest clean = new MockHttpServletRequest("PUT", "/rest/x");
        clean.setContentType("application/x-www-form-urlencoded");
        clean.setContent("note=onset%3D2%20days%20%3C5&password=%3Cscript%3E".getBytes(StandardCharsets.UTF_8));
        MockFilterChain cleanChain = new MockFilterChain();
        assertEquals(200, run(clean, cleanChain).getStatus());
    }

    @Test
    public void anyBodyOverTheLimit_isRefusedUnread() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("tech", null,
                List.of(new SimpleGrantedAuthority("ROLE_RESULTS"))));
        try {
            MockHttpServletRequest huge = new MockHttpServletRequest("POST", "/rest/does-not-exist") {
                @Override
                public long getContentLengthLong() {
                    return SecurityFilter.BODY_LIMIT + 1L;
                }
            };
            huge.setContentType("application/json");
            MockFilterChain chain = new MockFilterChain();
            assertEquals(413, run(huge, chain).getStatus());
            assertNull(chain.getRequest());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void anonymousFilePart_overTheLimit_isRefused() throws Exception {
        byte[] large = new byte[SecurityFilter.ANONYMOUS_BODY_LIMIT + 1];
        MockFilterChain chain = new MockFilterChain();
        assertEquals(413, run(upload(filePart("logo", "image/png", large)), chain).getStatus());
        assertNull(chain.getRequest());
    }

    private static MockHttpServletRequest body(String contentType, byte[] content) {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/rest/shipping-box/box-label-prefix");
        if (contentType != null) {
            request.addHeader("Content-Type", contentType);
        }
        request.setContent(content);
        return request;
    }

    @Test
    public void anyOtherBody_isReadAsText_sinceAStringParameterTakesIt() throws Exception {
        byte[] attack = "<img src=x onerror=alert(1)>".getBytes(StandardCharsets.UTF_8);
        for (String type : new String[] { "text/plain", "text/xml", "application/octet-stream", null,
                "text/plain; charset=UTF-16BE" }) {
            MockFilterChain chain = new MockFilterChain();
            assertRefused(run(body(type, attack), chain), chain);
        }

        byte[] astm = "H|\\^&|||LIS\rR|1|^^^GLU|<5|mg/dL||N\rC|1|L|<LOD; onset=2 days\r"
                .getBytes(StandardCharsets.UTF_8);
        MockFilterChain astmChain = new MockFilterChain();
        assertEquals(200, run(body("text/plain", astm), astmChain).getStatus());
        assertArrayEquals(astm, ((HttpServletRequest) astmChain.getRequest()).getInputStream().readAllBytes());

        byte[] fhirXml = ("<Composition xmlns=\"http://hl7.org/fhir\"><meta><versionId value=\"1\"/></meta>"
                + "<title value=\"Haemoglobin &lt;150\"/><text><div xmlns=\"http://www.w3.org/1999/xhtml\">"
                + "<p>Ref &lt;150, onset=2 days</p></div></text></Composition>").getBytes(StandardCharsets.UTF_8);
        MockFilterChain fhirChain = new MockFilterChain();
        assertEquals(200, run(body("application/fhir+xml", fhirXml), fhirChain).getStatus());
    }

    @Test
    public void formBody_isLeftToTheParameterParser() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/SampleEdit");
        request.setContentType("application/x-www-form-urlencoded");
        request.addParameter("note", LAB_NOTE);
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(request, chain).getStatus());
        assertSame(request, chain.getRequest());
    }

    @Test
    public void headersAndPath_areReadLikeFields() throws Exception {
        MockHttpServletRequest header = new MockHttpServletRequest("POST", "/OrganizationSave");
        header.addHeader("description", "<img src=x onerror=alert(1)>");
        MockFilterChain headerChain = new MockFilterChain();
        assertRefused(run(header, headerChain), headerChain);

        MockHttpServletRequest path = new MockHttpServletRequest("GET",
                "/rest/patient/%3Cimg%20src=x%20onerror=alert(1)%3E");
        MockFilterChain pathChain = new MockFilterChain();
        assertRefused(run(path, pathChain), pathChain);

        MockHttpServletRequest browser = new MockHttpServletRequest("GET", "/rest/patient/12");
        browser.addHeader("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36");
        browser.addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        browser.addHeader("sec-ch-ua", "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\"");
        browser.addHeader("Cookie", "note=<img src=x onerror=alert(1)>");
        browser.addHeader("Authorization", "Basic PHNjcmlwdD4=");
        MockFilterChain browserChain = new MockFilterChain();
        assertEquals(200, run(browser, browserChain).getStatus());
    }

    @Test
    public void multipart_fieldsAreRead() throws Exception {
        MockMultipartHttpServletRequest upload = new MockMultipartHttpServletRequest();
        upload.setMethod("POST");
        upload.addFile(new MockMultipartFile("file", "photo.png", "image/png",
                new byte[] { (byte) 0x89, 'P', 'N', 'G', 0, 0, '<', 's', 'v', 'g', '>' }));
        upload.addParameter("description", LAB_NOTE);
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(upload, chain).getStatus());

        MockMultipartHttpServletRequest field = new MockMultipartHttpServletRequest();
        field.setMethod("POST");
        field.addParameter("description", ATTACK);
        MockFilterChain refusedChain = new MockFilterChain();
        assertRefused(run(field, refusedChain), refusedChain);
    }

    private static String orderSave(String collector) {
        String sampleXml = "<?xml version=\\\"1.0\\\" encoding=\\\"utf-8\\\"?><samples requiredBy=''><sample sampleID='4'"
                + " date='30/11/2026' time='09:15' collector='" + collector + "' tests='401' panels=''"
                + " storageNotes='onshelf=3' collectionConditions='on ice=yes'/></samples>";
        return "{\"sampleXML\":\"" + sampleXml + "\",\"patientProperties\":{\"lastName\":\"N'Guessan\","
                + "\"firstName\":\"Ékoué\"}}";
    }

    @Test
    public void orderSave_withUserTextInTheSampleXml_reachesTheController() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(json("POST", orderSave("Dr N onsite=yes")), chain).getStatus());
        assertNotNull(chain.getRequest());
    }

    @Test
    public void orderSave_withScriptEncodedInTheSampleXml_isRefused() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        assertRefused(run(json("POST", orderSave("&lt;img src=x onerror=alert(1)&gt;")), chain), chain);
    }
}
