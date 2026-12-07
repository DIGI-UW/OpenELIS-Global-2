package org.openelisglobal.externalconnection.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

public class ExternalConnectionRestControllerTest extends BaseWebContextSensitiveTest {
    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/external-connection.xml");
    }

    @Test
    public void showExternalConnection() throws Exception {
        MvcResult urlResult = super.mockMvc.perform(get("/rest/ExternalConnection")
                .accept(MediaType.APPLICATION_JSON_VALUE).contentType(MediaType.APPLICATION_JSON_VALUE)).andReturn();

        String formJson = urlResult.getResponse().getContentAsString();
        int status = urlResult.getResponse().getStatus();
        assertEquals(200, status);

        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, Object> response = objectMapper.readValue(formJson, new TypeReference<Map<String, Object>>() {
        });

        assertEquals("POST", response.get("formMethod"));
        assertEquals("Home", response.get("cancelAction"));
        assertEquals(false, response.get("submitOnCancel"));
        assertEquals("POST", response.get("cancelMethod"));

        @SuppressWarnings("unchecked")
        List<String> authTypes = (List<String>) response.get("authenticationTypes");
        assertEquals(3, authTypes.size());
        assertTrue(authTypes.contains("CERTIFICATE"));
        assertTrue(authTypes.contains("BASIC"));
        assertTrue(authTypes.contains("NONE"));

        // Email, SMS and WhatsApp are set up on the Channels page (FR-H2): a new
        // row no longer offers their types.
        @SuppressWarnings("unchecked")
        List<String> programmedConnections = (List<String>) response.get("programmedConnections");
        assertTrue(programmedConnections.contains("INFO_HIGHWAY"));
        assertTrue("SMS gateways keep their connection rows until their own story",
                programmedConnections.contains("SMPP_SERVER") && programmedConnections.contains("BMP_SMS_SERVER"));
        assertFalse(programmedConnections.contains("SMTP_SERVER"));
        assertFalse(programmedConnections.contains("WHATSAPP_SERVER"));
    }

    @Test
    public void aNewConnectionOfAChannelTypeIsRefused() throws Exception {
        MvcResult result = super.mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/ExternalConnection").contentType(MediaType.APPLICATION_JSON_VALUE)
                        .content("{\"externalConnection\":{\"programmedConnection\":\"SMTP_SERVER\","
                                + "\"activeAuthenticationType\":\"BASIC\",\"uri\":\"smtp://mail.example.org:587\"}}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentType().startsWith(MediaType.APPLICATION_JSON_VALUE));
        assertTrue(result.getResponse().getContentAsString()
                .contains("\"message\":\"Email, SMS and WhatsApp are set up on the Notifications > Channels page.\""));
    }

    @Test
    public void anAddressLongerThanTheColumnIsRefusedWithTheReason() throws Exception {
        MvcResult result = save("{\"externalConnection\":{\"programmedConnection\":\"INFO_HIGHWAY\","
                + "\"activeAuthenticationType\":\"NONE\",\"uri\":\"https://example.org/" + "a".repeat(260) + "\"}}");

        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString(),
                result.getResponse().getContentAsString().contains("at most 255 characters"));
    }

    @Test
    public void aUsernameLongerThanTheColumnIsRefusedWithTheReason() throws Exception {
        MvcResult result = save("{\"externalConnection\":{\"programmedConnection\":\"INFO_HIGHWAY\","
                + "\"activeAuthenticationType\":\"BASIC\",\"uri\":\"https://example.org/fhir\"},"
                + "\"basicAuthenticationData\":{\"username\":\"" + "u".repeat(256) + "\",\"password\":\"pw\"}}");

        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString(),
                result.getResponse().getContentAsString().contains("username can have at most 255"));
    }

    @Test
    public void aPasswordTooLongToStoreEncryptedIsRefusedWithTheReason() throws Exception {
        MvcResult result = save("{\"externalConnection\":{\"programmedConnection\":\"INFO_HIGHWAY\","
                + "\"activeAuthenticationType\":\"BASIC\",\"uri\":\"https://example.org/fhir\"},"
                + "\"basicAuthenticationData\":{\"username\":\"lab\",\"password\":\"" + "p".repeat(256) + "\"}}");

        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString(),
                result.getResponse().getContentAsString().contains("password is too long"));
    }

    private MvcResult save(String json) throws Exception {
        return super.mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/ExternalConnection").contentType(MediaType.APPLICATION_JSON_VALUE).content(json))
                .andReturn();
    }

    @Test
    public void showExternalConnection_shouldAnswer404ForAnUnknownId() throws Exception {
        MvcResult result = super.mockMvc.perform(get("/rest/ExternalConnection").param("ID", "99997")
                .accept(MediaType.APPLICATION_JSON_VALUE).contentType(MediaType.APPLICATION_JSON_VALUE)).andReturn();

        assertEquals(404, result.getResponse().getStatus());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void showExternalConnection_shouldReturnExternalConnectionGivenId() throws Exception {
        MvcResult urlResult = super.mockMvc
                .perform(get("/rest/ExternalConnection").accept(MediaType.APPLICATION_JSON_VALUE).param("ID", "1")
                        .contentType(MediaType.APPLICATION_JSON_VALUE))
                .andReturn();

        String formJson = urlResult.getResponse().getContentAsString();
        int status = urlResult.getResponse().getStatus();
        assertTrue(200 == status);

        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, Object> connectionInfo = objectMapper.readValue(formJson, new TypeReference<Map<String, Object>>() {
        });

        Map<String, Object> externalConnection = (Map<String, Object>) connectionInfo.get("externalConnection");
        Map<String, Object> descriptionLocalization = (Map<String, Object>) externalConnection
                .get("descriptionLocalization");

        assertEquals("Test Description 1", descriptionLocalization.get("description"));
        assertEquals("SMTP_SERVER", externalConnection.get("programmedConnection"));
        assertEquals("BASIC", externalConnection.get("activeAuthenticationType"));
        // The stored secret never reaches the browser (FR-A5); the form only says
        // whether one is set.
        Map<String, Object> basicAuth = (Map<String, Object>) connectionInfo.get("basicAuthenticationData");
        if (basicAuth != null) {
            assertEquals(null, basicAuth.get("password"));
        }
        assertTrue(connectionInfo.containsKey("passwordSet"));
        // An existing row keeps every type on offer so its own type stays selectable.
        List<String> programmedConnections = (List<String>) connectionInfo.get("programmedConnections");
        assertTrue(programmedConnections.contains("SMTP_SERVER"));

        List<Map<String, Object>> contacts = (List<Map<String, Object>>) connectionInfo
                .get("externalConnectionContacts");
        assertEquals(1, contacts.size());

        Map<String, Object> contactInfo = contacts.get(0);

        assertEquals("Doe", ((Map<String, Object>) contactInfo.get("person")).get("lastName"));
    }

}
