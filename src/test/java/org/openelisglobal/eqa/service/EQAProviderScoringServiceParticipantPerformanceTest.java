package org.openelisglobal.eqa.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.eqa.dao.EQACycleDAO;
import org.openelisglobal.eqa.dao.EQADistributionDAO;
import org.openelisglobal.eqa.dao.EQAPanelDAO;
import org.openelisglobal.eqa.dao.EQAProgramEnrollmentDAO;
import org.openelisglobal.eqa.dao.EQAResultDAO;
import org.openelisglobal.eqa.valueholder.EQACycle;
import org.openelisglobal.eqa.valueholder.EQACycleStatus;
import org.openelisglobal.eqa.valueholder.EQADistribution;
import org.openelisglobal.eqa.valueholder.EQAPerformanceStatus;
import org.openelisglobal.eqa.valueholder.EQAProgram;
import org.openelisglobal.eqa.valueholder.EQAProgramEnrollment;
import org.openelisglobal.eqa.valueholder.EQAResult;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class EQAProviderScoringServiceParticipantPerformanceTest {

    private static final Long SCHEME_ID = 10L;
    private static final Long ORG_ID = 100L;

    private Object originalFactory;

    private EQAProviderScoringServiceImpl service;
    private EQAProgramService eqaProgramService;
    private EQACycleDAO eqaCycleDAO;
    private EQADistributionDAO eqaDistributionDAO;
    private EQAResultDAO eqaResultDAO;
    private EQAPanelDAO eqaPanelDAO;
    private EQAProgramEnrollmentDAO eqaProgramEnrollmentDAO;
    private EQAParticipantFollowupService followupService;
    private OrganizationService organizationService;
    private TestService testService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");

        testService = mock(TestService.class);
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        when(mockFactory.getBean(TestService.class)).thenReturn(testService);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);

        service = new EQAProviderScoringServiceImpl();
        eqaProgramService = mock(EQAProgramService.class);
        eqaCycleDAO = mock(EQACycleDAO.class);
        eqaDistributionDAO = mock(EQADistributionDAO.class);
        eqaResultDAO = mock(EQAResultDAO.class);
        eqaPanelDAO = mock(EQAPanelDAO.class);
        eqaProgramEnrollmentDAO = mock(EQAProgramEnrollmentDAO.class);
        followupService = mock(EQAParticipantFollowupService.class);
        organizationService = mock(OrganizationService.class);

        ReflectionTestUtils.setField(service, "eqaProgramService", eqaProgramService);
        ReflectionTestUtils.setField(service, "eqaCycleDAO", eqaCycleDAO);
        ReflectionTestUtils.setField(service, "eqaDistributionDAO", eqaDistributionDAO);
        ReflectionTestUtils.setField(service, "eqaResultDAO", eqaResultDAO);
        ReflectionTestUtils.setField(service, "eqaPanelDAO", eqaPanelDAO);
        ReflectionTestUtils.setField(service, "eqaProgramEnrollmentDAO", eqaProgramEnrollmentDAO);
        ReflectionTestUtils.setField(service, "followupService", followupService);
        ReflectionTestUtils.setField(service, "organizationService", organizationService);

        EQAProgram scheme = new EQAProgram();
        scheme.setId(SCHEME_ID);
        when(eqaProgramService.getMatch("id", SCHEME_ID)).thenReturn(Optional.of(scheme));
        when(followupService.countOpenProviderFollowupsByOrganization()).thenReturn(Collections.emptyMap());
        when(eqaProgramEnrollmentDAO.findByProgramId(SCHEME_ID)).thenReturn(List.of(enrollment(ORG_ID)));

        Organization org = new Organization();
        org.setId(String.valueOf(ORG_ID));
        org.setOrganizationName("Central Lab");
        when(organizationService.getOrganizationById(String.valueOf(ORG_ID))).thenReturn(org);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void mostRecentPerformance_reportsUnacceptableWhenAcceptablePrecedesFailureInSameCycle() {
        stubCycle(1L, 1, 11L, List.of(result(ORG_ID, 501L, EQAPerformanceStatus.ACCEPTABLE),
                result(ORG_ID, 502L, EQAPerformanceStatus.UNACCEPTABLE)));
        stubTest(501L, "Glucose");
        stubTest(502L, "Hemoglobin");

        List<Map<String, Object>> rows = service.getParticipantPerformance(SCHEME_ID);

        assertEquals(1, rows.size());
        assertEquals("UNACCEPTABLE", rows.get(0).get("mostRecentPerformance"));
        assertEquals(Integer.valueOf(1), rows.get(0).get("accepted"));
        assertEquals(Integer.valueOf(2), rows.get(0).get("judged"));
    }

    @Test
    public void mostRecentPerformance_reportsQuestionableWhenAcceptablePrecedesQuestionableInSameCycle() {
        stubCycle(1L, 1, 11L, List.of(result(ORG_ID, 501L, EQAPerformanceStatus.ACCEPTABLE),
                result(ORG_ID, 502L, EQAPerformanceStatus.QUESTIONABLE)));
        stubTest(501L, "Glucose");
        stubTest(502L, "Hemoglobin");

        List<Map<String, Object>> rows = service.getParticipantPerformance(SCHEME_ID);

        assertEquals(1, rows.size());
        assertEquals("QUESTIONABLE", rows.get(0).get("mostRecentPerformance"));
    }

    @Test
    public void mostRecentPerformance_doesNotLetOlderFailureOverrideNewerAcceptableCycle() {
        EQACycle older = cycle(1L, 1);
        EQACycle newer = cycle(2L, 2);
        when(eqaCycleDAO.findBySchemeIds(List.of(SCHEME_ID))).thenReturn(List.of(older, newer));
        stubCycleResults(older, 11L, List.of(result(ORG_ID, 501L, EQAPerformanceStatus.UNACCEPTABLE)));
        stubCycleResults(newer, 12L, List.of(result(ORG_ID, 501L, EQAPerformanceStatus.ACCEPTABLE),
                result(ORG_ID, 502L, EQAPerformanceStatus.ACCEPTABLE)));
        stubTest(501L, "Glucose");
        stubTest(502L, "Hemoglobin");

        List<Map<String, Object>> rows = service.getParticipantPerformance(SCHEME_ID);

        assertEquals(1, rows.size());
        assertEquals("ACCEPTABLE", rows.get(0).get("mostRecentPerformance"));
    }

    @Test
    public void mostRecentPerformance_skipsUnscoredNewestCycleToUsePreviousJudgedCycleWorst() {
        EQACycle older = cycle(1L, 1);
        EQACycle newer = cycle(2L, 2);
        when(eqaCycleDAO.findBySchemeIds(List.of(SCHEME_ID))).thenReturn(List.of(older, newer));
        stubCycleResults(newer, 12L, List.of(result(ORG_ID, 501L, null)));
        stubCycleResults(older, 11L, List.of(result(ORG_ID, 501L, EQAPerformanceStatus.ACCEPTABLE),
                result(ORG_ID, 502L, EQAPerformanceStatus.UNACCEPTABLE)));
        stubTest(501L, "Glucose");
        stubTest(502L, "Hemoglobin");

        List<Map<String, Object>> rows = service.getParticipantPerformance(SCHEME_ID);

        assertEquals(1, rows.size());
        assertEquals("UNACCEPTABLE", rows.get(0).get("mostRecentPerformance"));
    }

    @Test
    public void getParticipantPerformance_unknownSchemeThrowsIllegalArgumentException() {
        when(eqaProgramService.getMatch("id", 999L)).thenReturn(Optional.empty());

        try {
            service.getParticipantPerformance(999L);
            fail("Expected IllegalArgumentException for unknown scheme");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("999"));
        }
    }

    @Test
    public void getParticipantPerformance_missingOrganizationAndTestFallBackToIds() {
        when(organizationService.getOrganizationById(String.valueOf(ORG_ID))).thenReturn(null);
        when(testService.getTestById("777")).thenReturn(null);
        stubCycle(1L, 1, 11L, List.of(result(ORG_ID, 777L, EQAPerformanceStatus.ACCEPTABLE)));

        List<Map<String, Object>> rows = service.getParticipantPerformance(SCHEME_ID);

        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals(String.valueOf(ORG_ID), row.get("organizationName"));
        assertNull(row.get("region"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cycles = (List<Map<String, Object>>) row.get("cycles");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> analytes = (List<Map<String, Object>>) cycles.get(0).get("analytes");
        assertEquals("777", analytes.get(0).get("test"));
    }

    private void stubCycle(Long cycleId, int cycleNumber, Long distId, List<EQAResult> results) {
        EQACycle c = cycle(cycleId, cycleNumber);
        when(eqaCycleDAO.findBySchemeIds(List.of(SCHEME_ID))).thenReturn(List.of(c));
        stubCycleResults(c, distId, results);
    }

    private void stubCycleResults(EQACycle c, Long distId, List<EQAResult> results) {
        when(eqaCycleDAO.get(c.getId())).thenReturn(Optional.of(c));
        EQADistribution dist = new EQADistribution();
        dist.setId(distId);
        dist.setCycleId(c.getId());
        when(eqaDistributionDAO.getAllMatching("cycleId", c.getId())).thenReturn(List.of(dist));
        when(eqaResultDAO.findByDistributionId(distId)).thenReturn(results);
        when(eqaPanelDAO.getAllMatching("cycle.id", c.getId())).thenReturn(Collections.emptyList());
    }

    private void stubTest(Long testId, String name) {
        org.openelisglobal.test.valueholder.Test t = new org.openelisglobal.test.valueholder.Test();
        t.setId(String.valueOf(testId));
        t.setName(name);
        when(testService.getTestById(String.valueOf(testId))).thenReturn(t);
    }

    private static EQACycle cycle(Long id, int number) {
        EQACycle c = new EQACycle();
        c.setId(id);
        c.setCycleNumber(number);
        c.setCycleName("Cycle " + number);
        c.setStatus(EQACycleStatus.SCORED);
        return c;
    }

    private static EQAProgramEnrollment enrollment(Long orgId) {
        EQAProgramEnrollment e = new EQAProgramEnrollment();
        e.setOrganizationId(orgId);
        e.setStatus("Active");
        return e;
    }

    private static EQAResult result(Long orgId, Long testId, EQAPerformanceStatus status) {
        EQAResult r = new EQAResult();
        r.setParticipantOrganizationId(orgId);
        r.setTestId(testId);
        r.setResultValue(BigDecimal.TEN);
        r.setPerformanceStatus(status);
        return r;
    }
}
