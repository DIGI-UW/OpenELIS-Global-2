package org.openelisglobal.common.management.labunit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lab unit export and import against the database: what an import writes, and
 * that a unit's own export imports again without a change.
 */
public class LabUnitImportExportIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String GRAM_STAIN = "SELECT gram_stain_test_id FROM clinlims.test_section WHERE id = 1";

    private static final String ENGLISH_NAME = "SELECT value FROM clinlims.localization_value"
            + " WHERE localization_id = 201 AND locale = 'en'";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate jdbc;

    private LabUnitImportExportServiceImpl service;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/test-section.xml");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE clinlims.localization SET lastupdated = '2025-06-10 10:00:00' WHERE id IN (201, 202, 203)");
        jdbc.update("UPDATE clinlims.localization_value SET last_updated = '2025-06-10 10:00:00'"
                + " WHERE localization_id IN (201, 202, 203)");
        AutowireCapableBeanFactory factory = context.getAutowireCapableBeanFactory();
        service = factory.createBean(LabUnitImportExportServiceImpl.class);
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private ImportPlan apply(String content, String fileName) {
        return inTransaction(() -> service.apply(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)),
                fileName, "both", "1"));
    }

    @Test
    public void fullExport_importedOverAChangedUnit_restoresItIncludingAnEmptyGramStain() {
        String json = inTransaction(() -> service.exportJson(LabUnitImportExportApi.SCOPE_FULL));
        assertEquals(3, apply(json, "units.json").counts().get("unchanged").intValue());

        jdbc.update("UPDATE clinlims.test_section SET gram_stain_test_id = 77, description = 'Edited' WHERE id = 1");
        ImportPlan plan = apply(json, "units.json");

        assertEquals(1, plan.counts().get("updated").intValue());
        assertNull(jdbc.queryForObject(GRAM_STAIN, Long.class));
        assertEquals("Blood-related tests",
                jdbc.queryForObject("SELECT description FROM clinlims.test_section WHERE id = 1", String.class));
    }

    @Test
    public void configExport_leavesTheGramStainAsItIs() {
        String json = inTransaction(() -> service.exportJson(LabUnitImportExportApi.SCOPE_CONFIG));
        jdbc.update("UPDATE clinlims.test_section SET gram_stain_test_id = 77, description = 'Edited' WHERE id = 1");

        assertEquals(1, apply(json, "units.json").counts().get("updated").intValue());
        assertEquals(Long.valueOf(77), jdbc.queryForObject(GRAM_STAIN, Long.class));
    }

    @Test
    public void rowMatchedByInternalName_updatesTheUnitAndKeepsItsDisplayName() {
        ImportPlan plan = apply("name,description,domain\nHematology,New text,CLINICAL\n", "units.csv");

        assertEquals("1", plan.rows().get(0).existingId());
        assertEquals("New text",
                jdbc.queryForObject("SELECT description FROM clinlims.test_section WHERE id = 1", String.class));
        assertEquals("TB", jdbc.queryForObject(ENGLISH_NAME, String.class));
    }

    @Test
    public void importWithANewDisplayName_renamesTheUnit() {
        ImportPlan plan = apply("[{\"name\":\"TB\",\"names\":{\"en\":\"TB\",\"fr\":\"Tuberculose\"},"
                + "\"description\":\"Blood-related tests\",\"domain\":\"CLINICAL\"}]", "units.json");

        assertEquals(1, plan.counts().get("updated").intValue());
        assertEquals("TB", jdbc.queryForObject(ENGLISH_NAME, String.class));
        assertEquals("Tuberculose", jdbc.queryForObject(ENGLISH_NAME.replace("'en'", "'fr'"), String.class));
    }

    @Test
    public void exportWithAnInactiveLocale_importsAgainUnchanged() {
        jdbc.update("UPDATE clinlims.supported_locale SET is_active = false WHERE locale_code = 'fr'");

        String json = inTransaction(() -> service.exportJson(LabUnitImportExportApi.SCOPE_FULL));

        assertEquals(3, apply(json, "units.json").counts().get("unchanged").intValue());
    }
}
