package org.openelisglobal.pathology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import org.apache.commons.lang3.StringUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.program.service.PathologySettingsConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

/**
 * The shipped pathology settings file creates the scan verification setting on
 * and the prior results row count at five for a laboratory that has neither,
 * and never overwrites a choice an administrator made.
 */
public class PathologySettingsConfigurationHandlerTest extends BaseWebContextSensitiveTest {

    private static final String SETTING = "pathology.microtomy.scanVerificationRequired";
    private static final String ROWS = "pathology.caseView.priorResultsRows";
    private static final String CRITICAL = "pathology.criticalResult.codes";
    private static final String RULE = "pathology.secondOpinion.suggestForCodes";

    @Autowired
    private PathologySettingsConfigurationHandler handler;

    @Before
    public void removeSetting() {
        // The suite runs its classes alphabetically, and the barcode fixtures truncate
        // site_information_domain on their way through, so the domain the setting
        // belongs to is put back here when a sibling has removed it.
        jdbcTemplate.update("INSERT INTO clinlims.site_information_domain (id, name, description) "
                + "SELECT nextval('clinlims.site_information_domain_seq'), 'resultConfiguration', "
                + "'site information which effects the handling of results' "
                + "WHERE NOT EXISTS (SELECT 1 FROM clinlims.site_information_domain WHERE name = 'resultConfiguration')");
        removeAllSettings();
    }

    @After
    public void cleanUp() {
        removeAllSettings();
    }

    @Test
    public void load_withNoStoredSetting_createsItOnAsABooleanInResultConfiguration() throws Exception {
        load();

        assertEquals("a missing setting is created on", "true", storedValue());
        assertEquals("the setting is a boolean", "boolean", jdbcTemplate.queryForObject(
                "SELECT value_type FROM clinlims.site_information WHERE name = ?", String.class, SETTING));
        assertEquals("the setting sits in Result Entry Configuration", "resultConfiguration",
                jdbcTemplate.queryForObject(
                        "SELECT d.name FROM clinlims.site_information s "
                                + "JOIN clinlims.site_information_domain d ON d.id = s.domain_id WHERE s.name = ?",
                        String.class, SETTING));

        assertEquals("a missing row count is created at five", "5", storedValue(ROWS));
        assertEquals("the row count is text", "text", jdbcTemplate
                .queryForObject("SELECT value_type FROM clinlims.site_information WHERE name = ?", String.class, ROWS));
        assertEquals("the row count sits in Result Entry Configuration", "resultConfiguration",
                jdbcTemplate.queryForObject(
                        "SELECT d.name FROM clinlims.site_information s "
                                + "JOIN clinlims.site_information_domain d ON d.id = s.domain_id WHERE s.name = ?",
                        String.class, ROWS));
    }

    @Test
    public void load_afterAnAdministratorTurnedItOff_keepsItOff() throws Exception {
        load();
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = 'false' WHERE name = ?", SETTING);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = '12' WHERE name = ?", ROWS);

        load();

        assertEquals("a later load never overwrites the administrator's choice", "false", storedValue());
        assertEquals("nor the row count an administrator set", "12", storedValue(ROWS));
    }

    @Test
    public void theCriticalCodesSetting_isCreatedEmpty_andNeverOverwritten() throws Exception {
        load();

        assertEquals("the setting is created once", 1,
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.site_information WHERE name = ?",
                        Integer.class, CRITICAL).intValue());
        String created = storedValue(CRITICAL);
        assertEquals("and is created empty", "", created == null ? "" : created);
        assertEquals("the setting is text", "text", jdbcTemplate.queryForObject(
                "SELECT value_type FROM clinlims.site_information WHERE name = ?", String.class, CRITICAL));
        assertEquals("the setting sits in Result Entry Configuration", "resultConfiguration",
                jdbcTemplate.queryForObject(
                        "SELECT d.name FROM clinlims.site_information s "
                                + "JOIN clinlims.site_information_domain d ON d.id = s.domain_id WHERE s.name = ?",
                        String.class, CRITICAL));

        jdbcTemplate.update("UPDATE clinlims.site_information SET value = 'C, D0' WHERE name = ?", CRITICAL);
        load();

        assertEquals("a later load never overwrites the administrator's starts", "C, D0", storedValue(CRITICAL));
    }

    @Test
    public void load_createsTheSecondOpinionRuleEmpty_inResultConfiguration_andNeverOverwritesIt() throws Exception {
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", RULE);
        try {
            load();

            assertEquals("one row is created", 1,
                    jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.site_information WHERE name = ?",
                            Integer.class, RULE).intValue());
            assertTrue("with no codes", StringUtils.isEmpty(storedValue(RULE)));
            assertEquals("the rule is text", "text", jdbcTemplate.queryForObject(
                    "SELECT value_type FROM clinlims.site_information WHERE name = ?", String.class, RULE));
            assertEquals("the rule sits in Result Entry Configuration", "resultConfiguration",
                    jdbcTemplate.queryForObject("SELECT d.name FROM clinlims.site_information s "
                            + "JOIN clinlims.site_information_domain d ON d.id = s.domain_id" + " WHERE s.name = ?",
                            String.class, RULE));

            jdbcTemplate.update("UPDATE clinlims.site_information SET value = 'C,D0' WHERE name = ?", RULE);
            load();

            assertEquals("a later load never overwrites the administrator's codes", "C,D0", storedValue(RULE));
            assertEquals("and adds no second row", 1,
                    jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.site_information WHERE name = ?",
                            Integer.class, RULE).intValue());
        } finally {
            jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", RULE);
        }
    }

    private void load() throws Exception {
        try (InputStream csv = new ClassPathResource("configuration/pathology-settings/default.csv").getInputStream()) {
            handler.processConfiguration(csv, "default.csv");
        }
    }

    private String storedValue() {
        return storedValue(SETTING);
    }

    private String storedValue(String name) {
        return jdbcTemplate.queryForObject("SELECT value FROM clinlims.site_information WHERE name = ?", String.class,
                name);
    }

    private void removeAllSettings() {
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name IN (?, ?, ?)", SETTING, ROWS, CRITICAL);
    }
}
