package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.resultvalidation.action.util.ResultValidationPaging;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultService;
import org.openelisglobal.typeoftestresult.valueholder.TypeOfTestResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1200 follow-up (S-08 FR-04): the validation page lists the failed field
 * QC of every lab number it shows, whatever the search, and one acknowledgment
 * covers each of those lab numbers, so the release the server would otherwise
 * refuse with {@code qcAcknowledgmentRequired} goes through.
 *
 * <p>
 * Fixture: {@code testdata/validation-qc-ack-queue.xml}. Lab Unit 1 holds three
 * clear client analyses: VAL-QCQ-001 (analysis 300) with a failed field BLANK
 * (analysis 301), VAL-QCQ-002 (analysis 310) without QC, and VAL-QCQ-003
 * (analysis 320) with a failed DUPLICATE (analysis 321).
 */
@Transactional
public class AccessionValidationQcAckQueueTest extends BaseWebContextSensitiveTest {

    private static final String BLANK_ID = "301";
    private static final String DUPLICATE_ID = "321";
    private static final String JUSTIFICATION = "Field blank and duplicate reviewed with the sampler";

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private TypeOfTestResultService typeOfTestResultService;
    @Autowired
    private UserService userService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PagingProperties pagingProperties;
    @Autowired
    private ResultValidationService resultValidationService;

    private final ObjectMapper mapper = new ObjectMapper();
    private MockHttpSession session;
    private String bulkFlagBefore;
    private Integer pageSizeBefore;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/validation-qc-ack-queue.xml");
        TypeOfTestResult numeric = typeOfTestResultService.getTypeOfTestResultByType("N");
        assertNotNull("Numeric result type must be provided by database migrations", numeric);
        jdbcTemplate.update(
                "UPDATE clinlims.result_limits SET max_age = 'Infinity', test_result_type_id = ? WHERE id = 1",
                Integer.valueOf(numeric.getId()));
        authenticateAs("testUser");
        statusService.refreshCache();
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of("9400")), "1");
        entityManager.flush();
        entityManager.clear();
        session = buildValidatorSession();
        bulkFlagBefore = ConfigurationProperties.getInstance().getPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR);
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR, "true");
        pageSizeBefore = pagingProperties.getValidationPageSize();
    }

    @After
    public void restoreConfiguration() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR,
                bulkFlagBefore == null ? "true" : bulkFlagBefore);
        pagingProperties.setValidationPageSize(pageSizeBefore);
    }

    private MockHttpSession buildValidatorSession() {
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

    private static String day(String isoDate) {
        return DateUtil.formatDateAsText(java.sql.Date.valueOf(isoDate));
    }

    /** The QC failures the page lists for a search: analysis id to lab number. */
    private Map<String, String> qcFailures(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/rest/AccessionValidation").session(session);
        for (int i = 0; i < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        Map<String, String> failures = new TreeMap<>();
        for (JsonNode failure : mapper.readTree(body).path("qcFailureList")) {
            failures.put(failure.path("analysisId").asText(), failure.path("accessionNumber").asText());
        }
        return failures;
    }

    private static Map<String, String> bothFailures() {
        return Map.of(BLANK_ID, "VAL-QCQ-001", DUPLICATE_ID, "VAL-QCQ-003");
    }

    private int acknowledge(String body) throws Exception {
        int status = mockMvc.perform(post("/rest/AccessionValidation/qc-acknowledgment").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
        entityManager.flush();
        entityManager.clear();
        return status;
    }

    private int acknowledgmentsOf(String analysisId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.validation_qc_acknowledgment WHERE analysis_id = ?", Integer.class,
                Integer.valueOf(analysisId));
    }

    private static String acknowledgeBody(String... accessionNumbers) {
        return "{\"accessionNumbers\":[\"" + String.join("\",\"", accessionNumbers) + "\"],\"justification\":\""
                + JUSTIFICATION + "\"}";
    }

    private static String releaseLabUnitBody() {
        return "{\"testSectionId\":\"1\",\"doRange\":true,\"rows\":["
                + "{\"analysisId\":\"300\",\"accessionNumber\":\"VAL-QCQ-001\",\"noteContext\":\"VALIDATION\"},"
                + "{\"analysisId\":\"310\",\"accessionNumber\":\"VAL-QCQ-002\",\"noteContext\":\"VALIDATION\"},"
                + "{\"analysisId\":\"320\",\"accessionNumber\":\"VAL-QCQ-003\",\"noteContext\":\"VALIDATION\"}]}";
    }

    @Test
    public void aLabUnitSearchListsTheFailedQcOfEveryLabNumberOnThePage() throws Exception {
        assertEquals(bothFailures(), qcFailures("testSectionId", "1"));
    }

    @Test
    public void aLabUnitSearchNamesTheQcTypeOfEachFailure() throws Exception {
        String body = mockMvc.perform(get("/rest/AccessionValidation").param("testSectionId", "1").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, String> types = new TreeMap<>();
        for (JsonNode failure : mapper.readTree(body).path("qcFailureList")) {
            types.put(failure.path("analysisId").asText(), failure.path("qcType").asText());
        }
        assertEquals(Map.of(BLANK_ID, "BLANK", DUPLICATE_ID, "DUPLICATE"), types);
    }

    @Test
    public void theLegacyLabUnitSearchListsThemToo() throws Exception {
        assertEquals(bothFailures(), qcFailures("unitType", "1"));
    }

    @Test
    public void aDateSearchListsThemToo() throws Exception {
        assertEquals(bothFailures(), qcFailures("fromDate", day("2025-06-01"), "toDate", day("2025-06-01")));
    }

    @Test
    public void aLabNumberRangeListsThemToo() throws Exception {
        assertEquals(bothFailures(), qcFailures("labNumberFrom", "VAL-QCQ-001", "labNumberTo", "VAL-QCQ-003"));
    }

    @Test
    public void aSingleLabNumberListsOnlyItsOwnFailure() throws Exception {
        assertEquals(Map.of(DUPLICATE_ID, "VAL-QCQ-003"),
                qcFailures("accessionNumber", "VAL-QCQ-003", "doRange", "false"));
    }

    @Test
    public void eachPageListsTheFailuresOfItsOwnLabNumbers() throws Exception {
        pagingProperties.setValidationPageSize(1);

        assertEquals(Map.of(BLANK_ID, "VAL-QCQ-001"), qcFailures("testSectionId", "1"));
        assertEquals(Map.of(DUPLICATE_ID, "VAL-QCQ-003"), qcFailures("testSectionId", "1", "page", "2"));
    }

    @Test
    public void onlyTheServedPageIsLookedUpInItsRunsAndALaterPageGetsItsOwn() throws Exception {
        pagingProperties.setValidationPageSize(1);
        long firstRun = runOf("300");
        long lastRun = runOf("320");

        mockMvc.perform(get("/rest/AccessionValidation").param("testSectionId", "1").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='300')].runQc.runId").value((int) firstRun));
        assertNull("a row on a page not served is not looked up in its run", cachedRow("320").getRunQc());

        mockMvc.perform(
                get("/rest/AccessionValidation").param("testSectionId", "1").param("page", "2").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='320')].runQc.runId").value((int) lastRun))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='320')].runQc.verdict").value("NOT_REQUIRED"));
    }

    private long runOf(String analysisId) {
        long runId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.result_run (id, source, state, opened_at, last_activity_at)"
                + " VALUES (?, 'ANALYZER', 'OPEN', now(), now())", runId);
        jdbcTemplate.update("UPDATE clinlims.result SET run_id = ? WHERE analysis_id = ?::numeric", runId, analysisId);
        return runId;
    }

    @SuppressWarnings("unchecked")
    private AnalysisItem cachedRow(String analysisId) {
        List<List<AnalysisItem>> pages = (List<List<AnalysisItem>>) session
                .getAttribute(ResultValidationPaging.RESULT_VALIDATION_SESSION_CACHE);
        return pages.stream().flatMap(List::stream).filter(row -> analysisId.equals(row.getAnalysisId())).findFirst()
                .orElseThrow();
    }

    @Test
    public void acknowledgingSeveralLabNumbersAcknowledgesEachFailureAndEmptiesTheList() throws Exception {
        assertEquals(204, acknowledge(acknowledgeBody("VAL-QCQ-001", "VAL-QCQ-003")));

        assertEquals(1, acknowledgmentsOf(BLANK_ID));
        assertEquals(1, acknowledgmentsOf(DUPLICATE_ID));
        assertEquals(Map.of(), qcFailures("testSectionId", "1"));
    }

    @Test
    public void afterTheAcknowledgmentTheLabUnitBulkReleaseReleasesEveryLabNumber() throws Exception {
        assertEquals(204, acknowledge(acknowledgeBody("VAL-QCQ-001", "VAL-QCQ-003")));

        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(releaseLabUnitBody())).andExpect(status().isOk())
                .andExpect(jsonPath("$.released.length()").value(3));
        entityManager.flush();
        entityManager.clear();

        String finalized = statusService.getStatusID(AnalysisStatus.Finalized);
        assertEquals(finalized, analysisService.get("300").getStatusId());
        assertEquals(finalized, analysisService.get("310").getStatusId());
        assertEquals(finalized, analysisService.get("320").getStatusId());
    }

    @Test
    public void withoutTheAcknowledgmentTheLabUnitBulkReleaseIsRefused() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(releaseLabUnitBody())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("qcAcknowledgmentRequired"));
    }

    @Test
    public void theAcknowledgmentCoversOnlyTheFailuresThePageListed() throws Exception {
        assertEquals(204, acknowledge("{\"accessionNumbers\":[\"VAL-QCQ-001\",\"VAL-QCQ-003\"],\"analysisIds\":[\""
                + BLANK_ID + "\",\"300\"],\"justification\":\"" + JUSTIFICATION + "\"}"));

        assertEquals(1, acknowledgmentsOf(BLANK_ID));
        assertEquals("a failure the page did not list waits for the next load", 0, acknowledgmentsOf(DUPLICATE_ID));
        assertEquals("a listed id that is no failure gets nothing", 0, acknowledgmentsOf("300"));
        assertEquals(Map.of(DUPLICATE_ID, "VAL-QCQ-003"), qcFailures("testSectionId", "1"));
    }

    @Test
    public void acknowledgingTwiceKeepsOneAcknowledgmentPerFailure() throws Exception {
        assertEquals(204, acknowledge(acknowledgeBody("VAL-QCQ-001", "VAL-QCQ-003")));
        assertEquals(204, acknowledge(acknowledgeBody("VAL-QCQ-001", "VAL-QCQ-003")));

        assertEquals(1, acknowledgmentsOf(BLANK_ID));
        assertEquals(1, acknowledgmentsOf(DUPLICATE_ID));
    }

    @Test
    public void anUnknownLabNumberAcknowledgesNothing() throws Exception {
        assertEquals(404, acknowledge(acknowledgeBody("VAL-QCQ-001", "VAL-QCQ-404")));

        assertEquals(0, acknowledgmentsOf(BLANK_ID));
        assertEquals(bothFailures(), qcFailures("testSectionId", "1"));
    }

    @Test
    public void theSingleLabNumberBodyAcknowledgesOnlyThatLabNumber() throws Exception {
        assertEquals(204,
                acknowledge("{\"accessionNumber\":\"VAL-QCQ-003\",\"justification\":\"" + JUSTIFICATION + "\"}"));

        assertEquals(0, acknowledgmentsOf(BLANK_ID));
        assertEquals(1, acknowledgmentsOf(DUPLICATE_ID));
        assertEquals(Map.of(BLANK_ID, "VAL-QCQ-001"), qcFailures("testSectionId", "1"));
    }

    @Test
    public void aBodyWithoutLabNumbersOrJustificationIsRefused() throws Exception {
        assertEquals(400, acknowledge("{\"accessionNumbers\":[],\"justification\":\"" + JUSTIFICATION + "\"}"));
        assertEquals(400, acknowledge("{\"accessionNumbers\":[\"VAL-QCQ-001\"],\"justification\":\" \"}"));

        assertEquals(0, acknowledgmentsOf(BLANK_ID));
    }

    @Test
    public void theServiceRecordsOneAcknowledgmentPerFailureWhenAskedTwice() {
        assertEquals(2,
                resultValidationService.acknowledgeQcFailures(List.of(BLANK_ID, DUPLICATE_ID), 1, JUSTIFICATION));
        assertEquals(0,
                resultValidationService.acknowledgeQcFailures(List.of(BLANK_ID, DUPLICATE_ID), 1, JUSTIFICATION));
        entityManager.flush();

        assertEquals(1, acknowledgmentsOf(BLANK_ID));
        assertEquals(1, acknowledgmentsOf(DUPLICATE_ID));
    }
}
