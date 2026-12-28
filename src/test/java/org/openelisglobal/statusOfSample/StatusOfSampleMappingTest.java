package org.openelisglobal.statusOfSample;

import static org.junit.Assert.assertEquals;

import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A status read through the annotation mapping keeps its display key, resolves
 * its localized name through it, and carries the key and name the hbm mapping
 * used to fill through the setters.
 */
public class StatusOfSampleMappingTest extends BaseWebContextSensitiveTest {

    private static final String DISPLAY_KEY = "sample.entry.provider";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private StatusOfSampleService statusOfSampleService;

    private JdbcTemplate jdbc;

    @Before
    public void seed() {
        jdbc = new JdbcTemplate(dataSource);
        cleanRows();
        jdbc.update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, name, display_key,"
                + " is_active, lastupdated) VALUES (9980, 'Mapping check status', 98, 'ORDER', 'MAPPINGCHECK', ?,"
                + " 'Y', now())", DISPLAY_KEY);
    }

    @After
    public void cleanRows() {
        if (jdbc == null) {
            return;
        }
        jdbc.update("DELETE FROM clinlims.status_of_sample WHERE id = 9980");
    }

    @Test
    public void loadedStatus_keepsDisplayKeyAndLocalizesThroughIt() {
        StatusOfSample status = statusOfSampleService.get("9980");

        assertEquals(DISPLAY_KEY, status.getNameKey());
        assertEquals(MessageUtil.getContextualMessage(DISPLAY_KEY), status.getLocalizedName());
    }

    @Test
    public void loadedStatus_carriesKeyAndNameFromIdAndDescription() {
        StatusOfSample status = statusOfSampleService.get("9980");

        assertEquals("9980", status.getKey());
        assertEquals("Mapping check status", status.getName());
    }
}
