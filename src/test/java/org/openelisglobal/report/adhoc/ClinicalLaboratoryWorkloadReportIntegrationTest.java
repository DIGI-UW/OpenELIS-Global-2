package org.openelisglobal.report.adhoc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.userrole.valueholder.LabUnitRoleMap;
import org.openelisglobal.userrole.valueholder.UserLabUnitRoles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Transactional
public class ClinicalLaboratoryWorkloadReportIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ClinicalLaboratoryWorkloadReportService reportService;
    @Autowired
    private ReportingQueryPlanner planner;
    @Autowired
    private ReportingQueryExecutor executor;

    @PersistenceContext
    private EntityManager entityManager;

    private RequestAttributes previousRequestAttributes;

    @Before
    public void setUpReportFixture() throws Exception {
        executeDataSetWithStateManagement("testdata/reporting-sample-testing.xml");
        previousRequestAttributes = RequestContextHolder.getRequestAttributes();

        LabUnitRoleMap sectionRole = new LabUnitRoleMap();
        sectionRole.setLabUnit("1");
        sectionRole.setRoles(Set.of("5"));
        UserLabUnitRoles readerRoles = new UserLabUnitRoles();
        readerRoles.setId(2);
        readerRoles.setLabUnitRoleMap(Set.of(sectionRole));
        entityManager.persist(readerRoles);
        entityManager.flush();
    }

    @After
    public void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.setRequestAttributes(previousRequestAttributes);
    }

    @Test
    public void executesWorkloadAggregationAgainstPostgreSQL() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");

        ReportingResult result = reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16)));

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
                .execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 15)));
        ReportingResult empty = reportService.execute(request(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 31)));

        assertEquals(1, filtered.rows().size());
        assertTrue(empty.rows().isEmpty());
    }

    @Test
    public void supportsFieldSubsetsAndReturnsTotalMatchingRows() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");
        ReportingQueryRequest subsetRequest = new ReportingQueryRequest(List.of("laboratory", "numberOfTests"),
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), 0, 100);
        ReportingQueryRequest pagedRequest = new ReportingQueryRequest(List.of("laboratory", "test", "numberOfTests"),
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), 1, 1);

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
        ReportingQueryRequest ignoredRequest = request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16));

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
                LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16), 0, 100);

        try {
            reportService.execute(request);
            fail("Expected invalid field to be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Unsupported"));
        }
    }

    @Test
    public void reportReaderWithoutAssignedSectionsSeesNoRows() {
        authenticate("unassigned-reader");

        ReportingResult result = reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16)));

        assertTrue(result.rows().isEmpty());
    }

    @Test
    public void reportReaderSeesOnlySectionsAssignedToAuthenticatedSystemUser() {
        authenticate("report-reader");

        ReportingResult result = reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16)));

        assertEquals(1, result.rows().size());
        assertEquals("TB", result.rows().get(0).get("laboratory"));
        assertEquals("Complete Blood Count", result.rows().get(0).get("test"));
        assertEquals(Long.valueOf(1), result.rows().get(0).get("numberOfTests"));
    }

    @Test
    public void readOnlyExecutionDoesNotModifyOperationalRecords() {
        authenticate("report-admin", "ROLE_GLOBAL_ADMIN");
        Integer before = jdbcTemplate.queryForObject("select count(*) from clinlims.analysis", Integer.class);

        reportService.execute(request(LocalDate.of(2023, 11, 15), LocalDate.of(2023, 11, 16)));

        Integer after = jdbcTemplate.queryForObject("select count(*) from clinlims.analysis", Integer.class);
        assertEquals(before, after);
    }

    private ReportingQueryRequest request(LocalDate start, LocalDate end) {
        return new ReportingQueryRequest(List.of("laboratory", "test", "numberOfTests"), start, end, 0, 100);
    }

    private void authenticate(String loginName, String... authorities) {
        List<SimpleGrantedAuthority> granted = java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new)
                .toList();
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(new UsernamePasswordAuthenticationToken(
                User.withUsername(loginName).password("N/A").authorities(granted).build(), "N/A", granted));
        SecurityContextHolder.setContext(securityContext);

        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        servletRequest.getSession().setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                securityContext);
        servletRequest.getSession().setAttribute("userSessionData", new UserSessionData());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(servletRequest));
    }
}
