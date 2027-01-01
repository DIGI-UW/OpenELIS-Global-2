package org.openelisglobal.notification.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ServletException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notification.service.EventVariableRegistry;
import org.openelisglobal.notification.service.NotificationPayloadTemplateService;
import org.openelisglobal.notification.service.NotificationTriggerConfigService;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.NotificationTriggerConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class NotificationTriggerConfigRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String BASE = "/rest/NotificationTriggerConfig";
    private static final String TEMPLATES = BASE + "/templates";
    private static final String EVENT = "REFERRAL_OUT";

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private NotificationTriggerConfigService configService;

    @Autowired
    private NotificationPayloadTemplateService templateService;

    private NotificationTriggerConfig seededTrigger;
    private String seededSubject;
    private String seededMessage;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(webApplicationContext.getAutowireCapableBeanFactory()
                .createBean(NotificationTriggerConfigRestController.class)).build();
        seededTrigger = configService.getByEventCode(EVENT).orElseThrow();
        NotificationPayloadTemplate template = template();
        seededSubject = template.getSubjectTemplate();
        seededMessage = template.getMessageTemplate();
    }

    /** Writes commit, so the seeded rows are put back for other tests. */
    @After
    public void restoreSeededValues() {
        configService.saveConfig(seededTrigger, "1");
        NotificationPayloadTemplate template = template();
        template.setSubjectTemplate(seededSubject);
        template.setMessageTemplate(seededMessage);
        templateService.updatePayloadTemplateMessagesAndSubject(template, "1");
    }

    @Test
    public void listReturnsTriggersAndOptions() throws Exception {
        JsonNode response = send(get(BASE));

        assertTrue(triggers(response).containsKey(EVENT));
        assertEquals(names(NotificationChannel.values()), strings(response.get("availableChannels")));
        assertEquals(names(NotificationRecipientType.offeredToTriggers().toArray(NotificationRecipientType[]::new)),
                strings(response.get("availableRecipientTypes")));
    }

    @Test
    public void savingWhatTheTabSendsKeepsTheTemplate() throws Exception {
        JsonNode listed = send(get(BASE));
        Map<String, Trigger> expected = triggers(listed);
        Integer templateId = expected.get(EVENT).payloadTemplateId();
        expected.put(EVENT, new Trigger(true, Set.of("EMAIL"), Set.of("SUBMITTING_USER"), templateId));

        send(write(post(BASE), body(changed(listed))));

        assertEquals(expected, triggers(send(get(BASE))));
    }

    @Test
    public void invalidRowSavesNothing() throws Exception {
        JsonNode listed = send(get(BASE));
        ArrayNode rows = changed(listed);
        rows.addObject().put("enabled", true);

        ServletException thrown = assertThrows(ServletException.class,
                () -> mockMvc.perform(write(post(BASE), body(rows))));

        assertTrue(thrown.getRootCause() instanceof IllegalArgumentException);
        assertEquals(triggers(listed), triggers(send(get(BASE))));
    }

    @Test
    public void saveWithoutTriggersIsRejected() throws Exception {
        Map<String, Trigger> before = triggers(send(get(BASE)));

        JsonNode response = send(write(post(BASE), "{}"));

        assertEquals("triggers list is required", response.get("error").asText());
        assertEquals(before, triggers(send(get(BASE))));
    }

    @Test
    public void listReturnsEditorData() throws Exception {
        JsonNode templates = send(get(TEMPLATES)).get("templates");

        List<String> types = new ArrayList<>();
        for (JsonNode listed : templates) {
            NotificationPayloadType type = NotificationPayloadType.valueOf(listed.get("type").asText());
            types.add(type.name());
            NotificationPayloadTemplate stored = templateService.getSystemDefaultPayloadTemplateForType(type);
            if (stored != null) {
                assertEquals(stored.getSubjectTemplate(), listed.get("subjectTemplate").asText());
                assertEquals(stored.getMessageTemplate(), listed.get("messageTemplate").asText());
            }
            assertFalse(listed.get("defaultSubject").asText().isBlank());
            assertFalse(listed.get("defaultMessage").asText().isBlank());
            assertEquals(EventVariableRegistry.variablesFor(type).size(), listed.get("availableVariables").size());
            assertEquals(EventVariableRegistry.sampleValuesFor(type).size(), listed.get("sampleValues").size());
        }
        assertEquals(names(NotificationPayloadType.values()), new TreeSet<>(types));
    }

    @Test
    public void validTemplateIsSaved() throws Exception {
        String subject = "Referred: [sampleAccessionNumber]";
        String message = "[labName] sent referral [referralId]";

        send(write(put(TEMPLATES + "/" + EVENT), template(subject, message)));

        JsonNode saved = listedTemplate();
        assertEquals(subject, saved.get("subjectTemplate").asText());
        assertEquals(message, saved.get("messageTemplate").asText());
    }

    @Test
    public void disallowedFieldIsRefused() throws Exception {
        JsonNode before = listedTemplate();

        for (String body : List.of(template("For [patientFirstName]", "[labName]"),
                template("[labName]", "For [patientFirstName]"))) {
            JsonNode response = send(write(put(TEMPLATES + "/" + EVENT), body));

            assertEquals(Set.of("patientFirstName"), strings(response.get("disallowedFields")));
            assertEquals(before, listedTemplate());
        }
    }

    private record Trigger(boolean enabled, Set<String> channels, Set<String> recipientTypes,
            Integer payloadTemplateId) {
    }

    private Map<String, Trigger> triggers(JsonNode response) {
        Map<String, Trigger> triggers = new TreeMap<>();
        for (JsonNode row : response.get("triggers")) {
            triggers.put(row.get("eventCode").asText(),
                    new Trigger(row.get("enabled").asBoolean(), strings(row.get("channels")),
                            strings(row.get("recipientTypes")),
                            row.get("payloadTemplateId").isNull() ? null : row.get("payloadTemplateId").asInt()));
        }
        return triggers;
    }

    /** The listed rows as the Triggers tab posts them back, with one changed. */
    private ArrayNode changed(JsonNode listed) {
        ArrayNode rows = listed.get("triggers").deepCopy();
        for (JsonNode row : rows) {
            if (EVENT.equals(row.get("eventCode").asText())) {
                ((ObjectNode) row).put("enabled", true);
                ((ObjectNode) row).putArray("channels").add("EMAIL");
                ((ObjectNode) row).putArray("recipientTypes").add("SUBMITTING_USER");
            }
        }
        return rows;
    }

    private String body(ArrayNode rows) {
        return json.createObjectNode().set("triggers", rows).toString();
    }

    private String template(String subject, String message) {
        return json.createObjectNode().put("subjectTemplate", subject).put("messageTemplate", message).toString();
    }

    private NotificationPayloadTemplate template() {
        return templateService.getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT);
    }

    private JsonNode listedTemplate() throws Exception {
        for (JsonNode listed : send(get(TEMPLATES)).get("templates")) {
            if (EVENT.equals(listed.get("type").asText())) {
                return listed;
            }
        }
        throw new AssertionError("no " + EVENT + " template listed");
    }

    private MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, String body) {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        return request.sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode send(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(
                mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static Set<String> strings(JsonNode array) {
        Set<String> values = new TreeSet<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }
}
