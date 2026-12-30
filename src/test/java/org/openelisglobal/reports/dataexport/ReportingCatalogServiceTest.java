package org.openelisglobal.reports.dataexport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

import java.time.ZoneOffset;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.reportdefinition.service.ReportDefinitionService;
import org.openelisglobal.reports.dataexport.dao.SampleTestingExportDAO;
import org.openelisglobal.reports.dataexport.form.ExportFilter;
import org.openelisglobal.reports.dataexport.form.ExportSubmission;
import org.openelisglobal.reports.dataexport.form.ReportingVariable;
import org.openelisglobal.reports.dataexport.form.SavedReportDefinition;
import org.openelisglobal.reports.dataexport.form.SavedReportFilters;
import org.openelisglobal.reports.dataexport.service.ReportSourceConfigCodec;
import org.openelisglobal.reports.dataexport.service.ReportingAccess;
import org.openelisglobal.reports.dataexport.service.ReportingCatalogService;
import org.openelisglobal.reports.dataexport.service.ReportingException;
import org.openelisglobal.reports.dataexport.service.ReportingSettings;
import org.openelisglobal.reports.dataexport.service.ReportingSource;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class ReportingCatalogServiceTest {

    private static final String OWNER = "42";

    @Mock
    private ReportDefinitionService definitions;
    @Mock
    private ReportingSettings settings;
    @Mock
    private ReportingAccess access;
    @Mock
    private IStatusService statuses;
    @Mock
    private SampleTestingExportDAO samples;
    @Mock
    private ReportingSource sampleTestingSource;
    @Mock
    private ReportingSource referralsSource;
    @Mock
    private ReportingSource nonConformanceSource;

    @InjectMocks
    private ReportingCatalogService catalog;

    @Before
    public void setUp() {
        ReflectionTestUtils.setField(catalog, "codec", new ReportSourceConfigCodec());
        ReflectionTestUtils.setField(catalog, "sources",
                List.of(sampleTestingSource, referralsSource, nonConformanceSource));

        when(sampleTestingSource.id()).thenReturn("SAMPLE_TESTING");
        when(referralsSource.id()).thenReturn("REFERRALS");
        when(nonConformanceSource.id()).thenReturn("NON_CONFORMANCE");
        when(sampleTestingSource.defaultResultStatuses()).thenReturn(List.of("FINALIZED"));
        when(sampleTestingSource.dateBases()).thenReturn(List.of("receivedDate", "orderEnteredDate"));

        List<ReportingVariable> sampleCatalog = List.of(
                new ReportingVariable("accessionNumber", "Lab No", "STRING", "sample", false,
                        List.of("SPREADSHEET", "RESULT_LIST")),
                new ReportingVariable("test:10", "Permitted Test", "STRING", "tests", true,
                        List.of("SPREADSHEET", "RESULT_LIST")),
                new ReportingVariable("test:10:receivedToValidatedMinutes", "Permitted Test TAT", "NUMBER",
                        "testTurnaround", true, List.of("SPREADSHEET")),
                new ReportingVariable("component:100", "Permitted Component", "STRING", "components", true,
                        List.of("SPREADSHEET")),
                new ReportingVariable("test:20", "Restricted HIV Viral Load", "STRING", "tests", true,
                        List.of("SPREADSHEET", "RESULT_LIST")),
                new ReportingVariable("test:20:receivedToValidatedMinutes", "Restricted HIV Viral Load TAT", "NUMBER",
                        "testTurnaround", true, List.of("SPREADSHEET")),
                new ReportingVariable("component:200", "Restricted Component", "STRING", "components", true,
                        List.of("SPREADSHEET")),
                new ReportingVariable("component:200:receivedToValidatedMinutes", "Restricted Component TAT", "NUMBER",
                        "componentTurnaround", true, List.of("SPREADSHEET")));
        when(sampleTestingSource.catalog()).thenReturn(sampleCatalog);
        when(referralsSource.catalog()).thenReturn(List.of(
                new ReportingVariable("referralAccessionNumber", "Lab No", "STRING", "referral", false,
                        List.of("TABLE")),
                new ReportingVariable("referringLab", "Referring Lab", "STRING", "referral", false, List.of("TABLE")),
                new ReportingVariable("referredLab", "Referred Lab", "STRING", "referral", false, List.of("TABLE")),
                new ReportingVariable("referredTestName", "Referred Test", "STRING", "referral", false,
                        List.of("TABLE")),
                new ReportingVariable("referralDate", "Referral Date", "DATE", "referral", false, List.of("TABLE")),
                new ReportingVariable("referralResultValue", "Result", "STRING", "referral", false, List.of("TABLE")),
                new ReportingVariable("referralResultDate", "Result Date", "DATE", "referral", false, List.of("TABLE")),
                new ReportingVariable("referralStatus", "Status", "STRING", "referral", false, List.of("TABLE"))));
        when(nonConformanceSource.catalog()).thenReturn(List.of());

        when(definitions.getAllMatching("reportType", "CSV_SOURCE")).thenReturn(List.of());
        when(settings.zone()).thenReturn(ZoneOffset.UTC);
        when(settings.maxDays()).thenReturn(366);
        when(statuses.getStatusID(AnalysisStatus.Finalized)).thenReturn("6");
        when(access.requestSections(OWNER)).thenReturn(List.of(new IdValuePair("1", "Hematology")));

        TestSection section1 = new TestSection();
        section1.setId("1");
        TestSection section2 = new TestSection();
        section2.setId("2");

        org.openelisglobal.test.valueholder.Test permittedTest = new org.openelisglobal.test.valueholder.Test();
        permittedTest.setId("10");
        permittedTest.setTestSection(section1);

        org.openelisglobal.test.valueholder.Test restrictedTest = new org.openelisglobal.test.valueholder.Test();
        restrictedTest.setId("20");
        restrictedTest.setTestSection(section2);

        when(samples.tests()).thenReturn(List.of(permittedTest, restrictedTest));

        TestResultComponent permittedComp = new TestResultComponent();
        permittedComp.setId("100");
        permittedComp.setTestId("10");

        TestResultComponent restrictedComp = new TestResultComponent();
        restrictedComp.setId("200");
        restrictedComp.setTestId("20");

        when(samples.components()).thenReturn(List.of(permittedComp, restrictedComp));
    }

    @Test
    public void freezeRejectsUnpermittedTestAndComponentColumnsWith403() {
        ExportFilter filter = new ExportFilter("2026-08-01", "2026-08-02", List.of("1"), List.of(),
                List.of("FINALIZED"), "receivedDate");

        for (String restrictedVar : List.of("test:20", "test:20:receivedToValidatedMinutes", "component:200",
                "component:200:receivedToValidatedMinutes")) {
            ExportSubmission request = new ExportSubmission(1, "SAMPLE_TESTING", "SPREADSHEET", "req-1",
                    List.of("accessionNumber", restrictedVar), filter);
            ReportingException error = assertThrows("Expected 403 for " + restrictedVar, ReportingException.class,
                    () -> catalog.freeze(request, OWNER));
            assertEquals(403, error.status());
            assertEquals("reporting.access.denied", error.getMessage());
        }
    }

    @Test
    public void validateSavedRejectsUnpermittedTestAndComponentColumnsWith403() {
        SavedReportFilters filters = new SavedReportFilters(List.of("1"), List.of(), List.of("FINALIZED"),
                "receivedDate");

        for (String restrictedVar : List.of("test:20", "test:20:receivedToValidatedMinutes", "component:200",
                "component:200:receivedToValidatedMinutes")) {
            SavedReportDefinition request = new SavedReportDefinition(1, "SAMPLE_TESTING", "SPREADSHEET",
                    List.of("accessionNumber", restrictedVar), filters);
            ReportingException error = assertThrows("Expected 403 for " + restrictedVar, ReportingException.class,
                    () -> catalog.validateSaved(OWNER, request));
            assertEquals(403, error.status());
            assertEquals("reporting.access.denied", error.getMessage());
        }
    }

    @Test
    public void freezeAndValidateSavedAllowPermittedColumnsAndRejectStaleColumnsWith422() {
        ExportFilter filter = new ExportFilter("2026-08-01", "2026-08-02", List.of("1"), List.of("10"),
                List.of("FINALIZED"), "receivedDate");
        ExportSubmission validJob = new ExportSubmission(1, "SAMPLE_TESTING", "SPREADSHEET", "req-ok",
                List.of("accessionNumber", "test:10", "test:10:receivedToValidatedMinutes", "component:100"), filter);
        assertEquals(4, catalog.freeze(validJob, OWNER).variables().size());

        SavedReportDefinition validSaved = new SavedReportDefinition(1, "SAMPLE_TESTING", "SPREADSHEET",
                List.of("accessionNumber", "test:10", "component:100"),
                new SavedReportFilters(List.of("1"), List.of("10"), List.of("FINALIZED"), "receivedDate"));
        assertEquals(3, catalog.validateSaved(OWNER, validSaved).selectedVariables().size());

        ExportSubmission staleJob = new ExportSubmission(1, "SAMPLE_TESTING", "SPREADSHEET", "req-stale",
                List.of("accessionNumber", "test:999"), filter);
        ReportingException staleError = assertThrows(ReportingException.class, () -> catalog.freeze(staleJob, OWNER));
        assertEquals(422, staleError.status());
        assertEquals("reporting.columns.stale", staleError.getMessage());
    }
}
