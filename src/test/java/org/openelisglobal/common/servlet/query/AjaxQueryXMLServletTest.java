package org.openelisglobal.common.servlet.query;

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
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

public class AjaxQueryXMLServletTest {

    private AjaxQueryXMLServlet servlet;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @Before
    public void setUp() {
        servlet = new AjaxQueryXMLServlet();
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    @Test
    public void sendData_escapesXmlInjectionInFieldAndMessage() throws Exception {
        String fieldPayload = "</formfield><evil/>";
        String messagePayload = "</message><injected>attack</injected><message>";

        servlet.sendData(fieldPayload, messagePayload, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("utf-8", response.getCharacterEncoding());
        assertTrue(response.getContentType().startsWith("text/xml"));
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
    public void sendXmlData_preservesStructuredXmlChildNodesWhileEscapingMessage() throws Exception {
        String xmlFragment = "<departments><department id=\"1\" name=\"A &amp; B\" /></departments>";
        String messagePayload = "</message><injected>attack</injected><message>";

        servlet.sendXmlData(xmlFragment, messagePayload, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("utf-8", response.getCharacterEncoding());
        assertTrue(response.getContentType().startsWith("text/xml"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));

        String body = response.getContentAsString();
        assertFalse(body.contains("&amp;amp;"));

        Document doc = parseXml(body);
        assertEquals(0, doc.getElementsByTagName("injected").getLength());
        assertEquals(1, doc.getElementsByTagName("departments").getLength());
        Element department = (Element) doc.getElementsByTagName("department").item(0);
        assertEquals("1", department.getAttribute("id"));
        assertEquals("A & B", department.getAttribute("name"));
        assertEquals(messagePayload, doc.getElementsByTagName("message").item(0).getTextContent());
    }

    @Test
    public void sendData_asJsonPreservesSpecialCharactersWithoutHtmlEntities() throws Exception {
        String rawField = "A & B <1> \"x\" 'y'";
        String rawMessage = "M < N & O > P";
        request.setParameter("asJSON", "true");

        servlet.sendData(rawField, rawMessage, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));

        JSONObject root = new JSONObject(response.getContentAsString());
        JSONObject fieldMessage = root.getJSONObject("fieldmessage");
        assertEquals(rawField, fieldMessage.getString("formfield"));
        assertEquals(rawMessage, fieldMessage.getString("message"));
        assertFalse(fieldMessage.getString("formfield").contains("&amp;"));
        assertFalse(fieldMessage.getString("message").contains("&lt;"));
    }

    @Test
    public void sendXmlData_asJsonPreservesNestedStructureAndUnescapesMessage() throws Exception {
        String xmlFragment = "<departments><department id=\"1\" name=\"A &amp; B\" /></departments>";
        String rawMessage = "M < N & O > P";
        request.setParameter("asJSON", "true");

        servlet.sendXmlData(xmlFragment, rawMessage, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));

        JSONObject root = new JSONObject(response.getContentAsString());
        JSONObject fieldMessage = root.getJSONObject("fieldmessage");
        JSONObject department = fieldMessage.getJSONObject("formfield").getJSONObject("departments")
                .getJSONObject("department");
        assertEquals(1, department.getInt("id"));
        assertEquals("A & B", department.getString("name"));
        assertEquals(rawMessage, fieldMessage.getString("message"));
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
    public void sendXmlData_nullOrEmptyXmlFieldReturnsNoContentWithEmptyBody() throws Exception {
        servlet.sendXmlData(null, "valid", request, response);
        assertEquals(HttpServletResponse.SC_NO_CONTENT, response.getStatus());
        assertEquals("", response.getContentAsString());

        MockHttpServletResponse emptyFieldResponse = new MockHttpServletResponse();
        servlet.sendXmlData("", "valid", request, emptyFieldResponse);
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

    @Test
    public void sendXmlData_nullMessageProducesEmptyElementWithoutLiteralNull() throws Exception {
        servlet.sendXmlData("<ok/>", null, request, response);

        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        String body = response.getContentAsString();
        assertFalse(body.contains("null"));

        Document doc = parseXml(body);
        assertEquals(1, doc.getElementsByTagName("ok").getLength());
        assertEquals("", doc.getElementsByTagName("message").item(0).getTextContent());
    }

    private Document parseXml(String xml) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }
}
