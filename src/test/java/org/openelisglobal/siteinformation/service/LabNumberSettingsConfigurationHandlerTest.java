package org.openelisglobal.siteinformation.service;

import static org.junit.Assert.assertEquals;

import java.io.InputStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

/**
 * The shipped lab number settings file creates the template the CUSTOM lab
 * number format starts from for a laboratory that has none, and never
 * overwrites a template an administrator saved.
 */
public class LabNumberSettingsConfigurationHandlerTest extends BaseWebContextSensitiveTest {

    private static final String TEMPLATE = "labNumberTemplate";

    @Autowired
    private LabNumberSettingsConfigurationHandler handler;

    @Before
    public void removeTemplate() {
        // a sibling fixture may have truncated site_information_domain, so the domain
        // the template belongs to is put back when it is missing
        jdbcTemplate.update("INSERT INTO clinlims.site_information_domain (id, name, description) "
                + "SELECT nextval('clinlims.site_information_domain_seq'), 'labNumberManagement', "
                + "'Items related to lab numbers' "
                + "WHERE NOT EXISTS (SELECT 1 FROM clinlims.site_information_domain WHERE name = 'labNumberManagement')");
        deleteTemplate();
    }

    @After
    public void cleanUp() {
        deleteTemplate();
    }

    @Test
    public void load_withNoStoredTemplate_createsTheDefaultInLabNumberManagement() throws Exception {
        load();

        assertEquals("a missing template is created with the default", "{PREFIX}-{YYYY}-{SEQ:5}", storedValue());
        assertEquals("the template is text", "text", jdbcTemplate.queryForObject(
                "SELECT value_type FROM clinlims.site_information WHERE name = ?", String.class, TEMPLATE));
        assertEquals("the template sits in Lab Number Management", "labNumberManagement",
                jdbcTemplate.queryForObject(
                        "SELECT d.name FROM clinlims.site_information s "
                                + "JOIN clinlims.site_information_domain d ON d.id = s.domain_id WHERE s.name = ?",
                        String.class, TEMPLATE));
    }

    @Test
    public void load_afterAnAdministratorSavedATemplate_keepsIt() throws Exception {
        load();
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = ?", "{PREFIX}{YY}-{SEQ:4}",
                TEMPLATE);

        load();

        assertEquals("a later load never overwrites the administrator's template", "{PREFIX}{YY}-{SEQ:4}",
                storedValue());
    }

    private void load() throws Exception {
        try (InputStream csv = new ClassPathResource("configuration/lab-number-settings/default.csv")
                .getInputStream()) {
            handler.processConfiguration(csv, "default.csv");
        }
    }

    private String storedValue() {
        return jdbcTemplate.queryForObject("SELECT value FROM clinlims.site_information WHERE name = ?", String.class,
                TEMPLATE);
    }

    private void deleteTemplate() {
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", TEMPLATE);
    }
}
