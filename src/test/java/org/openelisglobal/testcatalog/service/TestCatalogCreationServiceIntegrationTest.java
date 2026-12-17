package org.openelisglobal.testcatalog.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.LocalizationServiceImpl;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * OGC-1112 (FR-2..4) — create-in-place backing service. Verifies a minimal test
 * is created Inactive with its sample-type link, and that code uniqueness is
 * detected.
 */
public class TestCatalogCreationServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long SAMPLE_TYPE_ID = 953080L;
    private static final String SAMPLE_TYPE_DESC = "CreateIT-Serum";
    private static final String CODE = "CreateIT-CODE";

    @Autowired
    private TestCatalogCreationService creationService;
    @Autowired
    private TestService testService;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private javax.sql.DataSource dataSource;

    private JdbcTemplate jdbc;
    private String createdTestId;
    private String createdSectionId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        Localization sampleTypeName = LocalizationServiceImpl.createNewLocalization(SAMPLE_TYPE_DESC, SAMPLE_TYPE_DESC,
                LocalizationServiceImpl.LocalizationType.SAMPLE_TYPE_NAME);
        sampleTypeName.setSysUserId("1");
        String locId = localizationService.insert(sampleTypeName);
        jdbc.update(
                "INSERT INTO clinlims.type_of_sample (id, description, name_localization_id, is_active, lastupdated)"
                        + " VALUES (?, ?, ?, true, NOW())",
                SAMPLE_TYPE_ID, SAMPLE_TYPE_DESC, Long.parseLong(locId));
    }

    @After
    public void tearDown() {
        cleanup();
    }

    private void cleanup() {
        if (createdTestId != null) {
            jdbc.update("DELETE FROM clinlims.sampletype_test WHERE test_id = ?", Long.parseLong(createdTestId));
            // FR-56 pre-seeds a primary component on create; delete it before the test.
            jdbc.update("DELETE FROM clinlims.test_result_component WHERE test_id = ?", Long.parseLong(createdTestId));
            jdbc.update("DELETE FROM clinlims.test WHERE id = ?", Long.parseLong(createdTestId));
            createdTestId = null;
        }
        jdbc.update("DELETE FROM clinlims.test_result_component WHERE test_id IN"
                + " (SELECT id FROM clinlims.test WHERE local_code = ?)", CODE);
        jdbc.update("DELETE FROM clinlims.test WHERE local_code = ?", CODE);
        if (createdSectionId != null) {
            java.util.List<Long> secLocIds = jdbc.queryForList(
                    "SELECT name_localization_id FROM clinlims.test_section WHERE id = ?", Long.class,
                    Long.parseLong(createdSectionId));
            jdbc.update("DELETE FROM clinlims.test_section WHERE id = ?", Long.parseLong(createdSectionId));
            for (Long id : secLocIds) {
                if (id != null) {
                    try {
                        localizationService.delete(String.valueOf(id), "1");
                    } catch (RuntimeException ignored) {
                        // already gone
                    }
                }
            }
            createdSectionId = null;
        }
        java.util.List<Long> locIds = jdbc.queryForList(
                "SELECT name_localization_id FROM clinlims.type_of_sample WHERE id = ?", Long.class, SAMPLE_TYPE_ID);
        jdbc.update("DELETE FROM clinlims.type_of_sample WHERE id = ?", SAMPLE_TYPE_ID);
        for (Long id : locIds) {
            if (id != null) {
                try {
                    localizationService.delete(String.valueOf(id), "1");
                } catch (RuntimeException ignored) {
                    // already gone
                }
            }
        }
    }

    @Test
    public void createInactiveTest_createsInactiveTestWithSampleTypeLink() {
        TestCatalogCreationService.CreateTestParams params = new TestCatalogCreationService.CreateTestParams();
        params.name = "CreateIT " + UUID.randomUUID();
        params.reportingName = params.name;
        params.code = CODE;
        params.sampleTypeId = String.valueOf(SAMPLE_TYPE_ID);
        params.domain = "CLINICAL";
        params.orderable = true;

        createdTestId = creationService.createInactiveTest(params, "1");
        assertNotNull(createdTestId);

        org.openelisglobal.test.valueholder.Test created = testService.getTestById(createdTestId);
        assertNotNull(created);
        assertFalse("new test must start Inactive", created.isActive());
        assertEquals(CODE, created.getLocalCode());
        assertFalse("sample-type link must be created",
                typeOfSampleTestService.getTypeOfSampleTestsForTest(createdTestId).isEmpty());
        assertTrue("code must now be reported in use", creationService.codeInUse(CODE));
        // FR-56 — one active PRIMARY component pre-seeded, label defaulting to the
        // test name, result type left unset (required before activation, not here).
        java.util.List<java.util.Map<String, Object>> components = jdbc
                .queryForList("SELECT code, label, is_primary, result_type FROM clinlims.test_result_component"
                        + " WHERE test_id = ? AND is_active = 'Y'", Long.parseLong(createdTestId));
        assertEquals("exactly one pre-seeded component", 1, components.size());
        assertEquals("PRIMARY", components.get(0).get("code"));
        assertEquals(params.name, components.get(0).get("label"));
        assertEquals(Boolean.TRUE, components.get(0).get("is_primary"));
    }

    @Test
    public void aNewTestIsReportableLikeOneLoadedFromTheCatalogFile() {
        TestCatalogCreationService.CreateTestParams params = new TestCatalogCreationService.CreateTestParams();
        params.name = "ReportableIT " + UUID.randomUUID();
        params.reportingName = params.name;
        params.code = CODE;
        params.sampleTypeId = String.valueOf(SAMPLE_TYPE_ID);
        params.domain = "CLINICAL";

        createdTestId = creationService.createInactiveTest(params, "1");

        assertEquals("Y", jdbc.queryForObject("SELECT is_reportable FROM clinlims.test WHERE id = ?", String.class,
                Long.parseLong(createdTestId)));
    }

    @Test
    public void createInactiveTest_activatesAssignedInactiveLabUnit() {
        // Seed an inactive lab unit (test section) with its required name localization.
        Localization sectionName = LocalizationServiceImpl.createNewLocalization("CreateIT-Sec", "CreateIT-Sec",
                LocalizationServiceImpl.LocalizationType.TEST_NAME);
        sectionName.setSysUserId("1");
        String sectionLocId = localizationService.insert(sectionName);
        Long sectionId = jdbc.queryForObject("SELECT nextval('clinlims.test_section_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.test_section (id, name, description, is_external, is_active,"
                        + " name_localization_id, lastupdated) VALUES (?, ?, ?, 'N', 'N', ?, NOW())",
                sectionId, "CreateIT-Sec", "CreateIT inactive section", Long.parseLong(sectionLocId));
        createdSectionId = String.valueOf(sectionId);

        TestCatalogCreationService.CreateTestParams params = new TestCatalogCreationService.CreateTestParams();
        params.name = "CreateIT " + UUID.randomUUID();
        params.reportingName = params.name;
        params.code = CODE;
        params.sampleTypeId = String.valueOf(SAMPLE_TYPE_ID);
        params.labUnitId = createdSectionId;
        params.domain = "CLINICAL";

        createdTestId = creationService.createInactiveTest(params, "1");

        // Assigning the test to the inactive section must have activated it (OGC-1116).
        TestSection reloaded = testSectionService.get(createdSectionId);
        assertEquals("Y", reloaded.getIsActive());
    }

    @Test
    public void codeInUse_falseForUnusedCode() {
        assertFalse(creationService.codeInUse("no-such-code-" + UUID.randomUUID()));
    }
}
