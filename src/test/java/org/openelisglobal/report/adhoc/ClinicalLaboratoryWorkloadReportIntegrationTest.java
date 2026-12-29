package org.openelisglobal.report.adhoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.LocalDate;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.reports.dataexport.service.ReportingException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

public class ClinicalLaboratoryWorkloadReportIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ClinicalLaboratoryWorkloadReportService reportService;
    @Autowired
    private ReportingQueryPlanner planner;
    @Autowired
    private ReportingQueryExecutor executor;

    @Before
    public void setUpReportFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
    }

    @After
    public void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void executesWorkloadAggregationAgainstPostgreSQL() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");

        ReportingResult result = reportService
                .execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null));

        assertEquals(3, result.columns().size());
        assertEquals(2, result.rows().size());
        assertTrue(result.rows().stream().anyMatch(row -> "TB".equals(row.get("laboratory"))
                && "Complete Blood Count".equals(row.get("test")) && Long.valueOf(1).equals(row.get("numberOfTests"))));
        assertTrue(result.rows().stream().anyMatch(row -> "TestSection2".equals(row.get("laboratory"))
                && "Urinalysis".equals(row.get("test")) && Long.valueOf(1).equals(row.get("numberOfTests"))));
    }

    @Test
    public void appliesDateFiltersAndEmptyResults() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");

        ReportingResult filtered = reportService
                .execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 15), null));
        ReportingResult empty = reportService
                .execute(request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31), null));

        assertEquals(1, filtered.rows().size());
        assertTrue(empty.rows().isEmpty());
    }

    @Test
    public void supportsFieldSubsetsAndReturnsTotalMatchingRows() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");
        ReportingQueryRequest subsetRequest = new ReportingQueryRequest(List.of("laboratory", "numberOfTests"),
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null, 0, 100);
        ReportingQueryRequest pagedRequest = new ReportingQueryRequest(List.of("laboratory", "test", "numberOfTests"),
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null, 1, 1);

        ReportingResult subset = reportService.execute(subsetRequest);
        ReportingResult page = reportService.execute(pagedRequest);

        assertEquals(2, subset.columns().size());
        assertEquals(2, subset.rows().size());
        assertTrue(subset.rows().stream().allMatch(
                row -> row.containsKey("laboratory") && row.containsKey("numberOfTests") && !row.containsKey("test")));
        assertEquals(2, page.totalReturnedRows());
        assertEquals(1, page.rows().size());
        assertEquals("TestSection2", page.rows().get(0).get("laboratory"));
    }

    @Test
    public void samePlannerAndExecutorRunRootOnlyAndDifferentRelationshipReports() {
        ReportingQueryDefinition rootOnly = new ReportingQueryDefinition("TestSection",
                List.of(new ReportingSelectionDefinition("testSectionName", "laboratory", ReportingAggregation.NONE)),
                List.of(), List.of(),
                List.of(new ReportingOrderDefinition("testSectionName", ReportingSortDirection.ASC)), 0, 100);
        ReportingQueryDefinition differentPath = new ReportingQueryDefinition("Test",
                List.of(new ReportingSelectionDefinition("testSection.testSectionName", "laboratory",
                        ReportingAggregation.NONE)),
                List.of(), List.of("testSection.testSectionName"),
                List.of(new ReportingOrderDefinition("testSection.testSectionName", ReportingSortDirection.ASC)), 0,
                100);
        ReportingQueryRequest ignoredRequest = request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null);

        ReportingResult rootOnlyResult = executor.execute(planner.plan(rootOnly), ignoredRequest);
        ReportingResult differentPathResult = executor.execute(planner.plan(differentPath), ignoredRequest);

        assertEquals(2, rootOnlyResult.rows().size());
        assertEquals(2, rootOnlyResult.totalReturnedRows());
        assertTrue(rootOnlyResult.rows().stream().anyMatch(row -> "TB".equals(row.get("laboratory"))));
        assertTrue(differentPathResult.rows().size() >= 1);
        assertTrue(differentPathResult.totalReturnedRows() >= 1);
        assertTrue(differentPathResult.rows().stream()
                .anyMatch(row -> "TB".equals(row.get("laboratory")) || "TestSection2".equals(row.get("laboratory"))));
    }

    @Test
    public void rejectsInvalidFields() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");
        ReportingQueryRequest request = new ReportingQueryRequest(List.of("laboratory", "unknown", "numberOfTests"),
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null, 0, 100);

        try {
            reportService.execute(request);
            fail("Expected invalid field to be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Unsupported"));
        }
    }

    @Test
    public void unauthorizedLaboratoryScopeIsRejected() {
        authenticate("report-reader");

        try {
            reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), "2"));
            fail("Expected unauthorized laboratory scope to be rejected");
        } catch (ReportingException expected) {
            assertEquals(403, expected.status());
        }
    }

    @Test
    public void readOnlyExecutionDoesNotModifyOperationalRecords() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");
        Integer before = jdbcTemplate.queryForObject("select count(*) from clinlims.analysis", Integer.class);

        reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), null));

        Integer after = jdbcTemplate.queryForObject("select count(*) from clinlims.analysis", Integer.class);
        assertEquals(before, after);
    }

    private ReportingQueryRequest request(LocalDate start, LocalDate end, String laboratoryId) {
        return new ReportingQueryRequest(List.of("laboratory", "test", "numberOfTests"), start, end, laboratoryId, 0,
                100);
    }

    private void authenticate(String loginName, String... authorities) {
        List<SimpleGrantedAuthority> granted = java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new)
                .toList();
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(loginName, "N/A", granted));
    }
}
