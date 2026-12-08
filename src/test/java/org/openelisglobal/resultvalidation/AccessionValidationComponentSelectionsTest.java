package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.result.action.util.ResultsLoadUtility;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class AccessionValidationComponentSelectionsTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "VAL-MS-001";

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private ResultsValidationUtility validationUtility;

    @Autowired
    private ResultsLoadUtility resultsLoadUtility;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/component-selections.xml");
        jdbcTemplate.update("INSERT INTO clinlims.status_of_sample (id, description, code, status_type, name,"
                + " is_active, lastupdated) VALUES (9406, 'Finalized', '6', 'ANALYSIS', 'Finalized', 'Y', NOW()),"
                + " (9407, 'Testing finished', '3', 'ORDER', 'Testing finished', 'Y', NOW()),"
                + " (9408, 'Testing Started', '96', 'ORDER', 'Testing Started', 'Y', NOW())");
        statusService.refreshCache();
        authenticateAs("testUser");
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of("9400")), "1");
        entityManager.flush();
        entityManager.clear();
        session = validatorSession();
    }

    @Test
    public void eachSelectionPartIsItsOwnRowWithItsOwnSelections() {
        Map<String, String> selectionsByRow = validationUtility
                .getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(ACCESSION)).stream()
                .collect(Collectors.toMap(AnalysisItem::getTestName, AnalysisItem::getMultiSelectResultValues));

        assertEquals(Map.of("Appearance(Swab) — Colour", "{\"1\":\"9301,9303\"}", "Appearance(Swab) — Size",
                "{\"1\":\"9302\"}"), selectionsByRow);
    }

    /**
     * OGC-1239: Validation offered a test's answers newest row first, while Results
     * Entry offers them in the order the Test Catalog sets, so the same answers
     * read in a different order on the two screens.
     */
    @Test
    public void validationOffersEachPartsAnswersInTheirConfiguredOrder() {
        Map<String, List<String>> answersByRow = validationUtility
                .getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(ACCESSION)).stream()
                .collect(Collectors.toMap(AnalysisItem::getTestName,
                        row -> row.getDictionaryResults().stream().map(IdValuePair::getId).toList()));

        assertEquals(Map.of("Appearance(Swab) — Colour", List.of("0", "9301", "9303"), "Appearance(Swab) — Size",
                List.of("0", "9302", "9304")), answersByRow);
    }

    @Test
    public void validationKeepsAPartsSelectionsTogetherWhenNoPartIsFlaggedPrimary() {
        noPrimaryAndRedWithNoComponent();
        assertEquals(List.of("{\"1\":\"9301,9303\"}", "{\"1\":\"9302\"}"),
                validationUtility.getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(ACCESSION))
                        .stream().map(AnalysisItem::getMultiSelectResultValues).sorted().toList());
    }

    @Test
    public void resultsEntryKeepsAPartsSelectionsTogetherWhenNoPartIsFlaggedPrimary() {
        noPrimaryAndRedWithNoComponent();
        assertEquals(List.of("vms-colour: VMS Red,VMS Blue", "vms-size: VMS Large"),
                resultsLoadUtility.getGroupedTestsForSample(sampleService.getSampleByAccessionNumber(ACCESSION))
                        .stream().filter(row -> row.getAnalysisId() != null)
                        .map(row -> row.getTestResultComponentId() + ": " + row.getResultValue()).sorted().toList());
    }

    @Test
    public void validationLooksUpAPartsPrimaryOnceRatherThanPerSelection() {
        assertComponentLookupsDoNotGrowWithSelectionsMissingAPart(() -> validationUtility
                .getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(ACCESSION)));
    }

    @Test
    public void resultsEntryLooksUpAPartsPrimaryOnceRatherThanPerSelection() {
        assertComponentLookupsDoNotGrowWithSelectionsMissingAPart(
                () -> resultsLoadUtility.getGroupedTestsForSample(sampleService.getSampleByAccessionNumber(ACCESSION)));
    }

    @Test
    public void validatingAPartValidatesAllOfItsSelections() throws Exception {
        release("100").andExpect(jsonPath("$.outcome").value("accepted"));
        assertEquals("only Size is left to validate", List.of("101"), queueResultIds());

        release("101").andExpect(jsonPath("$.outcome").value("released"));
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), analysisService.get("100").getStatusId());
    }

    @Test
    public void validatingAPartKeepsTheSelectionsOfAPrimaryWithNoComponentOnRecord() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.test_result SET component_id = NULL WHERE id IN (1, 3)");
        entityManager.clear();

        release("101");
        release("100");

        assertEquals(List.of("9301", "9302", "9303"), jdbcTemplate.queryForList(
                "SELECT value FROM clinlims.result WHERE analysis_id = 100 ORDER BY value", String.class));
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), analysisService.get("100").getStatusId());
    }

    @Test
    public void savingAPartOnResultsEntryEchoesOnlyThatPartsSelections() throws Exception {
        String testDate = org.openelisglobal.common.util.DateUtil.formatDateAsText(new java.util.Date()) + " 09:15";
        String body = "{\"testResult\":{\"analysisId\":\"100\",\"accessionNumber\":\"" + ACCESSION
                + "\",\"resultId\":\"101\",\"testId\":\"1\",\"testResultComponentId\":\"vms-size\","
                + "\"resultType\":\"M\",\"multiSelectResultValues\":\"{\\\"1\\\":\\\"9302,9304\\\"}\","
                + "\"testDate\":\"" + testDate + "\",\"isModified\":true,\"valid\":true,\"reportable\":true,"
                + "\"analysisLastupdated\":\"" + analysisService.get("100").getLastupdated().getTime()
                + "\",\"note\":\"\"}}";

        mockMvc.perform(post("/rest/results-entry/analysis/100/result").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultValue").value("VMS Large,VMS Small"));
    }

    private void assertComponentLookupsDoNotGrowWithSelectionsMissingAPart(Runnable load) {
        jdbcTemplate.update("UPDATE clinlims.test_result SET component_id = NULL WHERE id = 1");
        componentLookupsWhile(load);
        long oneSelectionMissingAPart = componentLookupsWhile(load);
        jdbcTemplate.update("UPDATE clinlims.test_result SET component_id = NULL WHERE id = 3");
        long twoSelectionsMissingAPart = componentLookupsWhile(load);
        assertTrue(twoSelectionsMissingAPart + " component lookups, up from " + oneSelectionMissingAPart,
                twoSelectionsMissingAPart <= oneSelectionMissingAPart);
    }

    private long componentLookupsWhile(Runnable load) {
        entityManager.clear();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean wasEnabled = statistics.isStatisticsEnabled();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            load.run();
            return Arrays.stream(statistics.getQueries()).filter(q -> q.startsWith("from TestResultComponent"))
                    .mapToLong(q -> statistics.getQueryStatistics(q).getExecutionCount()).sum();
        } finally {
            statistics.setStatisticsEnabled(wasEnabled);
        }
    }

    private void noPrimaryAndRedWithNoComponent() {
        jdbcTemplate.update(
                "UPDATE clinlims.test_result_component SET is_primary = false WHERE id IN ('vms-colour', 'vms-size')");
        jdbcTemplate.update("UPDATE clinlims.test_result SET component_id = NULL WHERE id = 1");
        entityManager.clear();
    }

    private org.springframework.test.web.servlet.ResultActions release(String resultId) throws Exception {
        JsonNode row = null;
        for (JsonNode candidate : queue()) {
            if (resultId.equals(candidate.path("resultId").asText())) {
                row = candidate;
            }
        }
        org.springframework.test.web.servlet.ResultActions response = mockMvc
                .perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(row.toString()))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        return response;
    }

    private JsonNode queue() throws Exception {
        String body = mockMvc
                .perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(body).path("resultList");
    }

    private List<String> queueResultIds() throws Exception {
        List<String> ids = new ArrayList<>();
        for (JsonNode row : queue()) {
            ids.add(row.path("resultId").asText());
        }
        Collections.sort(ids);
        return ids;
    }

    private MockHttpSession validatorSession() {
        UserDetails userDetails = User.withUsername("testUser").password("N/A")
                .authorities("ROLE_ADMIN", "ROLE_VALIDATION").build();
        SecurityContext securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));
        UserSessionData userSessionData = new UserSessionData();
        userSessionData.setSytemUserId(1);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, userSessionData);
        return httpSession;
    }
}
