package org.openelisglobal.common.management.labunit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.ImportPlan;
import org.openelisglobal.common.management.labunit.LabUnitImportExportApi.PlanRow;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.SupportedLocaleService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.localization.valueholder.SupportedLocale;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testconfiguration.service.TestSectionCreateService;
import org.openelisglobal.testconfiguration.service.TestSectionTestAssignService;

@RunWith(MockitoJUnitRunner.Silent.class)
public class LabUnitImportExportServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock
    private TestSectionService testSectionService;
    @Mock
    private TestService testService;
    @Mock
    private LocalizationService localizationService;
    @Mock
    private SupportedLocaleService supportedLocaleService;
    @Mock
    private RoleService roleService;
    @Mock
    private TestSectionCreateService testSectionCreateService;
    @Mock
    private TestSectionTestAssignService testSectionTestAssignService;

    @InjectMocks
    private LabUnitImportExportServiceImpl service;

    private TestSection hematology;
    private TestSection userSentinel;
    private org.openelisglobal.test.valueholder.Test cbcTest;
    private org.openelisglobal.test.valueholder.Test glucoseTest;

    @Before
    public void setUp() {
        SupportedLocale en = new SupportedLocale();
        en.setLocaleCode("en");
        en.setFallback(true);
        SupportedLocale fr = new SupportedLocale();
        fr.setLocaleCode("fr");
        fr.setFallback(false);
        when(supportedLocaleService.getAllActive()).thenReturn(List.of(en, fr));
        when(supportedLocaleService.getFallbackLocaleCode()).thenReturn("en");

        hematology = buildSection("1", "Hematology", "Blood counts", "CLINICAL", "Y", "N", 1, false);
        userSentinel = buildSection("99", TestSectionService.USER_SENTINEL_SECTION_NAME, "Sentinel", "CLINICAL", "Y",
                "N", 999, false);

        cbcTest = buildTest("101", "CBC", "Complete Blood Count", hematology, "CLINICAL", "Y", true);
        glucoseTest = buildTest("102", "Glucose", "Serum Glucose", null, "CLINICAL", "Y", true);

        when(testSectionService.getAllTestSections()).thenReturn(List.of(userSentinel, hematology));
        when(testSectionService.getTestsInSection("1")).thenReturn(List.of(cbcTest));
        when(testService.getAllTests(false)).thenReturn(List.of(cbcTest, glucoseTest));

        Role resultsRole = new Role();
        resultsRole.setName(Constants.ROLE_RESULTS);
        Role validationRole = new Role();
        validationRole.setName(Constants.ROLE_VALIDATION);
        when(roleService.getRoleByName(Constants.ROLE_RESULTS)).thenReturn(resultsRole);
        when(roleService.getRoleByName(Constants.ROLE_VALIDATION)).thenReturn(validationRole);
    }

    private static TestSection buildSection(String id, String name, String description, String domain, String active,
            String external, int sortOrder, boolean requireTrackedMedia) {
        TestSection section = new TestSection();
        section.setId(id);
        section.setTestSectionName(name);
        section.setDescription(description);
        section.setDomain(domain);
        section.setIsActive(active);
        section.setIsExternal(external);
        section.setSortOrderInt(sortOrder);
        section.setRequireTrackedMedia(requireTrackedMedia);
        Localization loc = new Localization();
        loc.setEnglish(name);
        section.setLocalization(loc);
        return section;
    }

    private static org.openelisglobal.test.valueholder.Test buildTest(String id, String name, String description,
            TestSection section, String domain, String active, boolean orderable) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        test.setName(name);
        test.setDescription(description);
        test.setTestSection(section);
        test.setDomain(domain);
        test.setIsActive(active);
        test.setOrderable(orderable);
        return test;
    }

    private static ByteArrayInputStream utf8(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void exportJson_configScope_excludesSentinelIncludesDomainAndOmitsTests() throws Exception {
        String output = service.exportJson(LabUnitImportExportApi.SCOPE_CONFIG);
        JsonNode root = JSON.readTree(output);

        assertEquals("openelis-lab-units", root.get("format").asText());
        assertEquals(1, root.get("version").asInt());
        assertEquals("config", root.get("scope").asText());
        assertEquals(1, root.get("labUnits").size());

        JsonNode unit = root.get("labUnits").get(0);
        assertEquals("Hematology", unit.get("name").asText());
        assertEquals("Blood counts", unit.get("description").asText());
        assertEquals("CLINICAL", unit.get("domain").asText());
        assertTrue(unit.get("isActive").asBoolean());
        assertTrue(unit.get("tests").isNull());
    }

    @Test
    public void exportJson_withTestsScope_includesAssignedTestsAndDomain() throws Exception {
        String output = service.exportJson(LabUnitImportExportApi.SCOPE_WITH_TESTS);
        JsonNode unit = JSON.readTree(output).get("labUnits").get(0);

        assertEquals("CLINICAL", unit.get("domain").asText());
        assertEquals(1, unit.get("tests").size());
        assertEquals("Complete Blood Count", unit.get("tests").get(0).get("description").asText());
        assertEquals("101", unit.get("tests").get(0).get("id").asText());
    }

    @Test
    public void exportJson_fullScope_includesExtendedMetadataAndTests() throws Exception {
        hematology.setRequireTrackedMedia(true);
        hematology.setGramStainTestId("101");
        String output = service.exportJson(LabUnitImportExportApi.SCOPE_FULL);
        JsonNode unit = JSON.readTree(output).get("labUnits").get(0);

        assertEquals("CLINICAL", unit.get("domain").asText());
        assertEquals(1, unit.get("sortOrder").asInt());
        assertFalse(unit.get("isExternal").asBoolean());
        assertTrue(unit.get("requireTrackedMedia").asBoolean());
        assertEquals("Complete Blood Count", unit.get("gramStainTestName").asText());
        assertEquals(1, unit.get("tests").size());
    }

    @Test
    public void exportCsv_withTestsScope_includesDomainColumnAndTestNames() {
        String csv = service.exportCsv(LabUnitImportExportApi.SCOPE_WITH_TESTS);
        String[] lines = csv.strip().split("\\R");

        assertEquals(2, lines.length);
        assertEquals("name,description,domain,isActive,sortOrder,isExternal,requireTrackedMedia,testCount,tests",
                lines[0]);
        assertEquals("Hematology,Blood counts,CLINICAL,true,1,false,false,1,Complete Blood Count", lines[1]);
    }

    @Test
    public void preview_rejectsInvalidDomainIncludingBothAndTypo() {
        String json = """
                {
                  "labUnits": [
                    { "name": "UnitA", "description": "Valid desc", "domain": "BOTH" },
                    { "name": "UnitB", "description": "Valid desc", "domain": "CLINICLA" },
                    { "name": "UnitC", "description": "Valid desc", "domain": "" }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertFalse(plan.applied());
        assertEquals(Integer.valueOf(3), plan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertEquals(3, plan.rows().size());
        for (PlanRow row : plan.rows()) {
            assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, row.outcome());
            assertNotNull(row.reason());
        }
        assertTrue(plan.rows().get(0).reason().contains("BOTH"));
        assertTrue(plan.rows().get(1).reason().contains("CLINICLA"));
        assertTrue(plan.rows().get(2).reason().toLowerCase().contains("domain"));

        verify(testSectionCreateService, never()).insertTestSection(any(), any(), any(), any(), any(), any(), any(),
                any());
    }

    @Test
    public void preview_enforcesEditorRules_nameMaxLengthAndRequiredDescription() {
        String json = """
                {
                  "labUnits": [
                    { "name": "ThisUnitNameIsWayTooLong", "description": "Valid desc", "domain": "CLINICAL" },
                    { "name": "NoDescUnit", "description": "   ", "domain": "VECTOR" },
                    { "name": "BadLocale", "names": { "en": "BadLocale", "fr": "NomFrancaisVraimentBeaucoupTropLong" }, "description": "Valid desc", "domain": "ENVIRONMENTAL" }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(Integer.valueOf(3), plan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertTrue(plan.rows().get(0).reason().contains("20"));
        assertTrue(plan.rows().get(1).reason().toLowerCase().contains("description"));
        assertTrue(plan.rows().get(2).reason().contains("20"));
    }

    @Test
    public void preview_matchesByNameAndRespectsImportModes() {
        String json = """
                {
                  "labUnits": [
                    { "name": "hematology", "description": "Updated blood counts", "domain": "CLINICAL" },
                    { "name": "VectorLab", "description": "Mosquito surveillance", "domain": "VECTOR" }
                  ]
                }
                """;

        ImportPlan createOnly = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_CREATE_ONLY);
        assertEquals(LabUnitImportExportApi.OUTCOME_SKIPPED, createOnly.rows().get(0).outcome());
        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, createOnly.rows().get(1).outcome());
        assertEquals(Integer.valueOf(1), createOnly.counts().get(LabUnitImportExportApi.OUTCOME_SKIPPED));
        assertEquals(Integer.valueOf(1), createOnly.counts().get(LabUnitImportExportApi.OUTCOME_NEW));

        ImportPlan updateOnly = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_UPDATE_ONLY);
        assertEquals(LabUnitImportExportApi.OUTCOME_UPDATED, updateOnly.rows().get(0).outcome());
        assertEquals("1", updateOnly.rows().get(0).existingId());
        assertEquals(LabUnitImportExportApi.OUTCOME_SKIPPED, updateOnly.rows().get(1).outcome());

        ImportPlan both = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(LabUnitImportExportApi.OUTCOME_UPDATED, both.rows().get(0).outcome());
        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, both.rows().get(1).outcome());
    }

    @Test
    public void preview_marksMissingTestsAsSkippedWithoutFailingFile() {
        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Chemistry",
                      "description": "Routine chemistry",
                      "domain": "CLINICAL",
                      "tests": [
                        { "name": "Serum Glucose" },
                        { "name": "NonExistentTest" }
                      ]
                    }
                  ]
                }
                """;

        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(0, plan.errors().size());
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_NEW));
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));

        PlanRow row = plan.rows().get(0);
        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, row.outcome());
        assertEquals(List.of("Serum Glucose"), row.testsToAssign());
        assertEquals(1, row.skippedTests().size());
        assertEquals("NonExistentTest", row.skippedTests().get(0).name());
        assertNull(row.reason());
    }

    @Test
    public void preview_csvFormat_parsesRowsAndMissingTests() {
        String csv = "name,description,domain,isActive,tests\n"
                + "EnvLab,Water testing,ENVIRONMENTAL,true,Serum Glucose;MissingTest\n"
                + "BadUnit,Invalid domain,BOTH,false,\n";

        ImportPlan plan = service.preview(utf8(csv), "lab-units.csv", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(0, plan.errors().size());
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_NEW));
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));
        assertEquals(List.of("Serum Glucose"), plan.rows().get(0).testsToAssign());
        assertEquals("MissingTest", plan.rows().get(0).skippedTests().get(0).name());
    }

    @Test
    public void apply_createsNewUnitAndAssignsOnlyExistingTests() {
        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Chemistry",
                      "description": "Routine chemistry",
                      "domain": "ENVIRONMENTAL",
                      "isActive": false,
                      "tests": [
                        { "name": "Serum Glucose" },
                        { "name": "GhostTest" }
                      ]
                    },
                    {
                      "name": "BadRow",
                      "description": "Bad domain",
                      "domain": "BOTH"
                    }
                  ]
                }
                """;

        // Simulate insertTestSection assigning an ID to the new TestSection
        org.mockito.Mockito.doAnswer(invocation -> {
            TestSection created = invocation.getArgument(1);
            created.setId("55");
            return null;
        }).when(testSectionCreateService).insertTestSection(any(), any(), any(), any(), any(), any(), any(), any());

        ImportPlan applied = service.apply(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH, "7");

        assertTrue(applied.applied());
        assertEquals(Integer.valueOf(1), applied.counts().get(LabUnitImportExportApi.OUTCOME_NEW));
        assertEquals(Integer.valueOf(1), applied.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertEquals(Integer.valueOf(1), applied.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));

        ArgumentCaptor<TestSection> sectionCaptor = ArgumentCaptor.forClass(TestSection.class);
        verify(testSectionCreateService).insertTestSection(any(), sectionCaptor.capture(), any(), any(), any(), any(),
                any(), any());
        assertEquals("Chemistry", sectionCaptor.getValue().getTestSectionName());
        assertEquals("Routine chemistry", sectionCaptor.getValue().getDescription());
        assertEquals("ENVIRONMENTAL", sectionCaptor.getValue().getDomain());
        assertEquals("N", sectionCaptor.getValue().getIsActive());

        verify(testSectionTestAssignService).assignTestsToSection(eq(List.of("102")), eq("55"), eq("7"));
    }

    @Test
    public void apply_updatesExistingUnitInPlaceWhenMatchedByName() {
        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Hematology",
                      "names": { "en": "Hematology", "fr": "Hematologie" },
                      "description": "Updated hematology",
                      "domain": "CLINICAL",
                      "isActive": true
                    }
                  ]
                }
                """;

        ImportPlan applied = service.apply(utf8(json), "units.json", LabUnitImportExportApi.MODE_UPDATE_ONLY, "7");

        assertTrue(applied.applied());
        assertEquals(Integer.valueOf(1), applied.counts().get(LabUnitImportExportApi.OUTCOME_UPDATED));
        assertEquals("Updated hematology", hematology.getDescription());
        assertEquals("Hematologie", hematology.getLocalization().getValuesAsMap().get("fr"));
        verify(localizationService).update(hematology.getLocalization());
        verify(testSectionService).update(hematology);
        verify(testSectionCreateService, never()).insertTestSection(any(), any(), any(), any(), any(), any(), any(),
                any());
    }

    @Test(expected = IllegalArgumentException.class)
    public void preview_throwsForInvalidMode() {
        service.preview(utf8("{\"labUnits\":[]}"), "units.json", "overwrite");
    }

    @Test
    public void preview_rejectsDuplicateUnitNamesInSameFile() {
        String json = """
                {
                  "labUnits": [
                    { "name": "NewUnit", "description": "First", "domain": "CLINICAL" },
                    { "name": "newunit", "description": "Second", "domain": "CLINICAL" }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, plan.rows().get(0).outcome());
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(1).outcome());
        assertTrue(plan.rows().get(1).reason().toLowerCase().contains("duplicate"));
    }

    @Test
    public void preview_rejectsReservedUserSentinelName() {
        String json = """
                {
                  "labUnits": [
                    { "name": "user", "description": "Reserved", "domain": "CLINICAL" }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(0).outcome());
        assertTrue(plan.rows().get(0).reason().toLowerCase().contains("reserved"));
    }

    @Test
    public void preview_rejectsInvalidGramStainReference() {
        org.openelisglobal.test.valueholder.Test inactiveTest = buildTest("103", "InactiveGram", "Inactive Gram Stain",
                hematology, "CLINICAL", "N", true);
        org.openelisglobal.test.valueholder.Test nonOrderableTest = buildTest("104", "NonOrderGram",
                "Non-Orderable Gram Stain", hematology, "CLINICAL", "Y", false);
        when(testService.getAllTests(false)).thenReturn(List.of(cbcTest, glucoseTest, inactiveTest, nonOrderableTest));
        when(testSectionService.getTestsInSection("1")).thenReturn(List.of(cbcTest, inactiveTest, nonOrderableTest));

        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Hematology",
                      "description": "Blood counts",
                      "domain": "CLINICAL",
                      "gramStainTestName": "Inactive Gram Stain"
                    },
                    {
                      "name": "MicroA",
                      "description": "Non-orderable gram",
                      "domain": "CLINICAL",
                      "tests": [{ "name": "Non-Orderable Gram Stain" }],
                      "gramStainTestName": "Non-Orderable Gram Stain"
                    },
                    {
                      "name": "MicroB",
                      "description": "Gram test not in unit",
                      "domain": "CLINICAL",
                      "gramStainTestName": "Serum Glucose"
                    },
                    {
                      "name": "MicroC",
                      "description": "Valid gram test being assigned",
                      "domain": "CLINICAL",
                      "tests": [{ "name": "Serum Glucose" }],
                      "gramStainTestName": "Serum Glucose"
                    }
                  ]
                }
                """;

        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(0).outcome());
        assertTrue(plan.rows().get(0).reason().toLowerCase().contains("gram"));
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(1).outcome());
        assertTrue(plan.rows().get(1).reason().toLowerCase().contains("gram"));
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(2).outcome());
        assertTrue(plan.rows().get(2).reason().toLowerCase().contains("gram"));
        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, plan.rows().get(3).outcome());
        assertNull(plan.rows().get(3).reason());
    }

    @Test
    public void preview_rejectsMalformedBooleanAndIntegerMetadata() {
        String json = """
                {
                  "labUnits": [
                    { "name": "BadBoolJson", "description": "Bad bool", "domain": "CLINICAL", "isActive": "maybe" },
                    { "name": "BadExtJson", "description": "Bad ext", "domain": "CLINICAL", "isExternal": "yesplease" },
                    { "name": "BadIntJson", "description": "Bad int", "domain": "CLINICAL", "sortOrder": "abc" }
                  ]
                }
                """;
        ImportPlan jsonPlan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(Integer.valueOf(3), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertTrue(jsonPlan.rows().get(0).reason().contains("isActive"));
        assertTrue(jsonPlan.rows().get(1).reason().contains("isExternal"));
        assertTrue(jsonPlan.rows().get(2).reason().contains("sortOrder"));

        String csv = "name,description,domain,isActive,requireTrackedMedia,sortOrder\n"
                + "BadCsvUnit,Bad csv meta,CLINICAL,maybe,nope,3.5\n";
        ImportPlan csvPlan = service.preview(utf8(csv), "units.csv", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(Integer.valueOf(1), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertTrue(csvPlan.rows().get(0).reason().contains("isActive"));
        assertTrue(csvPlan.rows().get(0).reason().contains("requireTrackedMedia"));
        assertTrue(csvPlan.rows().get(0).reason().contains("sortOrder"));
    }

    @Test
    public void exportCsv_neutralizesSpreadsheetFormulas() {
        TestSection formulaUnit = buildSection("2", "=SUM(1,2)", "@cmd|' /C calc'!A0", "CLINICAL", "Y", "N", 2, false);
        org.openelisglobal.test.valueholder.Test formulaTest = buildTest("201", "+Test", "+1+1", formulaUnit,
                "CLINICAL", "Y", true);
        when(testSectionService.getAllTestSections()).thenReturn(List.of(formulaUnit));
        when(testSectionService.getTestsInSection("2")).thenReturn(List.of(formulaTest));

        String csv = service.exportCsv(LabUnitImportExportApi.SCOPE_WITH_TESTS);
        String[] lines = csv.strip().split("\\R");

        assertEquals(2, lines.length);
        assertEquals("\"'=SUM(1,2)\",'@cmd|' /C calc'!A0,CLINICAL,true,2,false,false,1,'+1+1", lines[1]);
    }

    @Test
    public void preview_rejectsLocalizedNameCollisionForNewUnitAndWithinFile() {
        hematology.getLocalization().setLocalizedValue("fr", "Hematologie");

        String json = """
                {
                  "labUnits": [
                    {
                      "name": "NewUnitA",
                      "names": { "en": "NewUnitA", "fr": "hematologie" },
                      "description": "Collides with existing fr name",
                      "domain": "CLINICAL"
                    },
                    {
                      "name": "NewUnitB",
                      "names": { "en": "NewUnitB", "fr": "Chimie" },
                      "description": "First new fr name",
                      "domain": "CLINICAL"
                    },
                    {
                      "name": "NewUnitC",
                      "names": { "en": "NewUnitC", "fr": "chimie" },
                      "description": "Collides within file",
                      "domain": "CLINICAL"
                    }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(0).outcome());
        assertTrue(plan.rows().get(0).reason().toLowerCase().contains("hematologie"));
        assertEquals(LabUnitImportExportApi.OUTCOME_NEW, plan.rows().get(1).outcome());
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(2).outcome());
        assertTrue(plan.rows().get(2).reason().toLowerCase().contains("chimie"));
    }

    @Test
    public void preview_allowsExistingUnitNameOver20CharsWhenUnchanged_butRejectsRename() {
        TestSection vectorLong = buildSection("20", "Vector Pathogen Detection", "Vector lab surveillance", "VECTOR",
                "Y", "N", 2, false);
        when(testSectionService.getAllTestSections()).thenReturn(List.of(hematology, vectorLong));
        when(testSectionService.getTestsInSection("20")).thenReturn(List.of());

        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Vector Pathogen Detection",
                      "names": { "en": "Vector Pathogen Detection" },
                      "description": "Vector lab surveillance",
                      "domain": "VECTOR",
                      "isActive": true
                    },
                    {
                      "name": "Vector Pathogen Detection",
                      "names": { "en": "Vector Pathogen Detection", "fr": "NomFrancaisVraimentBeaucoupTropLong" },
                      "description": "Vector lab surveillance",
                      "domain": "VECTOR",
                      "isActive": true
                    }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(LabUnitImportExportApi.OUTCOME_UNCHANGED, plan.rows().get(0).outcome());
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, plan.rows().get(1).outcome());

        // Attempting to rename an existing unit to a different >20-char name is still
        // rejected
        String renameJson = """
                {
                  "labUnits": [
                    {
                      "name": "Vector Pathogen Detection",
                      "names": { "en": "Vector Pathogen Detection New" },
                      "description": "Vector lab surveillance",
                      "domain": "VECTOR",
                      "isActive": true
                    }
                  ]
                }
                """;
        ImportPlan renamePlan = service.preview(utf8(renameJson), "units.json", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(LabUnitImportExportApi.OUTCOME_REJECTED, renamePlan.rows().get(0).outcome());
        assertTrue(renamePlan.rows().get(0).reason().contains("names.en"));
        assertTrue(renamePlan.rows().get(0).reason().contains("20"));
    }

    @Test
    public void preview_prefersDescriptionTierOverNameTier_andSkipsAmbiguousReferences() {
        TestSection molecular = buildSection("10", "Molecular Biology", "Molecular testing", "CLINICAL", "Y", "N", 1,
                false);
        TestSection virology = buildSection("11", "Virology", "Viral testing", "CLINICAL", "Y", "N", 2, false);

        // Test 37 appears BEFORE test 174, and its internal name matches test 174's
        // description case-insensitively.
        org.openelisglobal.test.valueholder.Test molecularVl = buildTest("37", "Viral load",
                "Mesure de la charge virale(Whole Blood)", molecular, "CLINICAL", "Y", true);
        org.openelisglobal.test.valueholder.Test virologyVl = buildTest("174", "VL_Virology", "Viral Load", virology,
                "CLINICAL", "Y", true);

        // Two distinct tests sharing the exact same description must be treated as
        // ambiguous and skipped instead of silently picking the first one.
        org.openelisglobal.test.valueholder.Test dupA = buildTest("201", "DupA", "Duplicate Desc", virology, "CLINICAL",
                "Y", true);
        org.openelisglobal.test.valueholder.Test dupB = buildTest("202", "DupB", "duplicate desc", molecular,
                "CLINICAL", "Y", true);

        when(testSectionService.getAllTestSections()).thenReturn(List.of(molecular, virology));
        when(testSectionService.getTestsInSection("10")).thenReturn(List.of(molecularVl));
        when(testSectionService.getTestsInSection("11")).thenReturn(List.of(virologyVl));
        when(testService.getAllTests(false)).thenReturn(List.of(molecularVl, virologyVl, dupA, dupB));

        String json = """
                {
                  "labUnits": [
                    {
                      "name": "Virology",
                      "description": "Viral testing",
                      "domain": "CLINICAL",
                      "isActive": true,
                      "tests": [
                        { "name": "Viral Load" },
                        { "name": "Duplicate Desc" }
                      ]
                    }
                  ]
                }
                """;
        ImportPlan plan = service.preview(utf8(json), "units.json", LabUnitImportExportApi.MODE_BOTH);

        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_UNCHANGED));
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));
        PlanRow row = plan.rows().get(0);
        assertEquals(LabUnitImportExportApi.OUTCOME_UNCHANGED, row.outcome());
        assertTrue(row.testsToAssign().isEmpty());
        assertEquals(1, row.skippedTests().size());
        assertEquals("Duplicate Desc", row.skippedTests().get(0).name());
        assertTrue(row.skippedTests().get(0).reason().toLowerCase().contains("ambiguous"));
    }

    @Test
    public void roundTrip_exportThenPreview_reportsOnlyUnchangedForJsonAndCsv() {
        TestSection molecular = buildSection("10", "Molecular Biology", "Molecular testing", "CLINICAL", "Y", "N", 1,
                false);
        TestSection virology = buildSection("11", "Virology", "Viral testing", "CLINICAL", "Y", "N", 2, false);
        TestSection vectorLong = buildSection("12", "Vector Pathogen Detection", "Vector surveillance", "VECTOR", "Y",
                "N", 3, false);

        org.openelisglobal.test.valueholder.Test molecularVl = buildTest("37", "Viral load",
                "Mesure de la charge virale(Whole Blood)", molecular, "CLINICAL", "Y", true);
        org.openelisglobal.test.valueholder.Test virologyVl = buildTest("174", "VL_Virology", "Viral Load", virology,
                "CLINICAL", "Y", true);

        when(testSectionService.getAllTestSections()).thenReturn(List.of(molecular, virology, vectorLong));
        when(testSectionService.getTestsInSection("10")).thenReturn(List.of(molecularVl));
        when(testSectionService.getTestsInSection("11")).thenReturn(List.of(virologyVl));
        when(testSectionService.getTestsInSection("12")).thenReturn(List.of());
        when(testService.getAllTests(false)).thenReturn(List.of(molecularVl, virologyVl));

        String jsonExport = service.exportJson(LabUnitImportExportApi.SCOPE_WITH_TESTS);
        ImportPlan jsonPlan = service.preview(utf8(jsonExport), "lab-units-with_tests.json",
                LabUnitImportExportApi.MODE_BOTH);
        assertEquals(List.of(), jsonPlan.errors());
        assertEquals(Integer.valueOf(3), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_UNCHANGED));
        assertEquals(Integer.valueOf(0), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_NEW));
        assertEquals(Integer.valueOf(0), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_UPDATED));
        assertEquals(Integer.valueOf(0), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_SKIPPED));
        assertEquals(Integer.valueOf(0), jsonPlan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertEquals(Integer.valueOf(0), jsonPlan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));

        String csvExport = service.exportCsv(LabUnitImportExportApi.SCOPE_WITH_TESTS);
        ImportPlan csvPlan = service.preview(utf8(csvExport), "lab-units-with_tests.csv",
                LabUnitImportExportApi.MODE_BOTH);
        assertEquals(List.of(), csvPlan.errors());
        assertEquals(Integer.valueOf(3), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_UNCHANGED));
        assertEquals(Integer.valueOf(0), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_NEW));
        assertEquals(Integer.valueOf(0), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_UPDATED));
        assertEquals(Integer.valueOf(0), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_SKIPPED));
        assertEquals(Integer.valueOf(0), csvPlan.counts().get(LabUnitImportExportApi.OUTCOME_REJECTED));
        assertEquals(Integer.valueOf(0), csvPlan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));
    }

    @Test
    public void roundTrip_csvKeepsNamesWithSeparatorsBackslashesAndFormulaPrefixes() {
        TestSection formulaUnit = buildSection("20", "=Cells", "'-quoted", "CLINICAL", "Y", "N", 1, false);
        org.openelisglobal.test.valueholder.Test separated = buildTest("301", "Ratio", "+A;B", formulaUnit, "CLINICAL",
                "Y", true);
        org.openelisglobal.test.valueholder.Test backslash = buildTest("302", "Path", "C\\;D\\", formulaUnit,
                "CLINICAL", "Y", true);
        when(testSectionService.getAllTestSections()).thenReturn(List.of(formulaUnit));
        when(testSectionService.getTestsInSection("20")).thenReturn(List.of(separated, backslash));
        when(testService.getAllTests(false)).thenReturn(List.of(separated, backslash));

        ImportPlan plan = service.preview(utf8(service.exportCsv(LabUnitImportExportApi.SCOPE_WITH_TESTS)), "units.csv",
                LabUnitImportExportApi.MODE_BOTH);

        assertEquals(List.of(), plan.errors());
        assertEquals("=Cells", plan.rows().get(0).name());
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_UNCHANGED));
        assertEquals(Integer.valueOf(0), plan.counts().get(LabUnitImportExportApi.COUNT_SKIPPED_TESTS));
    }

    @Test
    public void exportCsv_fullScope_addsLocalizedNamesAndGramStainTestAndRoundTrips() {
        hematology.getLocalization().setLocalizedValue("fr", "Hématologie");
        hematology.setGramStainTestId("101");

        String csv = service.exportCsv(LabUnitImportExportApi.SCOPE_FULL);
        String[] lines = csv.strip().split("\\R");

        assertEquals("name,description,domain,isActive,sortOrder,isExternal,requireTrackedMedia,testCount,tests,"
                + "name_fr,gramStainTestName", lines[0]);
        assertTrue(lines[1].endsWith(",Complete Blood Count,Hématologie,Complete Blood Count"));

        ImportPlan plan = service.preview(utf8(csv), "units.csv", LabUnitImportExportApi.MODE_BOTH);
        assertEquals(List.of(), plan.errors());
        assertEquals(Integer.valueOf(1), plan.counts().get(LabUnitImportExportApi.OUTCOME_UNCHANGED));
    }

    private PlanRow previewOne(String content, String fileName) {
        ImportPlan plan = service.preview(utf8(content), fileName, "both");
        assertTrue(plan.errors().toString(), plan.errors().isEmpty());
        assertEquals(1, plan.rows().size());
        return plan.rows().get(0);
    }

    @Test
    public void fullExportOfUnitWithoutGramStain_clearsItOnAConfiguredUnit() {
        String json = service.exportJson(LabUnitImportExportApi.SCOPE_FULL);
        String csv = service.exportCsv(LabUnitImportExportApi.SCOPE_FULL);
        assertEquals("unchanged", previewOne(json, "units.json").outcome());
        assertEquals("unchanged", previewOne(csv, "units.csv").outcome());

        hematology.setGramStainTestId("101");
        for (String[] file : new String[][] { { json, "units.json" }, { csv, "units.csv" } }) {
            PlanRow row = previewOne(file[0], file[1]);
            assertEquals(file[1], "updated", row.outcome());
            assertEquals("gramStainTestId", row.diffs().get(0).field());
            assertEquals("101", row.diffs().get(0).oldValue());
            assertEquals("", row.diffs().get(0).newValue());
        }

        service.apply(utf8(json), "units.json", "both", "1");
        assertNull(hematology.getGramStainTestId());
    }

    @Test
    public void importWithoutGramStainValue_keepsTheConfiguredTest() {
        String configJson = service.exportJson(LabUnitImportExportApi.SCOPE_CONFIG);
        String configCsv = service.exportCsv(LabUnitImportExportApi.SCOPE_CONFIG);
        hematology.setGramStainTestId("101");

        assertEquals("unchanged", previewOne(configJson, "units.json").outcome());
        assertEquals("unchanged", previewOne(configCsv, "units.csv").outcome());

        service.apply(utf8("[{\"name\":\"Hematology\",\"description\":\"Changed\",\"domain\":\"CLINICAL\"}]"),
                "units.json", "both", "1");
        assertEquals("Changed", hematology.getDescription());
        assertEquals("101", hematology.getGramStainTestId());
    }

    @Test
    public void importMatchedByInternalName_keepsTheDisplayName() {
        hematology.setTestSectionName("HEMA_LEGACY");

        PlanRow row = previewOne("name,description,domain\nHEMA_LEGACY,Blood counts,CLINICAL\n", "units.csv");
        assertEquals("unchanged", row.outcome());
        assertEquals("1", row.existingId());

        service.apply(utf8("name,description,domain\nHEMA_LEGACY,New text,CLINICAL\n"), "units.csv", "both", "1");
        assertEquals("New text", hematology.getDescription());
        assertEquals("Hematology", hematology.getLocalization().getLocalizedValue("en"));
    }

    @Test
    public void jsonExport_leavesOutInactiveLocalesSoItCanBeImportedAgain() throws Exception {
        hematology.getLocalization().setLocalizedValue("fr", "Hématologie");
        hematology.getLocalization().setLocalizedValue("es", "Hematología");

        String json = service.exportJson(LabUnitImportExportApi.SCOPE_FULL);
        JsonNode names = JSON.readTree(json).get("labUnits").get(0).get("names");
        assertEquals("Hématologie", names.get("fr").asText());
        assertFalse(names.has("es"));
        assertEquals("unchanged", previewOne(json, "units.json").outcome());
    }
}
