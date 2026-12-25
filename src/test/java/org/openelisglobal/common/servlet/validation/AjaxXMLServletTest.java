package org.openelisglobal.common.servlet.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.servlet.http.HttpServletResponse;
import java.io.StringReader;
import javax.xml.parsers.DocumentBuilderFactory;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

public class AjaxXMLServletTest {

    private AjaxXMLServlet servlet;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @Before
    public void setUp() {
        servlet = new AjaxXMLServlet();
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    @Test
    public void sendData_escapesXmlInjectionInFieldAndMessage() throws Exception {
        String fieldPayload = "</formfield><evil/>";
        String messagePayload = "</message><injected>attack</injected><message>";

        servlet.sendData(fieldPayload, messagePayload, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("text/xml", response.getContentType());
        assertEquals("no-cache", response.getHeader("Cache-Control"));

        String body = response.getContentAsString();
        assertTrue(body.contains("&lt;/formfield&gt;&lt;evil/&gt;"));
        assertTrue(body.contains("&lt;/message&gt;&lt;injected&gt;attack&lt;/injected&gt;&lt;message&gt;"));

        Document doc = parseXml(body);
        assertEquals(0, doc.getElementsByTagName("evil").getLength());
        assertEquals(0, doc.getElementsByTagName("injected").getLength());
        assertEquals(fieldPayload, doc.getElementsByTagName("formfield").item(0).getTextContent());
        assertEquals(messagePayload, doc.getElementsByTagName("message").item(0).getTextContent());
    }

    @Test
    public void sendData_encodesSpecialCharactersOnceWithoutDoubleEncoding() throws Exception {
        String rawField = "A & B <test> \"quoted\" 'single'";
        String rawMessage = "msg & <value> \"ok\" 'fine'";

        servlet.sendData(rawField, rawMessage, request, response);

        String body = response.getContentAsString();
        assertTrue(body.contains("A &amp; B"));
        assertFalse(body.contains("&amp;amp;"));
        assertFalse(body.contains("&amp;lt;"));
        assertFalse(body.contains("&amp;gt;"));

        Document doc = parseXml(body);
        assertEquals(rawField, doc.getElementsByTagName("formfield").item(0).getTextContent());
        assertEquals(rawMessage, doc.getElementsByTagName("message").item(0).getTextContent());
    }

    @Test
    public void sendData_asJsonPreservesSpecialCharactersWithoutHtmlEntities() throws Exception {
        String rawField = "A & B <1> \"x\" 'y'";
        String rawMessage = "M < N & O > P";
        request.setParameter("asJSON", "true");

        servlet.sendData(rawField, rawMessage, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("application/json", response.getContentType());
        assertEquals("no-cache", response.getHeader("Cache-Control"));

        JSONObject root = new JSONObject(response.getContentAsString());
        JSONObject fieldMessage = root.getJSONObject("fieldmessage");
        assertEquals(rawField, fieldMessage.getString("formfield"));
        assertEquals(rawMessage, fieldMessage.getString("message"));
        assertFalse(fieldMessage.getString("formfield").contains("&amp;"));
        assertFalse(fieldMessage.getString("message").contains("&lt;"));
    }

    @Test
    public void sendData_nullOrEmptyFieldReturnsNoContentWithEmptyBody() throws Exception {
        servlet.sendData(null, "valid", request, response);
        assertEquals(HttpServletResponse.SC_NO_CONTENT, response.getStatus());
        assertEquals("", response.getContentAsString());

        MockHttpServletResponse emptyFieldResponse = new MockHttpServletResponse();
        servlet.sendData("", "valid", request, emptyFieldResponse);
        assertEquals(HttpServletResponse.SC_NO_CONTENT, emptyFieldResponse.getStatus());
        assertEquals("", emptyFieldResponse.getContentAsString());
    }

    @Test
    public void sendData_nullMessageProducesEmptyElementWithoutLiteralNull() throws Exception {
        servlet.sendData("sampleField", null, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        String body = response.getContentAsString();
        assertFalse(body.contains("null"));

        Document doc = parseXml(body);
        assertEquals("sampleField", doc.getElementsByTagName("formfield").item(0).getTextContent());
        assertEquals("", doc.getElementsByTagName("message").item(0).getTextContent());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void sendXmlData_defaultImplementationThrowsUnsupportedOperationException() throws Exception {
        servlet.sendXmlData("<ok/>", "valid", request, response);
    }

    private Document parseXml(String xml) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }
}
