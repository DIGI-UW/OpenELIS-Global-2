package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.config.ControllerSetup;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

public class OrganizationRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String ORG_ID = "9981";
    private static final String SEEDED_LASTUPDATED = "2026-08-19 13:30:13.405194";
    private static final long TYPE_ID = 99810L;
    private static final String NEW_ORG_NAME = "Address parts lab";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    private JdbcTemplate jdbc;

    private MockMvc organizationMvc;

    @Before
    public void seedOrganization() throws Exception {
        jdbc = new JdbcTemplate(dataSource);
        // The controller constructor needs these; other fixtures replace address_part.
        for (String part : List.of("commune", "village")) {
            jdbc.update(
                    "INSERT INTO clinlims.address_part (id, part_name)"
                            + " SELECT nextval('clinlims.address_part_seq'), ?"
                            + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.address_part WHERE part_name = ?)",
                    part, part);
        }
        // The shared test context does not scan the organization controllers.
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        organizationMvc = MockMvcBuilders.standaloneSetup(beanFactory.createBean(OrganizationRestController.class))
                .setValidator(validator).setControllerAdvice(new ControllerSetup()).build();
        jdbc.update(
                "INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                        + " VALUES (?, 'Seeded lab', 'N', 'Y', ?::timestamp)",
                Long.valueOf(ORG_ID), SEEDED_LASTUPDATED);
    }

    @After
    public void removeOrganization() {
        jdbc.update("DELETE FROM clinlims.organization_address WHERE organization_id IN"
                + " (SELECT id FROM clinlims.organization WHERE name = ?)", NEW_ORG_NAME);
        jdbc.update("DELETE FROM clinlims.organization WHERE name = ?", NEW_ORG_NAME);
        jdbc.update("DELETE FROM clinlims.organization_organization_type WHERE org_id = ?", Long.valueOf(ORG_ID));
        jdbc.update("DELETE FROM clinlims.organization WHERE id = ?", Long.valueOf(ORG_ID));
        jdbc.update("DELETE FROM clinlims.organization_type WHERE id = ?", TYPE_ID);
    }

    /**
     * An order's site is read again by its id when Enter Order opens again on the
     * order. The read answers in the shape of a search result, so the site shows
     * its city and type as it did when it was picked.
     */
    @Test
    public void anOrganizationReadByItsIdCarriesItsCityAndType() throws Exception {
        jdbc.update("UPDATE clinlims.organization SET city = 'Wewak' WHERE id = ?", Long.valueOf(ORG_ID));
        jdbc.update("INSERT INTO clinlims.organization_type (id, short_name, description, lastupdated)"
                + " VALUES (?, 'walk clinic', 'Walk clinic type', now())", TYPE_ID);
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (?, ?)",
                Long.valueOf(ORG_ID), TYPE_ID);

        String body = organizationMvc.perform(get("/rest/organization/" + ORG_ID + "/summary"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<?, ?> summary = new ObjectMapper().readValue(body, Map.class);

        assertEquals(ORG_ID, summary.get("id"));
        assertEquals("Seeded lab", summary.get("organizationName"));
        assertEquals("Wewak", summary.get("city"));
        assertEquals("walk clinic", summary.get("organizationType"));
    }

    @Test
    public void anUnknownOrganizationHasNoSummary() throws Exception {
        organizationMvc.perform(get("/rest/organization/99819/summary")).andExpect(status().isNotFound());
        organizationMvc.perform(get("/rest/organization/not-an-id/summary")).andExpect(status().isNotFound());
    }

    @Test
    public void anUnknownOrganizationIsNotFound() throws Exception {
        organizationMvc.perform(get("/rest/organization/99819")).andExpect(status().isNotFound());
        organizationMvc.perform(get("/rest/organization/not-an-id")).andExpect(status().isNotFound());
    }

    @Test
    public void aRowSeededWithMicrosecondsCanBeSavedFromTheForm() throws Exception {
        save("Section 12, Lot 34, Boram Road").andExpect(status().isOk());

        assertEquals("Section 12, Lot 34, Boram Road", storedStreetAddress());
    }

    @Test
    public void aStreetAddressLongerThanItsColumnIsRefusedAsInvalid() throws Exception {
        save("Section 12, Lot 34, Boram Road, Wewak").andExpect(status().isBadRequest());

        assertNull(storedStreetAddress());
    }

    @Test
    public void aSaveFromAnOlderCopyIsStillRefused() throws Exception {
        int status = save("Section 12, Lot 34, Boram Road", Timestamp.valueOf(SEEDED_LASTUPDATED).getTime() - 1)
                .andReturn().getResponse().getStatus();

        assertNotEquals(2, status / 100);
        assertNull(storedStreetAddress());
    }

    @Test
    public void aNewOrganizationStoresItsCommuneAndVillageUnderItsOwnId() throws Exception {
        saveNew("Delmas", "Tabarre").andExpect(status().isOk());

        assertEquals(Map.of("commune", "Delmas", "village", "Tabarre"), storedAddressParts());
    }

    @Test
    public void aNewOrganizationWithBlankAddressPartsStoresNone() throws Exception {
        saveNew("", "   ").andExpect(status().isOk());

        assertEquals(Map.of(), storedAddressParts());
    }

    private Map<String, String> storedAddressParts() {
        Map<String, String> parts = new LinkedHashMap<>();
        jdbc.query("SELECT p.part_name, a.value FROM clinlims.organization_address a"
                + " JOIN clinlims.address_part p ON p.id = a.address_part_id"
                + " JOIN clinlims.organization o ON o.id = a.organization_id WHERE o.name = ?", row -> {
                    parts.put(row.getString("part_name"), row.getString("value"));
                }, NEW_ORG_NAME);
        return parts;
    }

    private org.springframework.test.web.servlet.ResultActions saveNew(String commune, String village)
            throws Exception {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("id", "0");
        form.put("organizationName", NEW_ORG_NAME);
        form.put("isActive", "Y");
        form.put("mlsSentinelLabFlag", "N");
        form.put("commune", commune);
        form.put("village", village);
        form.put("selectedTypes", List.of());
        return organizationMvc.perform(post("/rest/Organization").param("ID", "0")
                .contentType(MediaType.APPLICATION_JSON).content(mapToJson(form)));
    }

    private String storedStreetAddress() {
        return jdbc.queryForObject("SELECT street_address FROM clinlims.organization WHERE id = ?", String.class,
                Long.valueOf(ORG_ID));
    }

    private org.springframework.test.web.servlet.ResultActions save(String streetAddress) throws Exception {
        return save(streetAddress, Timestamp.valueOf(SEEDED_LASTUPDATED).getTime());
    }

    private org.springframework.test.web.servlet.ResultActions save(String streetAddress, long lastupdated)
            throws Exception {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("id", ORG_ID);
        form.put("organizationName", "Seeded lab");
        form.put("isActive", "Y");
        form.put("mlsSentinelLabFlag", "N");
        form.put("streetAddress", streetAddress);
        form.put("selectedTypes", List.of());
        form.put("lastupdated", lastupdated);
        return organizationMvc.perform(post("/rest/Organization").param("ID", ORG_ID)
                .contentType(MediaType.APPLICATION_JSON).content(mapToJson(form)));
    }
}
