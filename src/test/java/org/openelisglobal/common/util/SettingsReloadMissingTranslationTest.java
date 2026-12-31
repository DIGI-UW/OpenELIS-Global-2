package org.openelisglobal.common.util;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.ConfigurationProperties.Property;

/**
 * Every settings save reloads the site settings. A translated setting (banner
 * heading, billing reference label) whose translations row is missing used to
 * stop that reload with NoSuchElementException, so every later save answered
 * 500 and no setting reloaded. The setting is now skipped and the rest load.
 */
public class SettingsReloadMissingTranslationTest extends BaseWebContextSensitiveTest {

    private static final String BANNER = "bannerHeading";

    private static final String PAPER_SIZE = "reportPaperSize";

    private Map<String, Object> bannerBefore;

    private Map<String, Object> paperBefore;

    @Before
    public void setUp() {
        bannerBefore = row(BANNER);
        paperBefore = row(PAPER_SIZE);
        if (bannerBefore == null) {
            jdbcTemplate.update("INSERT INTO clinlims.site_information (id, name, value, value_type, tag, description,"
                    + " lastupdated) VALUES (nextval('clinlims.site_information_seq'), ?, NULL, 'text',"
                    + " 'localization', 'banner', now())", BANNER);
        }
        if (paperBefore == null) {
            jdbcTemplate.update("INSERT INTO clinlims.site_information (id, name, value, value_type, description,"
                    + " lastupdated) VALUES (nextval('clinlims.site_information_seq'), ?, 'A4', 'dictionary',"
                    + " 'paper', now())", PAPER_SIZE);
        }
    }

    @After
    public void tearDown() {
        restore(BANNER, bannerBefore);
        restore(PAPER_SIZE, paperBefore);
        ConfigurationProperties.loadDBValuesIntoConfiguration();
    }

    @Test
    public void aTranslatedSettingWithNoTranslationsRowDoesNotStopTheOthersReloading() {
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ?, tag = 'localization', value_type = 'text',"
                + " lastupdated = now() WHERE name = ?", "987654321", BANNER);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = 'Letter', lastupdated = now() WHERE name = ?",
                PAPER_SIZE);

        ConfigurationProperties.loadDBValuesIntoConfiguration();

        assertEquals("Letter", ConfigurationProperties.getInstance().getPropertyValue(Property.REPORT_PAPER_SIZE));
    }

    private Map<String, Object> row(String name) {
        List<Map<String, Object>> rows = jdbcTemplate
                .queryForList("SELECT value, tag, value_type FROM clinlims.site_information WHERE name = ?", name);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void restore(String name, Map<String, Object> before) {
        if (before == null) {
            jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", name);
        } else {
            jdbcTemplate.update(
                    "UPDATE clinlims.site_information SET value = ?, tag = ?, value_type = ?,"
                            + " lastupdated = now() WHERE name = ?",
                    before.get("value"), before.get("tag"), before.get("value_type"), name);
        }
    }
}
