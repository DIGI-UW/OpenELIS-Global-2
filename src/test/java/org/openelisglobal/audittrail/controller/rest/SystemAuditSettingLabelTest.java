package org.openelisglobal.audittrail.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1111: Report Management's History link opens the system audit trail
 * filtered to settings. A settings change there names the setting it was made
 * to, in the list and in both exports, so the reader sees which setting changed
 * and not only its row number. A change to a setting that no longer exists
 * keeps its row number alone.
 */
public class SystemAuditSettingLabelTest extends BaseWebContextSensitiveTest {

    private static final String SETTING = "pwAuditLabelSetting";

    private static final String MISSING_SETTING_ID = "987654321";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final List<Long> historyRows = new ArrayList<>();

    private AnnotationConfigWebApplicationContext controllerContext;

    private String settingId;

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        SystemAuditEventRestController systemAuditEventRestController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SystemAuditEventRestController.class);
        }
    }

    @Before
    public void init() {
        jdbcTemplate.update(
                "INSERT INTO clinlims.site_information (id, name, value, value_type, description, lastupdated)"
                        + " VALUES (nextval('clinlims.site_information_seq'), ?, 'after', 'text', ?, now())",
                SETTING, SETTING);
        settingId = jdbcTemplate.queryForObject("SELECT id::text FROM clinlims.site_information WHERE name = ?",
                String.class, SETTING);
        historyRows.add(change(settingId, "<value>before</value>"));
        historyRows.add(change(MISSING_SETTING_ID, "<value>gone</value>"));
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
        historyRows.forEach(id -> jdbcTemplate.update("DELETE FROM clinlims.history WHERE id = ?", id));
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", SETTING);
    }

    @Test
    public void aSettingsChangeNamesTheSettingAndOneToAMissingSettingKeepsItsNumber() throws Exception {
        String body = mockMvc
                .perform(
                        get("/rest/systemAuditEvents").param("entityType", "site_information").param("pageSize", "100"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> events = objectMapper
                .convertValue(objectMapper.readValue(body, new TypeReference<Map<String, Object>>() {
                }).get("events"), new TypeReference<List<Map<String, Object>>>() {
                });

        Map<String, Object> named = eventFor(events, settingId);
        assertNotNull("the change to " + SETTING + " is listed: " + body, named);
        assertEquals(SETTING, named.get("entityLabel"));
        assertEquals("site_information", named.get("entityType"));

        Map<String, Object> missing = eventFor(events, MISSING_SETTING_ID);
        assertNotNull("the change to the missing setting is listed: " + body, missing);
        assertFalse(missing.containsKey("entityLabel"));
    }

    @Test
    public void theCsvExportNamesTheSettingBesideItsNumber() throws Exception {
        String csv = mockMvc.perform(get("/rest/systemAuditEvents/export").param("entityType", "site_information"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertTrue("the export names the setting: " + csv, csv.contains(settingId + " (" + SETTING + ")"));
        assertTrue("the missing setting keeps its number: " + csv, csv.contains("," + MISSING_SETTING_ID + ","));
        assertFalse(csv.contains(MISSING_SETTING_ID + " ("));
    }

    private Map<String, Object> eventFor(List<Map<String, Object>> events, String referenceId) {
        return events.stream().filter(event -> referenceId.equals(String.valueOf(event.get("entityId")))).findFirst()
                .orElse(null);
    }

    private long change(String referenceId, String changes) {
        Long id = jdbcTemplate.queryForObject("SELECT nextval('clinlims.history_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.history (id, sys_user_id, reference_id, reference_table, timestamp,"
                + " activity, changes) VALUES (?, 1, CAST(? AS numeric), (SELECT id FROM clinlims.reference_tables"
                + " WHERE lower(name) = 'site_information'), now(), 'U', convert_to(?, 'UTF8'))", id, referenceId,
                changes);
        return id;
    }
}
