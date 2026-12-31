package org.openelisglobal.siteinformation.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.hamcrest.CoreMatchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1111: Report Management saves the printed-report settings through the
 * same endpoint as Printed Report Configuration. A value the form checks
 * refused (a switch that is neither true nor false, a value with markup)
 * answered 200 with the form, so the page said Saved while nothing was stored.
 * Such a value is now refused with a 400 that says why. An accepted value is
 * stored and leaves an audit entry with the value it replaced.
 */
public class PrintedReportSettingSaveTest extends BaseWebContextSensitiveTest {

    private static final String PAGE_NUMBERS = "reportPageNumbers";

    private static final String PAPER_SIZE = "reportPaperSize";

    private static final String SITE_INFO = "additional site info";

    private static final String STUCK_DAYS = "referralStuckThresholdDays";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<String, String> before = new HashMap<>();

    private final List<String> inserted = new ArrayList<>();

    private AnnotationConfigWebApplicationContext controllerContext;

    private MockHttpSession session;

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        SiteInformationRestController siteInformationRestController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SiteInformationRestController.class);
        }
    }

    @Before
    public void init() {
        seed(PAGE_NUMBERS, "false", "boolean");
        seed(PAPER_SIZE, "A4", "dictionary");
        seed(SITE_INFO, "Call 0800 100 200 for results", "freeText");
        seed(STUCK_DAYS, "7", "int");
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        sessionData.setAdmin(true);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        controllerContext = new AnnotationConfigWebApplicationContext();
        controllerContext.setParent(webApplicationContext);
        controllerContext.setServletContext(webApplicationContext.getServletContext());
        controllerContext.register(TestConfig.class);
        controllerContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(controllerContext).build();
    }

    @After
    public void tearDown() {
        if (controllerContext != null) {
            controllerContext.close();
        }
        before.forEach((name, value) -> jdbcTemplate
                .update("UPDATE clinlims.site_information SET value = ? WHERE name = ?", value, name));
        inserted.forEach(name -> jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", name));
        ConfigurationProperties.loadDBValuesIntoConfiguration();
    }

    @Test
    public void aSwitchThatIsNeitherOnNorOffIsRefusedAndNothingIsStored() throws Exception {
        mockMvc.perform(save(PAGE_NUMBERS, "maybe")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("error.field.option.invalid"));

        assertEquals("false", storedValue(PAGE_NUMBERS));
    }

    /**
     * The column holds 200 characters, so a longer header line failed with a 500
     * and "Internal Server Error". It is refused with the limit named.
     */
    @Test
    public void aValueLongerThanTheColumnIsRefusedWithTheLimitAndNothingIsStored() throws Exception {
        mockMvc.perform(save(SITE_INFO, "x".repeat(201))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("error.SiteInformation.tooLong"))
                .andExpect(jsonPath("$.error").value(CoreMatchers.containsString("at most 200 characters")));

        assertEquals("Call 0800 100 200 for results", storedValue(SITE_INFO));
    }

    @Test
    public void aValueOfExactlyTheColumnLengthIsStored() throws Exception {
        mockMvc.perform(save(SITE_INFO, "y".repeat(200))).andExpect(status().isOk());

        assertEquals("y".repeat(200), storedValue(SITE_INFO));
    }

    @Test
    public void aValueWithMarkupIsRefusedAsMarkupAndNothingIsStored() throws Exception {
        mockMvc.perform(save(SITE_INFO, "Line one<br>Line two")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("error.SiteInformation.markup"))
                .andExpect(jsonPath("$.error").value(CoreMatchers.containsString("plain text")));

        assertEquals("Call 0800 100 200 for results", storedValue(SITE_INFO));
    }

    @Test
    public void anAcceptedPaperSizeIsStoredAndAuditedWithTheValueItReplaced() throws Exception {
        int historyBefore = historyCount(PAPER_SIZE);

        mockMvc.perform(save(PAPER_SIZE, "Letter")).andExpect(status().isOk());

        assertEquals("Letter", storedValue(PAPER_SIZE));
        assertEquals("Letter", ConfigurationProperties.getInstance()
                .getPropertyValue(ConfigurationProperties.Property.REPORT_PAPER_SIZE));
        assertEquals(historyBefore + 1, historyCount(PAPER_SIZE));
        String changes = jdbcTemplate.queryForObject(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h JOIN clinlims.reference_tables r"
                        + " ON r.id = h.reference_table WHERE lower(r.name) = 'site_information' AND h.reference_id ="
                        + " (SELECT id FROM clinlims.site_information WHERE name = ?) ORDER BY h.id DESC LIMIT 1",
                String.class, PAPER_SIZE);
        assertTrue("the entry keeps the replaced value: " + changes, changes.contains("<value>A4</value>"));
    }

    @Test
    public void aWholeNumberSettingTakesAWholeNumberAndRefusesAnythingElse() throws Exception {
        mockMvc.perform(save("/rest/SiteInformation", STUCK_DAYS, "two weeks")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("siteInfo.number.nonnumber"));
        assertEquals("7", storedValue(STUCK_DAYS));

        mockMvc.perform(save("/rest/SiteInformation", STUCK_DAYS, "14")).andExpect(status().isOk());

        assertEquals("14", storedValue(STUCK_DAYS));
    }

    @Test
    public void theHeaderLineInstructionAsksForPlainTextNotMarkup() {
        for (Locale locale : List.of(Locale.ENGLISH, Locale.FRENCH)) {
            String instruction = MessageUtil.getMessage("siteInformation.instruction.headerInfo", null, locale);
            assertFalse(locale + ": " + instruction, instruction.toLowerCase(locale).contains("html"));
            assertFalse(locale + ": " + instruction, instruction.contains("br "));
        }
    }

    private void seed(String name, String value, String valueType) {
        List<String> stored = jdbcTemplate.queryForList("SELECT value FROM clinlims.site_information WHERE name = ?",
                String.class, name);
        if (stored.isEmpty()) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.site_information (id, name, value, value_type, description, lastupdated)"
                            + " VALUES (nextval('clinlims.site_information_seq'), ?, ?, ?, ?, now())",
                    name, value, valueType, name);
            inserted.add(name);
        } else {
            before.put(name, stored.get(0));
        }
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ?, value_type = ?,"
                + " description = COALESCE(description, name) WHERE name = ?", value, valueType, name);
    }

    private RequestBuilder save(String name, String value) throws Exception {
        return save("/rest/PrintedReportsConfiguration", name, value);
    }

    private RequestBuilder save(String endpoint, String name, String value) throws Exception {
        String id = jdbcTemplate.queryForObject("SELECT id FROM clinlims.site_information WHERE name = ?", String.class,
                name);
        String json = mockMvc.perform(get(endpoint).param("ID", id).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> form = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
        });
        form.put("value", value);
        return post(endpoint).param("ID", id).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(form));
    }

    private String storedValue(String name) {
        return jdbcTemplate.queryForObject("SELECT value FROM clinlims.site_information WHERE name = ?", String.class,
                name);
    }

    private int historyCount(String name) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.history h JOIN clinlims.reference_tables r"
                + " ON r.id = h.reference_table WHERE lower(r.name) = 'site_information' AND h.reference_id ="
                + " (SELECT id FROM clinlims.site_information WHERE name = ?)", Integer.class, name);
    }
}
