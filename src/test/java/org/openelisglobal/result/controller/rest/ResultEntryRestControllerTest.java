package org.openelisglobal.result.controller.rest;

import static org.hamcrest.CoreMatchers.everyItem;
import static org.hamcrest.CoreMatchers.hasItem;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.esig.service.ElectronicSignatureService.ResultSignature;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.referral.fhir.service.FhirReferralServiceImpl;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.result.action.util.ResultsPaging;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.UnexpectedRollbackException;

/**
 * OGC-1020 (R1) — unified Results worklist REST surface: per-analysis save
 * scoping (FR-O1), optimistic stale-save rejection (FR-O2), session-bound
 * presence (FR-O3), and lab-unit domain (FR-M1).
 */
public class ResultEntryRestControllerTest extends BaseWebContextSensitiveTest {

    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private javax.sql.DataSource dataSource;
    @Autowired
    private RunQcService runQcService;
    @Autowired
    private MicroCaseDAO microCases;
    @Autowired
    private MicroCaseAnalysisDAO microCaseAnalyses;
    @Autowired
    private FhirPersistanceService fhirPersistanceService;
    @Autowired
    private ReferralService referralService;
    @Autowired
    private org.openelisglobal.esig.service.ElectronicSignatureService electronicSignatureService;
    @Autowired
    private UserService userService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    @Qualifier("notificationDAO")
    private NotificationDAO notificationDAO;

    private static final String ENTRY_SIGNER = "Entry Signer 1754";
    private static final String UNIT_ONE_VALIDATOR = "9431";
    private static final String UNIT_TWO_VALIDATOR = "9432";

    private JdbcTemplate jdbc;
    private MockHttpSession session;

    @After
    public void resetResultConfiguration() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "false");
        ConfigurationProperties.getInstance().setPropertyValue(Property.customCriticalMessage, "");
    }

    /** Signatures are immutable row by row, so they are cleared as a table. */
    @After
    public void removeEntrySignatures() {
        jdbc.execute("TRUNCATE TABLE clinlims.electronic_signature_result");
        jdbc.execute("TRUNCATE TABLE clinlims.electronic_signature");
    }

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/result.xml");
        jdbc = new JdbcTemplate(dataSource);
        seedAnalysisStatuses();
        jdbc.update("UPDATE clinlims.test_section SET domain = 'ENVIRONMENTAL' WHERE id = 2");
        // result.xml's panel rows omit lastupdated; a null @Version makes
        // Hibernate treat the referenced Panel as transient when the analysis
        // update cascades, failing the save.
        jdbc.update("UPDATE clinlims.panel SET lastupdated = NOW() WHERE lastupdated IS NULL");
        // R2 (OGC-1021): a real instrument, so analysis.analyzer_id's FK holds
        jdbc.update("INSERT INTO clinlims.analyzer (id, name, is_active, last_updated)"
                + " VALUES (9201, 'Leonardo', true, NOW()) ON CONFLICT (id) DO NOTHING");
        // R2 (OGC-1021): the worklist GET filters by lab-unit Results roles —
        // grant user 1 the Results role (id 5 in result.xml) on all lab units
        jdbc.update("INSERT INTO clinlims.user_lab_unit_roles (system_user_id, last_updated) VALUES (1, NOW())"
                + " ON CONFLICT (system_user_id) DO NOTHING");
        jdbc.update("INSERT INTO clinlims.lab_unit_role_map (lab_unit_role_map_id, lab_unit) VALUES (-9301,"
                + " 'AllLabUnits') ON CONFLICT (lab_unit_role_map_id) DO NOTHING");
        jdbc.update("INSERT INTO clinlims.lab_unit_roles (system_user_id, lab_unit_role_map_id) VALUES (1, -9301)"
                + " ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO clinlims.lab_roles (lab_unit_role_map_id, role) VALUES (-9301, '5')"
                + " ON CONFLICT DO NOTHING");
        statusService.refreshCache();
        session = buildAuthenticatedSession("admin");
    }

    /**
     * result.xml carries only the Finalized ANALYSIS status; the save path's status
     * transition needs the full named set (StatusService.addToAnalysisMap).
     */
    private void seedAnalysisStatuses() {
        String[][] statuses = { { "9101", "Not Tested", "4", "ANALYSIS" }, { "9102", "Test Canceled", "5", "ANALYSIS" },
                { "9103", "Technical Acceptance", "7", "ANALYSIS" }, { "9104", "Technical Rejected", "8", "ANALYSIS" },
                { "9105", "Biologist Rejection", "9", "ANALYSIS" }, { "9106", "Sample Rejected", "10", "ANALYSIS" },
                { "9107", "NonConforming", "11", "ANALYSIS" }, { "9108", "Test Entered", "12", "ORDER" },
                { "9109", "Testing Started", "13", "ORDER" }, { "9110", "Testing finished", "14", "ORDER" } };
        for (String[] status : statuses) {
            jdbc.update(
                    "INSERT INTO clinlims.status_of_sample (id, name, code, status_type, is_active, display_key,"
                            + " description, lastupdated) VALUES (?::numeric, ?, ?::numeric, ?, 'Y', ?, ?, NOW())",
                    status[0], status[1], status[2], status[3], "status." + status[0], status[1]);
        }
    }

    private MockHttpSession buildAuthenticatedSession(String loginName) {
        UserDetails userDetails = User.withUsername(loginName).password("N/A").authorities("ROLE_ADMIN", "ROLE_RESULTS")
                .build();
        SecurityContext sc = new SecurityContextImpl();
        sc.setAuthentication(new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));

        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);

        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, sc);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return httpSession;
    }

    private String currentToken(String analysisId) {
        Timestamp lastupdated = analysisService.get(analysisId).getLastupdated();
        return String.valueOf(lastupdated.getTime());
    }

    private String saveBody(String analysisId, String resultId, String testId, String value, String token) {
        String accessionNumber = "1".equals(analysisId) ? "12345" : "13333";
        // combined "date time" — the format ResultsLoadUtility actually emits;
        // regression for the validateTestDate date-portion fix (OGC-1020)
        String testDate = org.openelisglobal.common.util.DateUtil.formatDateAsText(new java.util.Date()) + " 09:15";
        return "{\"testResult\":{" + "\"analysisId\":\"" + analysisId + "\"," + "\"accessionNumber\":\""
                + accessionNumber + "\"," + "\"resultId\":\"" + resultId + "\"," + "\"testId\":\"" + testId + "\","
                + "\"resultType\":\"N\"," + "\"resultValue\":\"" + value + "\"," + "\"testDate\":\"" + testDate + "\","
                + "\"isModified\":true," + "\"valid\":true," + "\"reportable\":true,"
                + (token == null ? "" : "\"analysisLastupdated\":\"" + token + "\",") + "\"note\":\"\"}}";
    }

    private String saveBodyWithExtras(String analysisId, String resultId, String testId, String value, String token,
            String extraJsonFields) {
        String base = saveBody(analysisId, resultId, testId, value, token);
        return base.replace("\"note\":\"\"}}", extraJsonFields + "}}");
    }

    @Test
    public void save_ofADuplicateQcSamplesFirstResult_isStoredAndComparedWithItsFieldSample() throws Exception {
        orderDuplicateOfSpecimen601();

        saveDuplicateResult("85.0");

        List<Result> stored = resultService.getResultsByAnalysis(analysisService.get("9601"));
        assertEquals(1, stored.size());
        assertEquals("85.0", stored.get(0).getValue());
        assertEquals("the duplicate matches its field sample's 85.0", "PASS",
                String.valueOf(stored.get(0).getQcEvaluation()));
    }

    @Test
    public void save_ofADuplicate_isComparedWithTheTestOrderedAgainOnItsFieldSample_notTheCancelledOne()
            throws Exception {
        orderDuplicateOfSpecimen601();
        jdbc.update("UPDATE clinlims.analysis SET status_id = ?::numeric WHERE id = 1",
                statusService.getStatusID(AnalysisStatus.Canceled));
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, revision, status_id,"
                + " analysis_type, is_reportable, lastupdated) VALUES (9602, 601, 1, 1, 0, ?::numeric,"
                + " 'MANUAL', 'Y', NOW())", statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, result_type, value, is_reportable, lastupdated)"
                + " VALUES (9602, 9602, 'N', '40.0', 'Y', NOW())");

        saveDuplicateResult("40.0");

        Result stored = resultService.getResultsByAnalysis(analysisService.get("9601")).get(0);
        assertEquals("40.0 matches the re-order's 40.0, not the cancelled order's 85.0", "PASS",
                String.valueOf(stored.getQcEvaluation()));
    }

    private void orderDuplicateOfSpecimen601() {
        jdbc.update("INSERT INTO clinlims.sample_item (id, sort_order, status_id, samp_id, typeosamp_id, lastupdated)"
                + " VALUES (9601, 2, 1, 1, 3, NOW())");
        jdbc.update("INSERT INTO clinlims.sample_item_qc_profile (id, sample_item_id, qc_type, parent_sample_item_id,"
                + " sys_user_id, last_updated) VALUES ('qc-dup-9601', 9601, 'DUPLICATE', 601, 1, NOW())");
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, revision, status_id,"
                + " analysis_type, is_reportable, lastupdated) VALUES (9601, 9601, 1, 1, 0, ?::numeric,"
                + " 'MANUAL', 'Y', NOW())", statusService.getStatusID(AnalysisStatus.NotStarted));
    }

    private void saveDuplicateResult(String value) throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/9601/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("9601", "", "1", value, currentToken("9601")).replace("13333", "12345"))
                .session(session)).andExpect(status().isOk());
    }

    @Test
    public void save_ofANoteAloneOnATestNotStarted_keepsItOutOfValidationWhereEveryResultIsValidated()
            throws Exception {
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, revision, status_id,"
                + " analysis_type, is_reportable, lastupdated) VALUES (9603, 601, 1, 1, 0, ?::numeric,"
                + " 'MANUAL', 'Y', NOW())", statusService.getStatusID(AnalysisStatus.NotStarted));
        String validateAll = ConfigurationProperties.getInstance().getPropertyValue(Property.ALWAYS_VALIDATE_RESULTS);
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALWAYS_VALIDATE_RESULTS, "true");
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/9603/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBodyWithExtras("9603", "", "1", "", currentToken("9603"),
                            "\"note\":\"Sample label checked\",\"noteVisibility\":\"I\",\"multiSelectResultValues\":\"{}\"")
                            .replace("13333", "12345"))
                    .session(session)).andExpect(status().isOk());
        } finally {
            ConfigurationProperties.getInstance().setPropertyValue(Property.ALWAYS_VALIDATE_RESULTS, validateAll);
        }

        assertEquals("a note is no result for a validator to release",
                statusService.getStatusID(AnalysisStatus.NotStarted),
                analysisService.getStatusId(analysisService.get("9603")));
        assertEquals("the note itself is kept", List.of("Sample label checked"),
                jdbc.queryForList("SELECT text FROM clinlims.note WHERE reference_id = 9603", String.class));
    }

    /**
     * A note alone on a test's empty part leaves the test where its other part's
     * result put it, whether or not every result is validated.
     */
    @Test
    public void save_ofANoteAloneOnAnEmptyPart_leavesTheTestWhereItsOtherPartsResultPutIt() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order, is_active,"
                + " lastupdated, is_primary) VALUES ('rerc-a', 1, 'A', 'Part A', 0, 'Y', NOW(), true),"
                + " ('rerc-b', 1, 'B', 'Part B', 1, 'Y', NOW(), false)");
        String validateAll = ConfigurationProperties.getInstance().getPropertyValue(Property.ALWAYS_VALIDATE_RESULTS);
        try {
            for (String setting : List.of("true", "false")) {
                ConfigurationProperties.getInstance().setPropertyValue(Property.ALWAYS_VALIDATE_RESULTS, setting);
                mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                        .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                        .andExpect(status().isOk());
                String afterPartA = analysisService.getStatusId(analysisService.get("1"));
                assertNotEquals(statusService.getStatusID(AnalysisStatus.NotStarted), afterPartA);

                mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                        .content(saveBodyWithExtras("1", "", "1", "", currentToken("1"),
                                "\"note\":\"Part B to follow\",\"noteVisibility\":\"I\","
                                        + "\"multiSelectResultValues\":\"{}\",\"testResultComponentId\":\"rerc-b\""))
                        .session(session)).andExpect(status().isOk());

                assertEquals("validate all results " + setting, afterPartA,
                        analysisService.getStatusId(analysisService.get("1")));
            }
        } finally {
            ConfigurationProperties.getInstance().setPropertyValue(Property.ALWAYS_VALIDATE_RESULTS, validateAll);
            jdbc.update("DELETE FROM clinlims.test_result_component WHERE id IN ('rerc-a', 'rerc-b')");
        }
    }

    @Test
    public void save_withCurrentToken_persistsValue_andNeverTouchesOtherAnalyses() throws Exception {
        String otherValueBefore = resultService.get("4").getValue();
        Timestamp otherLastupdatedBefore = analysisService.get("2").getLastupdated();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.analysisLastupdated").exists());

        assertEquals("the edited result is persisted", "90.0", resultService.get("3").getValue());
        // FR-O1 regression (Lab Unit overwrite incident): the save wrote ONLY
        // the analysis it names — a colleague's row is untouched.
        assertEquals("another analysis' result is untouched", otherValueBefore, resultService.get("4").getValue());
        assertEquals("another analysis' version is untouched", otherLastupdatedBefore,
                analysisService.get("2").getLastupdated());
    }

    /**
     * OGC-1179 #1/#4 — what a saved row is told about itself.
     *
     * <p>
     * The row stays on screen after saving, so it has to learn three things the
     * save decided: the id its result was persisted under, the status the analysis
     * moved to, and the value as persisted — in both the form it is reported in and
     * the form it is stored in. Without the status the Status column and the filter
     * counts above it go on describing the worklist as it was loaded; without the
     * stored value a second edit of the same row, with no reload between, edits
     * what the row held before.
     */
    @Test
    public void save_echoesStatusAndBothFormsOfTheValue() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultId").value("3"))
                .andExpect(jsonPath("$.rawResultValue").value("90.0")).andExpect(jsonPath("$.resultValue").exists())
                .andExpect(jsonPath("$.analysisStatusId").value(analysisService.getStatusId(analysisService.get("1"))))
                .andExpect(jsonPath("$.referredOut").value(false));
    }

    /**
     * A test with several parts shows each part with its own status, and a save can
     * move the test from one status to another, so the save reports every part's
     * status: the saved part awaits validation, the part without a value is not
     * started. A result bound to no part belongs to the primary.
     */
    @Test
    public void save_reportsEveryPartsStatus() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order, is_active,"
                + " lastupdated, is_primary) VALUES ('rerc-a', 1, 'A', 'Part A', 0, 'Y', NOW(), true),"
                + " ('rerc-b', 1, 'B', 'Part B', 1, 'Y', NOW(), false)");
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.componentStatusIds['rerc-a']")
                            .value(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance)))
                    .andExpect(jsonPath("$.componentStatusIds['rerc-b']")
                            .value(statusService.getStatusID(AnalysisStatus.NotStarted)));
        } finally {
            jdbc.update("DELETE FROM clinlims.test_result_component WHERE id IN ('rerc-a', 'rerc-b')");
        }
    }

    /** A test with one part has no part statuses to report. */
    @Test
    public void save_ofASinglePartTestReportsNoPartStatuses() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.componentStatusIds").doesNotExist());
    }

    /**
     * The stored value is echoed exactly, not as reported. A test that reports to
     * no decimal places renders 90.5 as "90" — a row that adopted that would save
     * it back over the stored value on its next edit.
     */
    @Test
    public void save_echoesTheStoredValueUnrounded() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.5", currentToken("1"))).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rawResultValue").value("90.5"));

        assertEquals("and the database holds it unrounded too", "90.5", resultService.get("3").getValue());
    }

    @Test
    public void save_withStaleToken_isRejected409_andWritesNothing() throws Exception {
        String staleToken = String.valueOf(analysisService.get("1").getLastupdated().getTime() - 60_000L);
        String valueBefore = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", staleToken)).session(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("error.results.staleSave"))
                .andExpect(jsonPath("$.modifiedBy").exists()).andExpect(jsonPath("$.analysisLastupdated").exists());

        // FR-O2: the stale editor loses — nothing was merged or overwritten.
        assertEquals(valueBefore, resultService.get("3").getValue());
    }

    private long entrySignature(String meaning, long recordId, long signerId, int minutesAgo) {
        return jdbc.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id, signer_name_printed,"
                + " signature_meaning, signed_at, record_type, record_id, session_signing_sequence, auth_method)"
                + " VALUES (nextval('clinlims.electronic_signature_seq'), ?, ?, ?, now() - make_interval(mins => ?),"
                + " 'RESULT', ?, 1, 'LOCAL') RETURNING id", Long.class, signerId, ENTRY_SIGNER, meaning, minutesAgo,
                recordId);
    }

    private String signedSaveBody(String value, String token, long signatureId) {
        return saveBody("1", "3", "1", value, token).replaceFirst("\\}$", ",\"signatureId\":" + signatureId + "}");
    }

    private void saveSigned(String value, String token, long signatureId, int expectedStatus) throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(signedSaveBody(value, token, signatureId)).session(session))
                .andExpect(status().is(expectedStatus));
    }

    private List<Integer> recordedBy(long signatureId) {
        return jdbc.queryForList(
                "SELECT analysis_id FROM clinlims.electronic_signature_result" + " WHERE electronic_signature_id = ?",
                Integer.class, signatureId);
    }

    private Long analystOfAnalysis1() {
        return electronicSignatureService.getResultEntrySignature(1L)
                .map(org.openelisglobal.esig.valueholder.ElectronicSignature::getId).orElse(null);
    }

    /**
     * OGC-1754: Results entry signs before it saves, so the save records the
     * signature it was given under, and that signature names the result's analyst.
     */
    @Test
    public void save_underItsEntrySignature_recordsItAsTheResultsAnalyst() throws Exception {
        long signature = entrySignature("AUTHORED", 1, 1, 0);

        saveSigned("90.0", currentToken("1"), signature, 200);

        assertEquals(List.of(1), recordedBy(signature));
        assertEquals(Long.valueOf(signature), analystOfAnalysis1());
    }

    /**
     * A correction signed and then refused as stale stored nothing, so the newer
     * signature is not the analyst: the one the last committed save recorded is.
     */
    @Test
    public void save_refusedAsStale_leavesTheLastSavedSignatureTheAnalyst() throws Exception {
        long saved = entrySignature("AUTHORED", 1, 1, 2);
        saveSigned("90.0", currentToken("1"), saved, 200);
        String staleToken = String.valueOf(analysisService.get("1").getLastupdated().getTime() - 60_000L);
        long refused = entrySignature("MODIFIED", 1, 1, 0);

        saveSigned("95.0", staleToken, refused, 409);

        assertTrue(recordedBy(refused).isEmpty());
        assertEquals(Long.valueOf(saved), analystOfAnalysis1());
    }

    @Test
    public void save_underASignatureGivenForAnotherEntryRecordsNothing() throws Exception {
        long anotherResults = entrySignature("AUTHORED", 2, 1, 0);
        long someoneElses = entrySignature("AUTHORED", 1, 2, 0);
        long notAnEntry = entrySignature("REVIEWED", 1, 1, 0);

        saveSigned("90.0", currentToken("1"), anotherResults, 200);
        saveSigned("91.0", currentToken("1"), someoneElses, 200);
        saveSigned("92.0", currentToken("1"), notAnEntry, 200);

        assertEquals("92.0", resultService.get("3").getValue());
        assertTrue(recordedBy(anotherResults).isEmpty());
        assertTrue(recordedBy(someoneElses).isEmpty());
        assertTrue(recordedBy(notAnEntry).isEmpty());
        assertNull(analystOfAnalysis1());
    }

    /**
     * A signature already recorded by one save records no other: a later save sent
     * under it goes through, and the signature still names one save.
     */
    @Test
    public void save_underASignatureAnEarlierSaveRecorded_savesAndRecordsItOnce() throws Exception {
        long signature = entrySignature("AUTHORED", 1, 1, 0);
        saveSigned("90.0", currentToken("1"), signature, 200);

        saveSigned("93.0", currentToken("1"), signature, 200);

        assertEquals("93.0", resultService.get("3").getValue());
        assertEquals(List.of(1), recordedBy(signature));
    }

    private static final String SIGNER_PASSWORD = "adminADMIN!";

    private boolean signerLoginAdded;

    private String esigEnabledBefore;

    /**
     * Signs analysis {@code analysisId} for user 1 (admin) in a real ceremony and
     * returns the grant its save presents: signatures on, admin certified, and
     * admin's login credentials in place.
     */
    private String signingGrantFor(long analysisId, SignatureMeaning meaning) {
        if (esigEnabledBefore == null) {
            esigEnabledBefore = String.valueOf(
                    ConfigurationProperties.getInstance().getPropertyValue(Property.ELECTRONIC_SIGNATURE_ENABLED));
        }
        ConfigurationProperties.getInstance().setPropertyValue(Property.ELECTRONIC_SIGNATURE_ENABLED, "true");
        signerLoginAdded |= jdbc
                .update("INSERT INTO clinlims.login_user (id, login_name, password, password_expired_dt,"
                        + " account_locked, account_disabled, is_admin, user_time_out, last_updated) VALUES (1, 'admin',"
                        + " '$2a$10$uhFDEbHodC1Fv/nFQ3pCe.AbPxJqThyanWtC117EvdFrwEAQry0Wa', '2030-04-09', 'N', 'N', 'Y',"
                        + " '220', NOW()) ON CONFLICT (id) DO NOTHING") > 0;
        if (!electronicSignatureService.isUserCertified("admin")) {
            electronicSignatureService.certifyUser("admin", SIGNER_PASSWORD, "I certify.", null, null);
        }
        return electronicSignatureService.grantResultSignatures("admin", SIGNER_PASSWORD,
                List.of(new ResultSignature(analysisId, meaning)), "10.17.66.1", "Grant Test Browser").get(0)
                .signingGrant();
    }

    @After
    public void restoreSigning() {
        if (esigEnabledBefore == null) {
            return;
        }
        setGrantLifetime(org.openelisglobal.esig.service.ElectronicSignatureService.SIGNING_GRANT_LIFETIME);
        electronicSignatureService.clearSigningSession("admin");
        electronicSignatureService.revokeCertification("admin");
        if (signerLoginAdded) {
            jdbc.update("DELETE FROM clinlims.login_user WHERE id = 1");
        }
        ConfigurationProperties.getInstance().setPropertyValue(Property.ELECTRONIC_SIGNATURE_ENABLED,
                esigEnabledBefore);
        esigEnabledBefore = null;
        signerLoginAdded = false;
    }

    private void setGrantLifetime(java.time.Duration lifetime) {
        Object service = AopTestUtils.getTargetObject(electronicSignatureService);
        ReflectionTestUtils.setField(service, "signingGrantLifetime", lifetime);
    }

    private String grantedSaveBody(String value, String token, String signingGrant) {
        return saveBody("1", "3", "1", value, token).replaceFirst("\\}$",
                ",\"signingGrant\":\"" + signingGrant + "\"}");
    }

    private void saveGranted(String value, String token, String signingGrant, MockHttpSession as, int expectedStatus)
            throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(grantedSaveBody(value, token, signingGrant)).session(as))
                .andExpect(status().is(expectedStatus));
    }

    private List<Long> resultSignatures() {
        return jdbc.queryForList("SELECT id FROM clinlims.electronic_signature WHERE record_type = 'RESULT'"
                + " AND record_id = 1 ORDER BY id", Long.class);
    }

    /**
     * OGC-1766: a ceremony only grants; the save records the signature, dated when
     * the ceremony ran, and links it to the result it saved.
     */
    @Test
    public void save_underItsSigningGrant_recordsTheSignatureWithTheSave() throws Exception {
        String grant = signingGrantFor(1, SignatureMeaning.MODIFIED);
        java.time.Instant signedBefore = java.time.Instant.now();
        assertTrue("a ceremony records no signature by itself", resultSignatures().isEmpty());

        saveGranted("90.0", currentToken("1"), grant, session, 200);

        assertEquals("90.0", resultService.get("3").getValue());
        List<Long> signatures = resultSignatures();
        assertEquals(1, signatures.size());
        assertEquals(List.of(1), recordedBy(signatures.get(0)));
        assertEquals(signatures.get(0), analystOfAnalysis1());
        org.openelisglobal.esig.valueholder.ElectronicSignature signature = electronicSignatureService
                .get(signatures.get(0));
        assertEquals(SignatureMeaning.MODIFIED, signature.getSignatureMeaning());
        assertEquals(Long.valueOf(1), signature.getSignerId());
        assertEquals("10.17.66.1", signature.getClientIp());
        assertFalse("dated when the ceremony ran, before the save",
                signature.getSignedAt().toInstant().isAfter(signedBefore));
    }

    /**
     * A grant is used once: a second save under it is refused and saves nothing.
     */
    @Test
    public void save_underAGrantAlreadyUsed_isRefusedAndSavesNothing() throws Exception {
        String grant = signingGrantFor(1, SignatureMeaning.MODIFIED);
        saveGranted("90.0", currentToken("1"), grant, session, 200);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(grantedSaveBody("94.0", currentToken("1"), grant)).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("esig.grant.unusable")));

        assertEquals("90.0", resultService.get("3").getValue());
        assertEquals(1, resultSignatures().size());
    }

    @Test
    public void save_underAGrantForAnotherAnalysisOrUser_isRefusedAndSignsNothing() throws Exception {
        String anotherAnalysis = signingGrantFor(2, SignatureMeaning.MODIFIED);
        String admins = signingGrantFor(1, SignatureMeaning.MODIFIED);
        String valueBefore = resultService.get("3").getValue();

        saveGranted("90.0", currentToken("1"), anotherAnalysis, session, 422);
        saveGranted("91.0", currentToken("1"), admins, sessionOfUser(2), 422);

        assertEquals(valueBefore, resultService.get("3").getValue());
        assertTrue(resultSignatures().isEmpty());
        assertTrue(jdbc.queryForList("SELECT id FROM clinlims.electronic_signature", Long.class).isEmpty());
    }

    @Test
    public void save_underAnExpiredGrant_isRefusedAndSignsNothing() throws Exception {
        String grant = signingGrantFor(1, SignatureMeaning.MODIFIED);
        String valueBefore = resultService.get("3").getValue();
        setGrantLifetime(java.time.Duration.ofSeconds(-1));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(grantedSaveBody("90.0", currentToken("1"), grant)).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("esig.grant.unusable")));

        assertEquals(valueBefore, resultService.get("3").getValue());
        assertTrue(resultSignatures().isEmpty());
    }

    /**
     * A save refused as stale stores nothing and signs nothing; the grant, not
     * taken by a refused save, still signs the save that goes through.
     */
    @Test
    public void save_refusedAsStaleUnderAGrant_signsNothing() throws Exception {
        String grant = signingGrantFor(1, SignatureMeaning.MODIFIED);
        String staleToken = String.valueOf(analysisService.get("1").getLastupdated().getTime() - 60_000L);

        saveGranted("95.0", staleToken, grant, session, 409);

        assertTrue(resultSignatures().isEmpty());

        saveGranted("96.0", currentToken("1"), grant, session, 200);

        assertEquals(1, resultSignatures().size());
    }

    /**
     * The signature is part of the save's transaction: a save that fails after its
     * signature was written rolls the signature back with the result, and gives its
     * place in the signing session back.
     */
    @Test
    public void save_rolledBackUnderAGrant_leavesNoSignature() throws Exception {
        String grant = signingGrantFor(1, SignatureMeaning.MODIFIED);
        String valueBefore = resultService.get("3").getValue();
        jdbc.execute("CREATE OR REPLACE FUNCTION clinlims.refuse_ogc1766_link() RETURNS trigger AS"
                + " $$ BEGIN RAISE EXCEPTION 'refused for the test'; END $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER refuse_ogc1766_link BEFORE INSERT ON clinlims.electronic_signature_result"
                + " FOR EACH ROW EXECUTE FUNCTION clinlims.refuse_ogc1766_link()");
        try {
            try {
                mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                        .content(grantedSaveBody("97.0", currentToken("1"), grant)).session(session))
                        .andExpect(status().is5xxServerError());
            } catch (jakarta.servlet.ServletException unhandled) {
                assertTrue(String.valueOf(unhandled.getMessage()), unhandled.getMessage() != null);
            }
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS refuse_ogc1766_link ON clinlims.electronic_signature_result");
            jdbc.execute("DROP FUNCTION IF EXISTS clinlims.refuse_ogc1766_link()");
        }

        assertEquals(valueBefore, resultService.get("3").getValue());
        assertTrue(resultSignatures().isEmpty());
        assertEquals(0, electronicSignatureService.getSessionSigningCount("admin"));
    }

    private MockHttpSession sessionOfUser(int systemUserId) {
        MockHttpSession other = buildAuthenticatedSession("jdoe");
        ((UserSessionData) other.getAttribute(IActionConstants.USER_SESSION_DATA)).setSytemUserId(systemUserId);
        return other;
    }

    /**
     * OGC-1200 FR-D3: a test whose analyzer value is waiting in an open run is
     * resulted from that run; entering a value around it is refused and names the
     * run. Once the run is complete, entry is the bench's again.
     */
    @Test
    public void save_ofAPendingTestWhoseValueWaitsInAnOpenRun_isRefused409_namingTheRun() throws Exception {
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, analyzer_id, row_count, opened_at,"
                + " last_activity_at) VALUES (?, 'ANALYZER', 'OPEN', 9201, 1, NOW(), NOW())", run);
        jdbc.update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number, test_name, result,"
                + " iscontrol, test_id, run_id, raw_sub_identity, last_updated) VALUES (nextval('analyzer_results_seq'),"
                + " 9201, '12345', 'Waiting', '91', false, 1, ?, '', NOW())", run);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.waitingRun.label").value("RUN-" + run))
                .andExpect(jsonPath("$.error").exists());
        assertEquals("nothing was entered around the run", null, resultService.get("3").getValue());

        jdbc.update("UPDATE clinlims.result_run SET state = 'COMPLETE' WHERE id = ?", run);
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals("90.0", resultService.get("3").getValue());
    }

    /**
     * OGC-1200 slice 4 (FR-C4, FR-D4): a result stored from a run that now holds
     * its test is not edited. The refusal names the run as held, so the page shows
     * the row held with the reason instead of reporting someone else's edit.
     */
    @Test
    public void save_ofAResultWhoseRunHoldsItsTest_isRefused409_namingTheRunAsHeld() throws Exception {
        String stored = resultService.get("3").getValue();
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, analyzer_id, row_count, opened_at,"
                + " last_activity_at) VALUES (?, 'ANALYZER', 'HELD', 9201, 1, NOW(), NOW())", run);
        jdbc.update("UPDATE clinlims.result SET run_id = ? WHERE id = 3", run);
        jdbc.update("INSERT INTO clinlims.qc_result (id, test_id, source, result_value, run_date_time, result_status,"
                + " sys_user_id, run_id, run_verdict, verdict_source) VALUES (?, 1, 'ASTM', 1, NOW(), 'PENDING', 1,"
                + " ?, 'FAIL', 'COMPUTED')", java.util.UUID.randomUUID().toString(), run);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.waitingRun.label").value("RUN-" + run))
                .andExpect(jsonPath("$.waitingRun.held").value(true)).andExpect(jsonPath("$.error").exists());
        assertEquals("the held result is unchanged", stored, resultService.get("3").getValue());
    }

    /**
     * OGC-1200 FR-C5: once a held test is decided Retest, its stored result is open
     * to a new value. The value typed in no longer comes from the run, so the run
     * no longer keeps it from release; the run's own value never was released.
     */
    @Test
    public void save_ofAResultWhoseRunTestWasDecidedRetest_takesTheNewValue_andLeavesTheRun() throws Exception {
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, analyzer_id, row_count, opened_at,"
                + " last_activity_at) VALUES (?, 'ANALYZER', 'COMPLETE', 9201, 1, NOW(), NOW())", run);
        jdbc.update("UPDATE clinlims.result SET run_id = ?, analyzer_reported_value = '88' WHERE id = 3", run);
        jdbc.update("INSERT INTO clinlims.qc_result (id, test_id, source, result_value, run_date_time, result_status,"
                + " sys_user_id, run_id, run_verdict, verdict_source) VALUES (?, 1, 'ASTM', 1, NOW(), 'PENDING', 1,"
                + " ?, 'FAIL', 'COMPUTED')", java.util.UUID.randomUUID().toString(), run);
        jdbc.update("INSERT INTO clinlims.result_run_test_disposition (id, run_id, test_id, action, sys_user_id,"
                + " decided_at) VALUES (nextval('clinlims.result_run_test_disposition_seq'), ?, 1, 'RETEST', 1,"
                + " NOW())", run);
        assertEquals("the run's own value is kept from release", Set.of("1"),
                runQcService.heldAnalysisIds(List.of("1")));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());

        Map<String, Object> result = jdbc
                .queryForMap("SELECT value, run_id, analyzer_reported_value FROM clinlims.result WHERE id = 3");
        assertEquals("90.0", result.get("value"));
        assertNull("the new value is not the run's", result.get("run_id"));
        assertNull(result.get("analyzer_reported_value"));
        assertTrue("the run no longer keeps the new value from release",
                runQcService.heldAnalysisIds(List.of("1")).isEmpty());
    }

    /**
     * OGC-1200 slice 3 (FR-E10, FR-E10a, FR-E13): a value waiting in a run is
     * accepted through the Results Entry save. The technician's value is saved, the
     * run and the analyzer's own reading are kept on the result, and the staged
     * value leaves the run, which completes once nothing is left.
     */
    @Test
    public void accept_ofTheRunsOwnRow_savesTheEnteredValue_keepsTheAnalyzerValue_andLeavesStaging() throws Exception {
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        String staged = stage(run, "12345", "91");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("92.0", currentToken("1"), staged, "")).session(session))
                .andExpect(status().isOk());

        Map<String, Object> result = jdbc
                .queryForMap("SELECT value, run_id, analyzer_reported_value FROM clinlims.result WHERE id = 3");
        assertEquals("the value the technician accepted", "92.0", result.get("value"));
        assertEquals(run, ((Number) result.get("run_id")).longValue());
        assertEquals("the analyzer's reading is kept beside it", "91", result.get("analyzer_reported_value"));
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analyzer_results WHERE id = ?::numeric", Integer.class, staged));
        assertEquals("COMPLETE",
                jdbc.queryForObject("SELECT state FROM clinlims.result_run WHERE id = ?", String.class, run));
    }

    @Test
    public void accept_ofARowThatNamesAnotherOrder_isRefused409_andWritesNothing() throws Exception {
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        stage(run, "12345", "91");
        String otherOrder = stage(run, "13333", "88");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("88", currentToken("1"), otherOrder, "")).session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(
                        "This value is no longer waiting in an open run for this test. Reload the run to see what is"
                                + " left to accept."));

        assertEquals(null, resultService.get("3").getValue());
        assertEquals(Integer.valueOf(2), jdbc
                .queryForObject("SELECT count(*) FROM clinlims.analyzer_results WHERE run_id = ?", Integer.class, run));
    }

    /**
     * FR-E7: a critical value accepted from a run owes the acknowledgement Results
     * Entry asks for, is recorded as an analyzer review, and raises the critical
     * alert.
     */
    @Test
    public void accept_ofACriticalValue_owesTheAcknowledgement_andRecordsItAsAnAnalyzerReview() throws Exception {
        seedNumericResultLimit();
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        String staged = stage(run, "12345", "500");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("500", currentToken("1"), staged, "")).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analyzer_results WHERE id = ?::numeric", Integer.class, staged));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("500", currentToken("1"), staged, ",\"criticalAcknowledged\":true"))
                .session(session)).andExpect(status().isOk());

        assertEquals("ANALYZER_REVIEW", jdbc.queryForObject(
                "SELECT source FROM clinlims.result_entry_acknowledgement WHERE analysis_id = 1", String.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT'", Integer.class));
    }

    /**
     * FR-E9: an accept made from a stale page loses like any Results Entry save.
     */
    @Test
    public void accept_fromAStalePage_isRejected409_andTheValueStaysInTheRun() throws Exception {
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        String staged = stage(run, "12345", "91");
        String staleToken = String.valueOf(analysisService.get("1").getLastupdated().getTime() - 60_000L);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("91", staleToken, staged, "")).session(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("error.results.staleSave"));

        assertEquals(null, resultService.get("3").getValue());
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analyzer_results WHERE id = ?::numeric", Integer.class, staged));
    }

    /**
     * The import stages a test's main value without a component; the worklist shows
     * it on the primary component's row, and it is accepted from there.
     */
    @Test
    public void accept_ofAMainValueStagedWithoutAComponent_isAcceptedFromThePrimaryRow() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order, is_active,"
                + " lastupdated, is_primary) VALUES ('rrun-main', 1, 'VL', 'Viral load', 0, 'Y', NOW(), true),"
                + " ('rrun-call', 1, 'CALL', 'Call', 1, 'Y', NOW(), false)");
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        String staged = stage(run, "12345", "1009.64");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(
                        runAcceptBody("1009.64", currentToken("1"), staged, ",\"testResultComponentId\":\"rrun-main\""))
                .session(session)).andExpect(status().isOk());

        assertEquals("1009.64", resultService.get("3").getValue());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.analyzer_results WHERE id = ?::numeric", Integer.class, staged));
    }

    /**
     * A part still waiting in a run is resulted from the run even once another part
     * of the same test has a value: typing over it would leave the run's value
     * behind with nothing left to accept it into.
     */
    @Test
    public void save_ofAPartWhoseValueWaitsInARun_isRefused_onceAnotherPartIsResulted() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order, is_active,"
                + " lastupdated, is_primary) VALUES ('rrun-ct', 1, 'CT', 'Ct', 0, 'Y', NOW(), true),"
                + " ('rrun-delta', 1, 'DCT', 'Delta Ct', 1, 'Y', NOW(), false)");
        long run = openRun();
        jdbc.update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number, test_name, result,"
                + " iscontrol, test_id, component_id, run_id, raw_sub_identity, last_updated) VALUES"
                + " (nextval('analyzer_results_seq'), 9201, '12345', 'Waiting', '3.1', false, 1, 'rrun-delta', ?,"
                + " '', NOW())", run);
        Integer resultsBefore = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "", "1", "200", currentToken("1"),
                        "\"note\":\"\",\"testResultComponentId\":\"rrun-delta\""))
                .session(session)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.waitingRun.label").value("RUN-" + run));

        assertEquals(resultsBefore,
                jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1", Integer.class));
    }

    /**
     * Two saves of the same row at once: the one that loses answers as a stale
     * save, whichever layer noticed the conflict, instead of a bare server error.
     */
    @Test
    public void aSaveThatLostToAnotherSave_isAStaleSave() {
        assertTrue(ResultEntryRestController.isConcurrentWrite(
                new org.springframework.orm.ObjectOptimisticLockingFailureException(Analysis.class, "1")));
        assertTrue(ResultEntryRestController.isConcurrentWrite(new LIMSRuntimeException("save failed",
                new jakarta.persistence.OptimisticLockException(new org.hibernate.StaleStateException("row count")))));
        assertTrue(ResultEntryRestController.isConcurrentWrite(
                new LIMSRuntimeException("save failed", new org.hibernate.StaleObjectStateException("Analysis", "1"))));
        assertFalse(ResultEntryRestController.isConcurrentWrite(new LIMSRuntimeException("save failed")));
    }

    private long openRun() {
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, analyzer_id, row_count, opened_at,"
                + " last_activity_at) VALUES (?, 'ANALYZER', 'OPEN', 9201, 1, NOW(), NOW())", run);
        return run;
    }

    private String stage(long run, String accessionNumber, String value) {
        return jdbc.queryForObject("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number,"
                + " test_name, result, iscontrol, test_id, run_id, raw_sub_identity, last_updated) VALUES"
                + " (nextval('analyzer_results_seq'), 9201, ?, 'Waiting', ?, false, 1, ?, '', NOW()) RETURNING id::text",
                String.class, accessionNumber, value, run);
    }

    private String runAcceptBody(String value, String token, String runRowId, String extraItemFields) {
        String body = saveBodyWithExtras("1", "3", "1", value, token, "\"note\":\"\"" + extraItemFields);
        return body.substring(0, body.length() - 1) + ",\"runRowId\":\"" + runRowId + "\"}";
    }

    @Test
    public void save_whosePayloadNamesAnotherAnalysis_isRejected400() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("2", "4", "2", "15.0", null)).session(session)).andExpect(status().isBadRequest());
    }

    /**
     * The referral date is free text read in the lab's date format, and a day and
     * month typed the other way round was read leniently: 15/10/2026 on a
     * month-first site became 10 March 2027, and the referral showed -145 days
     * outstanding.
     */
    @Test
    public void save_ofAReferralWhoseDateIsNotADateInTheLabsFormat_isRefused400() throws Exception {
        String swapped = DateUtil.getDateFormat().startsWith("MM") ? "15/10/2026" : "10/15/2026";

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "15.0", currentToken("1"), referral(swapped)))
                .session(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("errors.date", new String[] { swapped })));

        assertEquals(0, (int) jdbc.queryForObject("SELECT count(*) FROM clinlims.referral WHERE analysis_id = 1",
                Integer.class));
    }

    @Test
    public void save_ofAReferralSentTomorrow_isRefused400() throws Exception {
        String tomorrow = DateUtil.formatDateAsText(new java.util.Date(System.currentTimeMillis() + 86_400_000L));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "15.0", currentToken("1"), referral(tomorrow)))
                .session(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("error.date.inFuture")));
    }

    @Test
    public void save_ofAReferenceLabReportDateNotInTheLabsFormat_isRefused400() throws Exception {
        String swapped = DateUtil.getDateFormat().startsWith("MM") ? "18/09/2026" : "09/18/2026";
        String valueBefore = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "15.0", currentToken("1"),
                        "\"note\":\"\",\"referralItem\":{\"referredReportDate\":\"" + swapped + "\"}"))
                .session(session)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("errors.date", new String[] { swapped })));

        assertEquals("nothing was written", valueBefore, resultService.get("3").getValue());
    }

    /**
     * A change counts as a correction only when a patient report showed the
     * released result: a report printed before the release masked it.
     */
    @Test
    public void save_marksACorrectionOnlyWhenAReportShowedTheReleasedResult() throws Exception {
        patientReportFor("1", "2025-07-07 12:00:00");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "16.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals("reported before the 13:00 release", 0, correctedNotes("1"));

        patientReportFor("1", "2025-07-07 14:00:00");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "17.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals("reported after the release", 1, correctedNotes("1"));
    }

    private void patientReportFor(String sampleId, String at) {
        Object tracking = org.springframework.test.util.AopTestUtils
                .getTargetObject(org.openelisglobal.spring.util.SpringContext
                        .getBean(org.openelisglobal.common.services.IReportTrackingService.class));
        String typeId = (String) org.springframework.test.util.ReflectionTestUtils.getField(tracking,
                "PATIENT_DOCUMENT_TYPE_ID");
        jdbc.update(
                "INSERT INTO clinlims.document_type (id, name, description, lastupdated)"
                        + " SELECT ?, 'patientReport', 'Patient report', now() WHERE NOT EXISTS"
                        + " (SELECT 1 FROM clinlims.document_type WHERE id = ?)",
                Integer.valueOf(typeId), Integer.valueOf(typeId));
        jdbc.update(
                "INSERT INTO clinlims.document_track (id, table_id, row_id, document_type_id, report_generation_time,"
                        + " name) VALUES (nextval('clinlims.document_track_seq'), ?, ?, ?, ?, 'patientCILNSP_vreduit')",
                Integer.valueOf(ensureReferenceTable("SAMPLE")), Integer.valueOf(sampleId), Integer.valueOf(typeId),
                Timestamp.valueOf(at));
    }

    private int correctedNotes(String analysisId) {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.note WHERE reference_id = ? AND text = ?",
                Integer.class, Integer.valueOf(analysisId), MessageUtil.getMessage("note.corrected.result"));
    }

    private static String referral(String sentDate) {
        return "\"note\":\"\",\"refer\":true,\"referralItem\":{\"referredInstituteId\":\"1\","
                + "\"referralReasonId\":\"1\",\"referredSendDate\":\"" + sentDate + "\"}";
    }

    /**
     * OGC-1408 — a refused value is reported with the accession it belongs to and
     * the value itself. The message keys carry {0} placeholders that were never
     * filled, so the bench read "Errors for accession number {0} :; {0} is not a
     * number."
     */
    @Test
    public void save_ofTextInANumericResult_isRefused400_namingTheAccessionAndTheValue() throws Exception {
        String valueBefore = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "abc", currentToken("1"))).session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Errors for accession number 12345 : abc is not a number."));

        assertEquals("nothing was written", valueBefore, resultService.get("3").getValue());
    }

    @Test
    public void presence_isVisibleToOtherSessions_andNeverToOwn() throws Exception {
        MockHttpSession sessionA = buildAuthenticatedSession("admin");
        MockHttpSession sessionB = buildAuthenticatedSession("jdoe");

        // A opens analysis 1 in Edit
        mockMvc.perform(post("/rest/results-entry/presence").contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":\"1\",\"visibleAnalysisIds\":[\"1\",\"2\"]}").session(sessionA))
                .andExpect(status().isOk());

        // B sees A's claim on analysis 1 (FR-O3 advisory indicator)
        mockMvc.perform(post("/rest/results-entry/presence").contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":null,\"visibleAnalysisIds\":[\"1\",\"2\"]}").session(sessionB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.1").exists());

        // A never sees their own claim
        mockMvc.perform(post("/rest/results-entry/presence").contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":\"1\",\"visibleAnalysisIds\":[\"1\",\"2\"]}").session(sessionA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.1").doesNotExist());
    }

    /**
     * OGC-1021 (R2, FR-B1/B2) — the instrument instance round-trips; a payload that
     * omits the field (legacy pages) never clears a stored analyzer; an explicit
     * blank clears it.
     */
    @Test
    public void save_persistsAnalyzer_absentFieldNeverClears_blankClears() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON).content(
                saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"\",\"analyzerId\":\"9201\""))
                .session(session)).andExpect(status().isOk());
        assertEquals("9201", analysisService.get("1").getAnalyzerId());

        // legacy save: no analyzerId field at all — must not clear
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "91.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals("an absent analyzerId never clears the stored instrument", "9201",
                analysisService.get("1").getAnalyzerId());

        // explicit blank: the tech chose "no instrument"
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON).content(
                saveBodyWithExtras("1", "3", "1", "92.0", currentToken("1"), "\"note\":\"\",\"analyzerId\":\"\""))
                .session(session)).andExpect(status().isOk());
        assertEquals(null, analysisService.get("1").getAnalyzerId());
    }

    /**
     * OGC-1021 (R2, FR-J1/J2) — a send-with-result note persists as EXTERNAL with
     * the Modification context recorded in the subject.
     */
    @Test
    public void save_externalModificationNote_persistsBothAxes() throws Exception {
        mockMvc.perform(
                post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                        .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                                "\"note\":\"Corrected after re-run\",\"noteVisibility\":\"E\","
                                        + "\"noteContext\":\"MODIFICATION\""))
                        .session(session))
                .andExpect(status().isOk());

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.note WHERE reference_id = 1 AND note_type = 'E'"
                        + " AND subject = 'Result Note (Modification)' AND text = 'Corrected after re-run'",
                Integer.class);
        assertEquals(Integer.valueOf(1), count);
    }

    /**
     * OGC-1021 (R2, FR-J1) — a note with no visibility/context sent (legacy pages)
     * keeps the legacy behavior byte-for-byte: INTERNAL, subject "Result Note".
     */
    @Test
    public void save_plainNote_keepsLegacyInternalDefault() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"routine comment\""))
                .session(session)).andExpect(status().isOk());

        Integer count = jdbc
                .queryForObject("SELECT count(*) FROM clinlims.note WHERE reference_id = 1 AND note_type = 'I'"
                        + " AND subject = 'Result Note' AND text = 'routine comment'", Integer.class);
        assertEquals(Integer.valueOf(1), count);
    }

    /**
     * OGC-1021 (R2, FR-D5) — a dilution save preserves the factor and measured
     * value as an internal provenance note alongside the reported value.
     */
    @Test
    public void save_withDilution_writesProvenanceNote() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "500", currentToken("1"),
                        "\"note\":\"\",\"dilutionFactor\":\"10\",\"measuredValue\":\"50\""))
                .session(session)).andExpect(status().isOk());

        assertEquals("500", resultService.get("3").getValue());
        Integer count = jdbc
                .queryForObject(
                        "SELECT count(*) FROM clinlims.note WHERE reference_id = 1 AND note_type = 'I'"
                                + " AND text LIKE 'Dilution factor 10%measured value 50%reported value 500%'",
                        Integer.class);
        assertEquals(Integer.valueOf(1), count);
    }

    /**
     * OGC-1021 (R2, FR-J1) — the worklist load surfaces saved notes as structured
     * items. Runs without a wrapping transaction (NOT_SUPPORTED), so the note's
     * lazy systemUser proxy is detached by load time — regression for the
     * LazyInitializationException that 500'd the whole worklist once any listed
     * analysis carried a note.
     */
    @Test
    public void worklistLoad_withSavedNote_returnsStructuredNotes_insteadOf500() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"panel note\""))
                .session(session)).andExpect(status().isOk());

        // put the order/analysis into statuses the unfinished-worklist query includes
        jdbc.update("UPDATE clinlims.sample SET status_id = 9109 WHERE id = 1");
        jdbc.update("UPDATE clinlims.analysis SET status_id = 9103 WHERE id = 1");

        // AppTestConfig's DisplayListService is a Mockito mock, and the lab-unit
        // role filter resolves the user's permitted sections against its
        // TEST_SECTION_ACTIVE list — stub it with the fixture's sections
        DisplayListService displayList = webApplicationContext.getBean(DisplayListService.class);
        when(displayList.getList(DisplayListService.ListType.TEST_SECTION_ACTIVE))
                .thenReturn(List.of(new IdValuePair("1", "TB"), new IdValuePair("2", "TestSection2")));
        try {
            mockMvc.perform(get("/rest/LogbookResults").param("labNumber", "12345").param("doRange", "false")
                    .param("finished", "false").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].text").value("panel note"))
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].noteType").value("I"))
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].subject").value("Result Note"))
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].author").value("John Doe"));
        } finally {
            reset(displayList);
        }
    }

    /**
     * OGC-1022 (R3): numeric limits for test 1 — normal 70-100, critical <50 /
     * >400.
     */
    private void seedNumericResultLimit() {
        jdbc.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                + " low_normal, high_normal, low_valid, high_valid, low_reporting_range, high_reporting_range,"
                + " low_critical, high_critical, always_validate, lastupdated) VALUES (9401, 1, 4, 0, 'Infinity',"
                + " 70, 100, '-Infinity', 'Infinity', '-Infinity', 'Infinity', 50, 400, false, NOW())"
                + " ON CONFLICT (id) DO NOTHING");
    }

    private String acknowledgedSaveBody(String value) {
        return saveBodyWithExtras("1", "3", "1", value, currentToken("1"),
                "\"note\":\"\",\"criticalAcknowledged\":true");
    }

    /**
     * OGC-1417: the same reference range with an authored valid range of 0 to 1000
     * and no critical bounds, so a value outside the valid range is only that.
     */
    private void seedNumericResultLimitWithValidRangeOnly() {
        jdbc.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                + " low_normal, high_normal, low_valid, high_valid, low_reporting_range, high_reporting_range,"
                + " low_critical, high_critical, always_validate, lastupdated) VALUES (9401, 1, 4, 0, 'Infinity',"
                + " 70, 100, 0, 1000, '-Infinity', 'Infinity', '-Infinity', 'Infinity', false, NOW())"
                + " ON CONFLICT (id) DO NOTHING");
    }

    /** OGC-1417: the same limit with an authored valid range of 0 to 1000. */
    private void seedNumericResultLimitWithValidRange() {
        jdbc.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                + " low_normal, high_normal, low_valid, high_valid, low_reporting_range, high_reporting_range,"
                + " low_critical, high_critical, always_validate, lastupdated) VALUES (9401, 1, 4, 0, 'Infinity',"
                + " 70, 100, 0, 1000, '-Infinity', 'Infinity', 50, 400, false, NOW())"
                + " ON CONFLICT (id) DO NOTHING");
    }

    private Integer acknowledgementCount() {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.result_entry_acknowledgement WHERE analysis_id = 1",
                Integer.class);
    }

    private org.springframework.test.web.servlet.ResultActions loadWorklistFor12345() throws Exception {
        jdbc.update("UPDATE clinlims.sample SET status_id = 9109 WHERE id = 1");
        jdbc.update("UPDATE clinlims.analysis SET status_id = 9103 WHERE id = 1");
        DisplayListService displayList = webApplicationContext.getBean(DisplayListService.class);
        when(displayList.getList(DisplayListService.ListType.TEST_SECTION_ACTIVE))
                .thenReturn(List.of(new IdValuePair("1", "TB"), new IdValuePair("2", "TestSection2")));
        return mockMvc.perform(get("/rest/LogbookResults").param("labNumber", "12345").param("doRange", "false")
                .param("finished", "false").session(session));
    }

    /**
     * OGC-1022 (R3, FR-L1 + FR-A4) — a save outside the authored critical bounds
     * flags the row CRITICAL on load and posts a CRITICAL_RESULT alert for the
     * analysis; a repeat critical save dedupes into the same alert.
     */
    @Test
    public void save_criticalValue_flagsRow_andPostsAlert() throws Exception {
        seedNumericResultLimit();
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("500")).session(session)).andExpect(status().isOk());

        Integer alerts = jdbc.queryForObject("SELECT count(*) FROM clinlims.alert WHERE alert_type ="
                + " 'CRITICAL_RESULT' AND alert_entity_type = 'ANALYSIS' AND alert_entity_id = 1"
                + " AND status = 'OPEN'", Integer.class);
        assertEquals(Integer.valueOf(1), alerts);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("450")).session(session)).andExpect(status().isOk());
        Integer deduped = jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.alert WHERE alert_type ="
                        + " 'CRITICAL_RESULT' AND alert_entity_type = 'ANALYSIS' AND alert_entity_id = 1",
                Integer.class);
        assertEquals("a repeat critical save must not open a second alert", Integer.valueOf(1), deduped);

        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[0].resultFlag").value("CRITICAL"))
                    .andExpect(jsonPath("$.testResult[0].criticalRange").value("< 50.0 or > 400.0"));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
        }
    }

    @Test
    public void save_normalValue_flagsNormal_andPostsNoAlert() throws Exception {
        seedNumericResultLimit();
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());

        Integer alerts = jdbc.queryForObject("SELECT count(*) FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT'",
                Integer.class);
        assertEquals(Integer.valueOf(0), alerts);

        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[0].resultFlag").value("NORMAL"));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
        }
    }

    /**
     * OGC-1574 — whole-number reporting cannot hide a clinical threshold crossing.
     * 49.6 is below 50 and requires acknowledgement even when displayed as 50.
     */
    @Test
    public void save_criticalValueHiddenByReporting_requiresAcknowledgementAndPreservesValue() throws Exception {
        seedNumericResultLimit();
        jdbc.update("UPDATE clinlims.test_result SET reporting_decimal_places = '0' WHERE test_id = 1");
        String storedBefore = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "49.6", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ACKNOWLEDGEMENT_REQUIRED"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].value").value("49.6"));

        assertEquals(storedBefore, resultService.get("3").getValue());
        assertEquals(Integer.valueOf(0), acknowledgementCount());

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("49.6")).session(session)).andExpect(status().isOk());
        assertEquals("49.6", resultService.get("3").getValue());
        assertEquals(Integer.valueOf(1), acknowledgementCount());
        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[0].resultFlag").value("CRITICAL"));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
        }
    }

    /**
     * OGC-1417 — a critical value is refused until the person entering it has
     * acknowledged it: nothing is written, and the refusal names what is owed and
     * the custom message Result Configuration carries.
     */
    @Test
    public void save_criticalValue_withoutAcknowledgement_isRefused422_andWritesNothing() throws Exception {
        seedNumericResultLimit();
        ConfigurationProperties.getInstance().setPropertyValue(Property.customCriticalMessage,
                "Call the clinician now and record who you told");
        String storedBefore = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "500", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ACKNOWLEDGEMENT_REQUIRED"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].value").value("500"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].analysisId").value("1"))
                .andExpect(jsonPath("$.customCriticalMessage").value("Call the clinician now and record who you told"));

        assertEquals(storedBefore, resultService.get("3").getValue());
        assertEquals(Integer.valueOf(0), acknowledgementCount());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT'", Integer.class));
    }

    /**
     * OGC-1417 — an acknowledged critical save stores the acknowledgement with the
     * user, the time and the message shown, and the result history shows it; the
     * value already stored owes nothing when the row is saved again.
     */
    @Test
    public void save_criticalValue_acknowledged_recordsWhoAndWhat_andShowsInHistory() throws Exception {
        seedNumericResultLimit();
        ConfigurationProperties.getInstance().setPropertyValue(Property.customCriticalMessage,
                "Call the clinician now and record who you told");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("500")).session(session)).andExpect(status().isOk());

        assertEquals(Integer.valueOf(1), acknowledgementCount());
        Map<String, Object> row = jdbc
                .queryForMap("SELECT kind, result_value, message, source, acknowledged_by, result_id, acknowledged_at"
                        + " FROM clinlims.result_entry_acknowledgement WHERE analysis_id = 1");
        assertEquals("CRITICAL_ACKNOWLEDGED", row.get("kind"));
        assertEquals("500", row.get("result_value"));
        assertEquals("Call the clinician now and record who you told", row.get("message"));
        assertEquals("RESULTS_ENTRY", row.get("source"));
        assertEquals(1, ((Number) row.get("acknowledged_by")).intValue());
        assertEquals(3, ((Number) row.get("result_id")).intValue());
        assertTrue(row.get("acknowledged_at") != null);

        mockMvc.perform(get("/rest/results-entry/analysis/1/history").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[?(@.type == 'CRITICAL_ACK')].detail", org.hamcrest.CoreMatchers
                        .hasItem(org.hamcrest.CoreMatchers.containsString("Call the clinician now"))));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "500", currentToken("1"), "\"note\":\"re-saved\""))
                .session(session)).andExpect(status().isOk());
        assertEquals("the stored value was acknowledged when it was saved", Integer.valueOf(1), acknowledgementCount());
    }

    /**
     * OGC-1417 — the placeholder message the site ships with is not a message: the
     * acknowledgement records the translated default instead.
     */
    @Test
    public void save_criticalValue_withPlaceholderMessage_recordsTheDefault() throws Exception {
        seedNumericResultLimit();
        ConfigurationProperties.getInstance().setPropertyValue(Property.customCriticalMessage,
                "Set new critical result message");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "500", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.customCriticalMessage").isEmpty());
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("500")).session(session)).andExpect(status().isOk());

        assertEquals(MessageUtil.getMessage("result.critical.defaultMessage"), jdbc.queryForObject(
                "SELECT message FROM clinlims.result_entry_acknowledgement WHERE analysis_id = 1", String.class));
    }

    @Test
    public void save_criticalCodedAnswer_isRefusedUntilAcknowledged_thenRaisesTheCriticalAlert() throws Exception {
        String detected = codedAnswer("OGC1610 Detected", true);
        String notDetected = codedAnswer("OGC1610 Not detected", false);
        storeCodedAnswer(notDetected);
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(codedSaveBody(detected, "")).session(session)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                    .andExpect(jsonPath("$.acknowledgementRequired[0].value").value("OGC1610 Detected"));
            assertEquals(notDetected, resultService.get("3").getValue());

            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(codedSaveBody(detected, ",\"criticalAcknowledged\":true")).session(session))
                    .andExpect(status().isOk());
            assertEquals(detected, resultService.get("3").getValue());
            assertEquals(Integer.valueOf(1), acknowledgementCount());
            assertEquals("OGC1610 Detected",
                    jdbc.queryForObject(
                            "SELECT context_data->>'value' FROM clinlims.alert WHERE alert_type ="
                                    + " 'CRITICAL_RESULT' AND alert_entity_type = 'ANALYSIS' AND alert_entity_id = 1",
                            String.class));

            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(codedSaveBody(detected, "")).session(session)).andExpect(status().isOk());
            assertEquals("the stored answer was acknowledged when it was saved", Integer.valueOf(1),
                    acknowledgementCount());
        } finally {
            jdbc.update("DELETE FROM clinlims.dictionary WHERE dict_entry LIKE 'OGC1610 %'");
        }
    }

    @Test
    public void save_codedAnswerNotMarkedCritical_owesNothing() throws Exception {
        String notDetected = codedAnswer("OGC1610 Not detected", false);
        storeCodedAnswer(codedAnswer("OGC1610 Detected", true));
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(codedSaveBody(notDetected, "")).session(session)).andExpect(status().isOk());
            assertEquals(notDetected, resultService.get("3").getValue());
            assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                    "SELECT count(*) FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT'", Integer.class));
        } finally {
            jdbc.update("DELETE FROM clinlims.dictionary WHERE dict_entry LIKE 'OGC1610 %'");
        }
    }

    private String codedAnswer(String entry, boolean critical) {
        String id = jdbc.queryForObject("SELECT nextval('clinlims.dictionary_seq')::text", String.class);
        jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated) VALUES (?::numeric, ?,"
                + " 'Y', NOW())", id, entry);
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, sort_order, is_active,"
                + " is_critical, lastupdated) VALUES (nextval('clinlims.test_result_seq'), 1, 'D', ?, 1, true, ?,"
                + " NOW())", id, critical);
        return id;
    }

    private void storeCodedAnswer(String answer) {
        jdbc.update("UPDATE clinlims.result SET result_type = 'D', value = ?, test_result_id = (SELECT id FROM"
                + " clinlims.test_result WHERE test_id = 1 AND value = ?) WHERE id = 3", answer, answer);
    }

    private String codedSaveBody(String answer, String extras) {
        return saveBodyWithExtras("1", "3", "1", answer, currentToken("1"), "\"note\":\"\"" + extras)
                .replace("\"resultType\":\"N\"", "\"resultType\":\"D\"");
    }

    /**
     * OGC-1417 — a value outside the valid range is confirmed only when Result
     * Configuration asks for it; with the setting off it saves as before.
     */
    @Test
    public void save_outsideValidRange_isConfirmedOnlyWhenTheSettingIsOn() throws Exception {
        seedNumericResultLimitWithValidRangeOnly();

        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "false");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "1500", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals(Integer.valueOf(0), acknowledgementCount());

        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "true");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "2000", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("INVALID"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].lowValid").value(0.0))
                .andExpect(jsonPath("$.acknowledgementRequired[0].highValid").value(1000.0));

        mockMvc.perform(
                post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                        .content(saveBodyWithExtras("1", "3", "1", "2000", currentToken("1"),
                                "\"note\":\"\",\"invalidResultConfirmed\":true"))
                        .session(session))
                .andExpect(status().isOk());
        assertEquals("INVALID_CONFIRMED", jdbc.queryForObject(
                "SELECT kind FROM clinlims.result_entry_acknowledgement WHERE analysis_id = 1", String.class));
        assertEquals("2000", resultService.get("3").getValue().replaceAll("\\.0+$", ""));
    }

    /**
     * OGC-1417 — a value past the valid range and past a critical bound owes its
     * critical acknowledgement whatever the valid-range setting says, and both when
     * the setting asks for the confirmation too.
     */
    @Test
    public void save_beyondTheValidRangeAndACriticalBound_owesTheCriticalAcknowledgementAlways() throws Exception {
        seedNumericResultLimitWithValidRange();

        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "false");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "1500", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired.length()").value(1))
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"));

        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "true");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "1500", currentToken("1"),
                        "\"note\":\"\",\"criticalAcknowledged\":true"))
                .session(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired.length()").value(1))
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("INVALID"));

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "1500", currentToken("1"),
                        "\"note\":\"\",\"criticalAcknowledged\":true,\"invalidResultConfirmed\":true"))
                .session(session)).andExpect(status().isOk());
        assertEquals(Integer.valueOf(2), acknowledgementCount());
    }

    /**
     * OGC-1417 — a value written with a comparator is judged by the number it
     * carries, as the screens judge it, so its acknowledgement is asked and kept.
     */
    @Test
    public void save_aValueWithAComparator_isJudgedByItsNumber() throws Exception {
        seedNumericResultLimit();
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "<5", currentToken("1"))).session(session))
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("<5")).session(session)).andExpect(status().isOk());
        assertEquals(Integer.valueOf(1), acknowledgementCount());
    }

    /**
     * OGC-1417 — confirming one kind never stands in for the other: a critical
     * value saved with only the valid-range confirmation is still refused.
     */
    @Test
    public void save_criticalValue_withOnlyTheValidRangeConfirmation_isStillRefused() throws Exception {
        seedNumericResultLimitWithValidRange();
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALERT_FOR_INVALID_RESULTS, "true");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "500", currentToken("1"),
                        "\"note\":\"\",\"invalidResultConfirmed\":true"))
                .session(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"));
        assertEquals(Integer.valueOf(0), acknowledgementCount());
    }

    /**
     * OGC-1022 (R3): acknowledging a critical alert leaves it Acknowledged and
     * records the session user and the comment, which the dashboard sends under
     * "notes".
     */
    @Test
    public void criticalAlert_acknowledge_recordsSessionUserAndComment() throws Exception {
        seedNumericResultLimit();
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(acknowledgedSaveBody("500")).session(session)).andExpect(status().isOk());
        Long alertId = jdbc.queryForObject(
                "SELECT id FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT' AND alert_entity_id = 1",
                Long.class);

        mockMvc.perform(put("/rest/alerts/dashboard/" + alertId + "/acknowledge")
                .contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"physician notified\"}").session(session))
                .andExpect(status().isOk());

        assertEquals("ACKNOWLEDGED",
                jdbc.queryForObject("SELECT status FROM clinlims.alert WHERE id = " + alertId, String.class));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT acknowledged_by FROM clinlims.alert WHERE id = " + alertId, Integer.class));
        assertEquals("physician notified", jdbc
                .queryForObject("SELECT acknowledgment_notes FROM clinlims.alert WHERE id = " + alertId, String.class));
    }

    /**
     * OGC-1022 (R3, FR-H1/H2) — the timeline endpoint serves this analysis's own
     * events (here: the note bound to it), normalizes off-menu page sizes to 25,
     * and 404s for an unknown analysis.
     */
    @Test
    public void analysisHistory_returnsOwnEvents_paginated() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(
                        saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"history probe note\""))
                .session(session)).andExpect(status().isOk());

        mockMvc.perform(get("/rest/results-entry/analysis/1/history").param("pageSize", "7").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pageSize").value(25))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.events[?(@.type == 'NOTE')].detail", org.hamcrest.CoreMatchers
                        .hasItem(org.hamcrest.CoreMatchers.containsString("history probe note"))));

        mockMvc.perform(get("/rest/results-entry/analysis/99999/history").session(session))
                .andExpect(status().isNotFound());
    }

    /**
     * OGC-1023 (R4, FR-E3) — the reject disposition rides the legacy shadowRejected
     * mechanics: the value is cleared, the rejection reason is written as a note,
     * and the analysis moves to TechnicalRejected (VALIDATE_REJECTED_TESTS on) or
     * Canceled (off).
     */
    @Test
    public void save_withRejection_clearsValue_writesReasonNote_andCancels() throws Exception {
        DisplayListService displayList = webApplicationContext.getBean(DisplayListService.class);
        when(displayList.getList(DisplayListService.ListType.REJECTION_REASONS))
                .thenReturn(List.of(new IdValuePair("9501", "Specimen clotted")));
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                            "\"note\":\"\",\"rejected\":true,\"shadowRejected\":true,\"rejectReasonId\":\"9501\""))
                    .session(session)).andExpect(status().isOk());
        } finally {
            reset(displayList);
        }

        Integer reasonNotes = jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.note WHERE reference_id = 1" + " AND text = 'Specimen clotted'",
                Integer.class);
        assertEquals(Integer.valueOf(1), reasonNotes);
        assertEquals("9104",
                jdbc.queryForObject("SELECT status_id::text FROM clinlims.analysis WHERE id = 1", String.class));
    }

    /**
     * OGC-1023 (R4, FR-F2/F3) — a save carrying refer + referralItem creates the
     * Referral (with a non-null referral type — regression for the never-assigned
     * REFERRAL_CONFORMATION_ID that NULLed referral_type_id and 500'd the save) and
     * sets Analysis.referredOut. ResultsReferral is off in the default form field
     * set, so it is flipped for the duration of the test. The save tells the row
     * the test is referred out, so the row stops offering a second referral without
     * a reload (OGC-1750).
     */
    @Test
    public void save_withReferral_createsReferral_andSetsReferredOut() throws Exception {
        saveAReferralToTheNationalReferenceLaboratory();

        assertReferredToTheNationalReferenceLaboratory();
    }

    /**
     * OGC-1750: a FHIR store that is configured but cannot be reached (its
     * container stopped or restarting) does not fail the save that refers the test.
     * The referral is recorded and the analysis referred out; the electronic
     * hand-off is skipped and logged, as for a laboratory with no FHIR
     * Organization. The name lookup of the laboratory threw instead, and the save
     * answered 500 and was rolled back. The sender built here reads the
     * resultExport document type and the RESULT reference table when it is created,
     * so the test makes sure both exist: DocumentTypeServiceTest renames the seeded
     * document types when it runs first.
     */
    @Test
    public void save_withReferral_whileTheFhirStoreIsUnreachable_stillRecordsTheReferral() throws Exception {
        FhirContext fhirContext = FhirContext.forR4();
        fhirContext.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
        Object persistence = AopTestUtils.getUltimateTargetObject(fhirPersistanceService);
        Object storeClient = ReflectionTestUtils.getField(persistence, "localFhirClient");
        Object referralSender = ReflectionTestUtils.getField(referralService, "fhirReferralService");
        jdbc.update("INSERT INTO clinlims.document_type (id, name, description, lastupdated) SELECT 9702,"
                + " 'resultExport', 'Results sent electronically to other systems', now() WHERE NOT EXISTS"
                + " (SELECT 1 FROM clinlims.document_type WHERE name = 'resultExport')");
        ensureReferenceTable("RESULT");
        ReflectionTestUtils.setField(persistence, "localFhirClient",
                fhirContext.newRestfulGenericClient("http://127.0.0.1:1/fhir/"));
        ReflectionTestUtils.setField(referralService, "fhirReferralService",
                webApplicationContext.getAutowireCapableBeanFactory().createBean(FhirReferralServiceImpl.class));
        try {
            saveAReferralToTheNationalReferenceLaboratory();
        } finally {
            ReflectionTestUtils.setField(persistence, "localFhirClient", storeClient);
            ReflectionTestUtils.setField(referralService, "fhirReferralService", referralSender);
        }

        assertReferredToTheNationalReferenceLaboratory();
        assertEquals("REQUESTED",
                jdbc.queryForObject("SELECT status FROM clinlims.referral WHERE analysis_id = 1", String.class));
        assertEquals("90.0",
                jdbc.queryForObject("SELECT value FROM clinlims.result WHERE analysis_id = 1", String.class));
    }

    /**
     * The value entered before a test is referred is kept in an internal "Original
     * Result" note, which Validation lists under Past Notes.
     */
    @Test
    public void save_withReferral_keepsTheEnteredValueInAnOriginalResultNote() throws Exception {
        saveAReferralToTheNationalReferenceLaboratory();

        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.note WHERE reference_id = 1 AND text = 'Original Result: 90.0'",
                        Integer.class));
    }

    /**
     * A test referred before anything was entered for it leaves no "Original
     * Result" note: an empty one told the validator nothing (OGC-1750).
     */
    @Test
    public void save_withReferral_beforeAnyValue_leavesNoEmptyOriginalResultNote() throws Exception {
        saveAReferralToTheNationalReferenceLaboratory("");

        assertReferredToTheNationalReferenceLaboratory();
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.note WHERE reference_id = 1 AND text LIKE 'Or%ginal Result%'",
                        Integer.class));
    }

    private void saveAReferralToTheNationalReferenceLaboratory() throws Exception {
        saveAReferralToTheNationalReferenceLaboratory("90.0");
    }

    private void saveAReferralToTheNationalReferenceLaboratory(String value) throws Exception {
        jdbc.update("INSERT INTO clinlims.referral_type (id, name, description, lastupdated) SELECT 9601,"
                + " 'Confirmation', 'Confirmation', NOW() WHERE NOT EXISTS"
                + " (SELECT 1 FROM clinlims.referral_type WHERE name = 'Confirmation')");
        jdbc.update("INSERT INTO clinlims.organization (id, name, is_active, lastupdated) VALUES (9801,"
                + " 'National Reference Laboratory', 'Y', NOW()) ON CONFLICT (id) DO NOTHING");

        @SuppressWarnings("unchecked")
        Map<org.openelisglobal.common.formfields.FormFields.Field, org.openelisglobal.common.formfields.FormField> formFields = (Map<org.openelisglobal.common.formfields.FormFields.Field, org.openelisglobal.common.formfields.FormField>) org.springframework.test.util.ReflectionTestUtils
                .getField(org.openelisglobal.common.formfields.FormFields.getInstance(), "fields");
        org.openelisglobal.common.formfields.FormField referralField = formFields
                .get(org.openelisglobal.common.formfields.FormFields.Field.ResultsReferral);
        Boolean before = referralField.getInUse();
        referralField.setInUse(true);
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBodyWithExtras("1", "3", "1", value, currentToken("1"),
                            "\"note\":\"\",\"refer\":true,\"referredOut\":true,\"referralItem\":"
                                    + "{\"referralReasonId\":\"1\",\"referredInstituteId\":\"9801\","
                                    + "\"referredSendDate\":\"07/08/2026\",\"referredTestId\":\"1\"}"))
                    .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.referredOut").value(true));
        } finally {
            referralField.setInUse(before);
        }
    }

    private void assertReferredToTheNationalReferenceLaboratory() {
        Integer referrals = jdbc.queryForObject("SELECT count(*) FROM clinlims.referral WHERE analysis_id = 1"
                + " AND referral_type_id IS NOT NULL AND organization_id = 9801", Integer.class);
        assertEquals(Integer.valueOf(1), referrals);
        assertEquals(Boolean.TRUE,
                jdbc.queryForObject("SELECT referred_out FROM clinlims.analysis WHERE id = 1", Boolean.class));
    }

    /**
     * OGC-1023 (R4) — the analysis timeline surfaces the referral (TEST_REFERRED)
     * and any non-conformity filed against this analysis (NCE_REPORTED).
     */
    @Test
    public void analysisHistory_includesReferralAndNceEvents() throws Exception {
        jdbc.update("INSERT INTO clinlims.referral_type (id, name, description, lastupdated) VALUES (9601,"
                + " 'Confirmation', 'Confirmation', NOW()) ON CONFLICT (id) DO NOTHING");
        jdbc.update("INSERT INTO clinlims.referral (id, analysis_id, organization_name, sent_date,"
                + " referral_type_id, canceled, lastupdated) VALUES (9602, 1, 'National Reference Lab', NOW(),"
                + " 9601, false, NOW())");
        jdbc.update("INSERT INTO clinlims.nc_event (id, nce_number, name, name_of_reporter, last_updated)"
                + " VALUES (9701, 'NCE-42', 'Broken tube', 'admin', NOW())");
        jdbc.update("INSERT INTO clinlims.nce_specimen (id, nce_id, sample_item_id, analysis_id, last_updated)"
                + " VALUES (9702, 9701, 601, 1, NOW())");

        mockMvc.perform(get("/rest/results-entry/analysis/1/history").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[?(@.type == 'REFERRAL')].detail",
                        org.hamcrest.CoreMatchers.hasItem("National Reference Lab")))
                .andExpect(jsonPath("$.events[?(@.type == 'NCE')].detail",
                        org.hamcrest.CoreMatchers.hasItem(org.hamcrest.CoreMatchers.containsString("NCE-42"))));
    }

    /**
     * OGC-1026 (R7, FR-G1) — an interpretation entered on the unified page rides
     * the save as an EXTERNAL note under the "Interpretation" subject, so it
     * reaches the patient report and the analysis timeline without new schema.
     */
    @Test
    public void save_withInterpretation_writesReportVisibleNote() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                        "\"note\":\"\",\"interpretation\":\"Fasting glucose within the reference range.\""))
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.analysisNotes").isArray())
                .andExpect(jsonPath("$.analysisNotes[?(@.subject == 'Interpretation')].text")
                        .value("Fasting glucose within the reference range."));

        Integer notes = jdbc.queryForObject("SELECT count(*) FROM clinlims.note WHERE reference_id = 1"
                + " AND note_type = 'E' AND subject = 'Interpretation'"
                + " AND text = 'Fasting glucose within the reference range.'", Integer.class);
        assertEquals(Integer.valueOf(1), notes);
    }

    @Test
    public void save_sameInterpretationTwice_keepsOneNote() throws Exception {
        String extras = "\"note\":\"\",\"interpretation\":\"Fasting glucose within the reference range.\"";
        for (String value : new String[] { "90.0", "91.0" }) {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBodyWithExtras("1", "3", "1", value, currentToken("1"), extras)).session(session))
                    .andExpect(status().isOk());
        }

        Integer notes = jdbc.queryForObject("SELECT count(*) FROM clinlims.note WHERE reference_id = 1"
                + " AND note_type = 'E' AND subject = 'Interpretation'"
                + " AND text = 'Fasting glucose within the reference range.'", Integer.class);
        assertEquals(Integer.valueOf(1), notes);
    }

    @Test
    public void labUnitDomain_mapsFromTestSectionColumn() {
        // FR-M1 foundation: the OGC-1020 test_section.domain column round-trips
        // through the hbm mapping; unset rows default CLINICAL.
        assertEquals("ENVIRONMENTAL", testSectionService.get("2").getDomain());
        assertEquals("CLINICAL", testSectionService.get("1").getDomain());
    }

    /**
     * OGC-1021 (R2, FR-G) — interpretation rule buckets configured on the test's
     * components are readable through the RESULTS-role endpoint (the catalog
     * editor's own endpoint is ADMIN-only and would hide them from bench techs).
     */
    @Test
    public void testInterpretations_returnsActiveBucketsForResultsRole() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_primary, is_active,"
                + " lastupdated) VALUES ('c-9401', 1, 'PRIMARY', 'Primary', true, 'Y', NOW())");
        jdbc.update("INSERT INTO clinlims.test_result_interpretation (id, component_id, value_match,"
                + " interpretation_text, severity, color, display_order, is_active, lastupdated)"
                + " VALUES ('i-9401', 'c-9401', '70-99', 'Normal fasting glucose.', 'NORMAL', 'green', 1, 'Y',"
                + " NOW())");
        jdbc.update("INSERT INTO clinlims.test_result_interpretation (id, component_id, value_match,"
                + " interpretation_text, severity, color, display_order, is_active, lastupdated)"
                + " VALUES ('i-9402', 'c-9401', '>=126', 'Diabetic range.', 'CRITICAL', 'red', 2, 'N', NOW())");

        mockMvc.perform(get("/rest/results-entry/test/1/interpretations").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].valueMatch").value("70-99"))
                .andExpect(jsonPath("$[0].text").value("Normal fasting glucose."))
                .andExpect(jsonPath("$[0].componentId").value("c-9401"));
    }

    /**
     * OGC-1024 (R5) — the test's reagent links (Test Catalog) are readable through
     * the RESULTS-role endpoint, enriched with the inventory item's name and units
     * so the bench section can render lots and record consumption.
     */
    @Test
    public void testReagentLinks_returnsCatalogLinksWithItemNames() throws Exception {
        jdbc.update("INSERT INTO clinlims.inventory_item (id, fhir_uuid, code, name, units,"
                + " is_active, last_updated) VALUES (9501, '11111111-1111-1111-1111-111111119501'::uuid,"
                + " 'GLUCOSE_HK_GEN_3', 'Glucose HK Gen.3', 'mL', 'Y', NOW())");
        jdbc.update("INSERT INTO clinlims.test_reagent_link (id, test_id, reagent_id, usage_type, quantity_per_test,"
                + " quantity_unit, lastupdated) VALUES ('trl-9501', 1, 9501, 'PRIMARY', 1.5, 'mL', NOW())");

        mockMvc.perform(get("/rest/results-entry/test/1/reagents").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].reagentId").value(9501))
                .andExpect(jsonPath("$[0].name").value("Glucose HK Gen.3"))
                .andExpect(jsonPath("$[0].units").value("mL")).andExpect(jsonPath("$[0].usageType").value("PRIMARY"))
                .andExpect(jsonPath("$[0].quantityPerTest").value(1.5));

        mockMvc.perform(get("/rest/results-entry/test/2/reagents").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    /**
     * Duplicate-component regression (unified page): a row saved from the blank
     * placeholder state posts resultId = "" — the legacy save service INSERTS on a
     * blank id, so a stale client duplicated the component's result on every save.
     * The endpoint now binds a blank-id item to the analysis's existing result for
     * that component (update, not insert), and returns the persisted resultId so
     * the client can adopt it.
     */
    @Test
    public void save_blankResultId_updatesExistingResultInsteadOfDuplicating() throws Exception {
        Integer before = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "", "1", "91.0", currentToken("1"))).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultId").exists());

        Integer afterFirst = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);
        assertEquals("blank-id save must UPDATE the existing result, not insert", before, afterFirst);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "", "1", "92.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        Integer afterSecond = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);
        assertEquals("repeat blank-id saves must stay idempotent", before, afterSecond);
        assertEquals("the latest value won", "92.0", resultService.get("3").getValue());
    }

    /**
     * The loader buckets legacy null-component results onto the PRIMARY component's
     * row — a blank-id save from that row must find them too.
     */
    @Test
    public void save_blankResultId_primaryComponentRow_matchesLegacyNullComponentResult() throws Exception {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_primary, is_active,"
                + " lastupdated) VALUES ('c-dup-1', 1, 'PRIMARY', 'Primary', true, 'Y', NOW())");
        Integer before = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "", "1", "93.0", currentToken("1"),
                        "\"note\":\"\",\"testResultComponentId\":\"c-dup-1\""))
                .session(session)).andExpect(status().isOk());

        Integer after = jdbc.queryForObject("SELECT count(*) FROM clinlims.result WHERE analysis_id = 1",
                Integer.class);
        assertEquals("primary-row save must bind to the legacy null-component result", before, after);
        assertEquals("93.0", resultService.get("3").getValue());
    }

    private void seedComponent(String componentId, String code) {
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_primary, is_active,"
                + " lastupdated) VALUES (?, 1, ?, ?, false, 'Y', NOW())", componentId, code, code);
    }

    /**
     * OGC-811 — a note authored from a component row is stored scoped to that
     * component; Component A's note must never surface on Component B's row.
     */
    @Test
    public void save_noteFromComponentRow_isScopedToThatComponent() throws Exception {
        seedComponent("c-note-1", "COMP_A");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                        "\"note\":\"component A note\",\"testResultComponentId\":\"c-note-1\""))
                .session(session)).andExpect(status().isOk());

        assertEquals("c-note-1", jdbc.queryForObject("SELECT test_result_component_id FROM clinlims.note"
                + " WHERE reference_id = 1 AND text = 'component A note'", String.class));
    }

    /**
     * OGC-811 backward compatibility — a save without a component (legacy pages,
     * single-component tests) keeps the historic analysis-level scope: null
     * component id, displayed on every row.
     */
    @Test
    public void save_noteWithoutComponent_staysAnalysisLevel() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(
                        saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"analysis-wide note\""))
                .session(session)).andExpect(status().isOk());

        assertNull(jdbc.queryForObject("SELECT test_result_component_id FROM clinlims.note"
                + " WHERE reference_id = 1 AND text = 'analysis-wide note'", String.class));
    }

    /**
     * OGC-811 — the free-text interpretation (an EXTERNAL note under its own
     * subject) is associated with the component it was authored on.
     */
    @Test
    public void save_interpretationFromComponentRow_isScopedToThatComponent() throws Exception {
        seedComponent("c-interp-1", "COMP_I");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                        "\"note\":\"\",\"interpretation\":\"Consistent with iron deficiency.\","
                                + "\"testResultComponentId\":\"c-interp-1\""))
                .session(session)).andExpect(status().isOk());

        assertEquals("c-interp-1",
                jdbc.queryForObject(
                        "SELECT test_result_component_id FROM clinlims.note WHERE reference_id = 1"
                                + " AND subject = 'Interpretation' AND text = 'Consistent with iron deficiency.'",
                        String.class));
    }

    /**
     * OGC-811 — the worklist load surfaces each note's component scope so the
     * unified panel can filter per row (legacy analysis-level notes have none).
     */
    @Test
    public void worklistLoad_surfacesNoteComponentScope() throws Exception {
        seedComponent("c-note-load", "COMP_L");
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                        "\"note\":\"scoped note\",\"testResultComponentId\":\"c-note-load\""))
                .session(session)).andExpect(status().isOk());

        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].text").value("scoped note"))
                    .andExpect(jsonPath("$.testResult[0].analysisNotes[0].testResultComponentId").value("c-note-load"));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
        }
    }

    /**
     * OGC-811 — component-aware history: with a componentId the timeline returns
     * that component's events plus every analysis-level event; without one the
     * analysis-level contract is unchanged. The audit services are untouched —
     * attribution rides data already present at emission time.
     */
    @Test
    public void history_componentIdParam_filtersToComponentPlusAnalysisLevel() throws Exception {
        seedComponent("c-hist-1", "COMP_H1");
        seedComponent("c-hist-2", "COMP_H2");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"),
                        "\"note\":\"scoped to A\",\"testResultComponentId\":\"c-hist-1\""))
                .session(session)).andExpect(status().isOk());
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "90.0", currentToken("1"), "\"note\":\"analysis wide\""))
                .session(session)).andExpect(status().isOk());

        String unfiltered = mockMvc
                .perform(get("/rest/results-entry/analysis/1/history").param("pageSize", "100").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue("unchanged contract must include component events", unfiltered.contains("scoped to A"));
        assertTrue(unfiltered.contains("analysis wide"));

        String componentA = mockMvc
                .perform(get("/rest/results-entry/analysis/1/history").param("pageSize", "100")
                        .param("componentId", "c-hist-1").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue("own component's events stay visible", componentA.contains("scoped to A"));
        assertTrue("analysis-level events show on every component", componentA.contains("analysis wide"));

        String componentB = mockMvc
                .perform(get("/rest/results-entry/analysis/1/history").param("pageSize", "100")
                        .param("componentId", "c-hist-2").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse("another component's events must not leak", componentB.contains("scoped to A"));
        assertTrue(componentB.contains("analysis wide"));
    }

    /**
     * The Results page sends a typed lab number together with the selected Lab
     * Unit. Both must hold: the unit's worklist narrowed to that order, and nothing
     * when the order has no work in the unit, not the whole unit with the lab
     * number ignored.
     */
    @Test
    public void labNumberNarrowsTheLabUnitWorklist() throws Exception {
        jdbc.update("UPDATE clinlims.sample SET status_id = 9109 WHERE id = 1");
        jdbc.update("UPDATE clinlims.analysis SET status_id = 9103 WHERE id = 1");
        DisplayListService displayList = webApplicationContext.getBean(DisplayListService.class);
        when(displayList.getList(DisplayListService.ListType.TEST_SECTION_ACTIVE))
                .thenReturn(List.of(new IdValuePair("1", "TB"), new IdValuePair("2", "TestSection2")));
        try {
            mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", "1").param("doRange", "false")
                    .param("finished", "false").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult.length()").value(1))
                    .andExpect(jsonPath("$.testResult[0].accessionNumber").value("12345"));

            mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", "1").param("labNumber", "12345")
                    .param("doRange", "false").param("finished", "false").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult.length()").value(1));

            mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", "1").param("labNumber", "13333")
                    .param("doRange", "false").param("finished", "false").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult.length()").value(0));
        } finally {
            reset(displayList);
        }
    }

    /**
     * The date filter loads by collection date, with or without a Lab Unit; a typed
     * lab number narrows that list too.
     */
    @Test
    public void labNumberNarrowsTheDateWorklist() throws Exception {
        jdbc.update("UPDATE clinlims.sample SET status_id = 9109 WHERE id = 1");
        jdbc.update("UPDATE clinlims.analysis SET status_id = 9103 WHERE id = 1");
        DisplayListService displayList = webApplicationContext.getBean(DisplayListService.class);
        when(displayList.getList(DisplayListService.ListType.TEST_SECTION_ACTIVE))
                .thenReturn(List.of(new IdValuePair("1", "TB"), new IdValuePair("2", "TestSection2")));
        try {
            for (String testSectionId : new String[] { "", "1" }) {
                mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", testSectionId)
                        .param("collectionDate", "15/11/2023").param("doRange", "false").param("finished", "false")
                        .session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.testResult[*].accessionNumber", hasItem("12345")));

                mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", testSectionId)
                        .param("collectionDate", "15/11/2023").param("labNumber", "12345").param("doRange", "false")
                        .param("finished", "false").session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.testResult[*].accessionNumber", everyItem(is("12345"))))
                        .andExpect(jsonPath("$.testResult[*].accessionNumber", hasItem("12345")));

                mockMvc.perform(get("/rest/LogbookResults").param("testSectionId", testSectionId)
                        .param("collectionDate", "15/11/2023").param("labNumber", "99999").param("doRange", "false")
                        .param("finished", "false").session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.testResult.length()").value(0));
            }
        } finally {
            reset(displayList);
        }
    }

    private static final String RELEASED_CASE_REFUSAL = "This test belongs to a microbiology case whose final report"
            + " has been released. Amend the case to change it.";

    @Test
    public void save_onAFinallyReleasedMicrobiologyCase_isRefusedWithAMessage() throws Exception {
        String valueBefore = resultService.get("3").getValue();
        String caseId = releasedCaseLinkedTo("1");
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error").value(RELEASED_CASE_REFUSAL));
        } finally {
            removeCase(caseId);
        }
        assertEquals(valueBefore, resultService.get("3").getValue());
    }

    @Test
    public void bulkSave_onAFinallyReleasedMicrobiologyCase_isRefusedWithAMessage() throws Exception {
        String valueBefore = resultService.get("3").getValue();
        String caseId = releasedCaseLinkedTo("1");
        List<List<TestResultItem>> pages = new ArrayList<>();
        pages.add(new ArrayList<>(List.of(new TestResultItem())));
        session.setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, pages);
        String single = saveBody("1", "3", "1", "90.0", currentToken("1"));
        String item = single.substring("{\"testResult\":".length(), single.length() - 1);
        try {
            mockMvc.perform(post("/rest/LogbookResults").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"testResult\":[" + item + "],\"paging\":{\"currentPage\":\"1\",\"totalPages\":\"1\"}}")
                    .session(session)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error").value(RELEASED_CASE_REFUSAL));
        } finally {
            removeCase(caseId);
        }
        assertEquals(valueBefore, resultService.get("3").getValue());
    }

    private static final String RESULTED_IN_CASE_REFUSAL = "This test is resulted in its microbiology case."
            + " Open the case to record it.";

    @Test
    public void save_ofTheCultureTestOfAnOpenMicrobiologyCase_isRefusedWithAMessage() throws Exception {
        String valueBefore = resultService.get("3").getValue();
        String caseId = caseLinkedTo("1", MicroCaseRole.CULTURE, "NOT_READY");
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error").value(RESULTED_IN_CASE_REFUSAL));
        } finally {
            removeCase(caseId);
        }
        assertEquals(valueBefore, resultService.get("3").getValue());
    }

    @Test
    public void bulkSave_ofTheCultureTestOfAnOpenMicrobiologyCase_isRefusedWithAMessage() throws Exception {
        String valueBefore = resultService.get("3").getValue();
        String caseId = caseLinkedTo("1", MicroCaseRole.CULTURE, "NOT_READY");
        List<List<TestResultItem>> pages = new ArrayList<>();
        pages.add(new ArrayList<>(List.of(new TestResultItem())));
        session.setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, pages);
        String single = saveBody("1", "3", "1", "90.0", currentToken("1"));
        String item = single.substring("{\"testResult\":".length(), single.length() - 1);
        try {
            mockMvc.perform(post("/rest/LogbookResults").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"testResult\":[" + item + "],\"paging\":{\"currentPage\":\"1\",\"totalPages\":\"1\"}}")
                    .session(session)).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error").value(RESULTED_IN_CASE_REFUSAL));
        } finally {
            removeCase(caseId);
        }
        assertEquals(valueBefore, resultService.get("3").getValue());
    }

    @Test
    public void save_ofADirectTestOfAnOpenMicrobiologyCase_isStillAccepted() throws Exception {
        String caseId = caseLinkedTo("1", MicroCaseRole.DIRECT, "NOT_READY");
        try {
            mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                    .andExpect(status().isOk());
        } finally {
            removeCase(caseId);
        }
        assertEquals("90.0", resultService.get("3").getValue());
    }

    /**
     * OGC-1506: before the save, the controller reads which priority results the
     * validators were already told about. When that read fails, the save still goes
     * ahead.
     */
    @Test
    public void save_goesAheadWhenTheReadOfPriorityResultsFails() throws Exception {
        withAFailingReadOfPriorityResults(ResultEntryRestController.class,
                () -> mockMvc
                        .perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                                .content(saveBody("1", "3", "1", "90.0", currentToken("1"))).session(session))
                        .andExpect(status().isOk()));

        assertEquals("90.0", resultService.get("3").getValue());
    }

    @Test
    public void bulkSave_goesAheadWhenTheReadOfPriorityResultsFails() throws Exception {
        List<List<TestResultItem>> pages = new ArrayList<>();
        pages.add(new ArrayList<>(List.of(new TestResultItem())));
        session.setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, pages);
        String single = saveBody("1", "3", "1", "90.0", currentToken("1"));
        String item = single.substring("{\"testResult\":".length(), single.length() - 1);

        withAFailingReadOfPriorityResults(LogbookResultsRestController.class, () -> mockMvc
                .perform(post("/rest/LogbookResults").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"testResult\":[" + item
                                + "],\"paging\":{\"currentPage\":\"1\",\"totalPages\":\"1\"}}")
                        .session(session))
                .andExpect(status().isOk()));

        assertEquals("90.0", resultService.get("3").getValue());
    }

    private interface Save {
        void run() throws Exception;
    }

    private void withAFailingReadOfPriorityResults(Class<?> controllerType, Save save) throws Exception {
        Object controller = AopTestUtils.getTargetObject(webApplicationContext.getBean(controllerType));
        Object real = ReflectionTestUtils.getField(controller, "testAlertEvaluationService");
        TestAlertEvaluationService failing = mock(TestAlertEvaluationService.class);
        when(failing.raisedBeforeSave(any())).thenThrow(new UnexpectedRollbackException("marked rollback-only"));
        ReflectionTestUtils.setField(controller, "testAlertEvaluationService", failing);
        try {
            save.run();
        } finally {
            ReflectionTestUtils.setField(controller, "testAlertEvaluationService", real);
        }
    }

    @Test
    public void worklist_namesTheCaseThatResultsACultureTest() throws Exception {
        String caseId = caseLinkedTo("1", MicroCaseRole.CULTURE, "NOT_READY");
        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[?(@.analysisId == '1')].microbiologyCaseId", hasItem(caseId)));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
            removeCase(caseId);
        }
    }

    @Test
    public void worklist_namesNoCaseForADirectTest() throws Exception {
        String caseId = caseLinkedTo("1", MicroCaseRole.DIRECT, "NOT_READY");
        try {
            loadWorklistFor12345().andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult[?(@.analysisId == '1')].analysisId", hasItem("1"))).andExpect(
                            jsonPath("$.testResult[?(@.analysisId == '1')].microbiologyCaseId", not(hasItem(caseId))));
        } finally {
            reset(webApplicationContext.getBean(DisplayListService.class));
            removeCase(caseId);
        }
    }

    @Test
    public void patientWorklist_ofAUserWhoMayViewNoneOfItsTests_listsNoTest() throws Exception {
        jdbc.update("UPDATE clinlims.sample SET status_id = 9109 WHERE id = 1");
        jdbc.update("UPDATE clinlims.analysis SET status_id = 9103 WHERE id = 1");
        List<Long> roles = jdbc.queryForList(
                "SELECT lab_unit_role_map_id FROM clinlims.lab_unit_roles WHERE system_user_id = 1", Long.class);
        jdbc.update("DELETE FROM clinlims.lab_unit_roles WHERE system_user_id = 1");
        try {
            mockMvc.perform(get("/rest/LogbookResults").param("patientPK", "1").param("doRange", "false")
                    .param("finished", "false").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.testResult.length()").value(1))
                    .andExpect(jsonPath("$.testResult[0].isGroupSeparator").value(true))
                    .andExpect(jsonPath("$.testResult[0].accessionNumber").value("12345"))
                    .andExpect(jsonPath("$.testResult[0].analysisId").doesNotExist());
        } finally {
            roles.forEach(role -> jdbc.update(
                    "INSERT INTO clinlims.lab_unit_roles (system_user_id, lab_unit_role_map_id) VALUES (1, ?)", role));
        }
    }

    private String releasedCaseLinkedTo(String analysisId) {
        return caseLinkedTo(analysisId, MicroCaseRole.DIRECT, "FINAL_RELEASED");
    }

    private String caseLinkedTo(String analysisId, MicroCaseRole role, String finalReleaseState) {
        MicroCase microCase = new MicroCase();
        microCase.setSampleId("1");
        microCase.setSampleItemId("601");
        microCase.setLabUnitId("1");
        microCase.setCreatedBy("1");
        microCase.setFinalReleaseState(finalReleaseState);
        microCases.insert(microCase);
        MicroCaseAnalysis link = new MicroCaseAnalysis();
        link.setCaseId(microCase.getId());
        link.setAnalysisId(analysisId);
        link.setCaseRole(role);
        link.setPlacement("INITIAL");
        microCaseAnalyses.insert(link);
        return microCase.getId();
    }

    private void removeCase(String caseId) {
        jdbc.update("DELETE FROM clinlims.micro_case_analysis WHERE case_id = ?", caseId);
        jdbc.update("DELETE FROM clinlims.micro_case WHERE id = ?", caseId);
    }

    @Test
    public void save_unknownAnalysisReturnsNotFound() throws Exception {
        String before = resultService.get("3").getValue();
        mockMvc.perform(post("/rest/results-entry/analysis/999999/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("999999", "3", "1", "90.0", null)).session(session)).andExpect(status().isNotFound());
        assertEquals(before, resultService.get("3").getValue());
    }

    @Test
    public void save_ofAFirstResultOnAStatOrder_tellsItsLabUnitsValidators_andACorrectionTellsNoOneAgain()
            throws Exception {
        String analysisId = statTestAwaitingAResult("STAT");

        mockMvc.perform(post("/rest/results-entry/analysis/" + analysisId + "/result")
                .contentType(MediaType.APPLICATION_JSON)
                .content(saveBody(analysisId, "", "1", "12", currentToken(analysisId)).replace("13333", "12345"))
                .session(session)).andExpect(status().isOk());

        Map<String, List<String>> told = statResultNotices();
        assertEquals(Set.of(UNIT_ONE_VALIDATOR), told.keySet());
        assertEquals(List.of("STAT priority Test Results have been created for Tests : 12345 - "
                + analysisService.get(analysisId).getTest().getLocalizedName()), told.get(UNIT_ONE_VALIDATOR));

        clearInvocations(notificationDAO);
        String resultId = String.valueOf(jdbc.queryForObject("SELECT id FROM clinlims.result WHERE analysis_id = ?",
                Long.class, Long.valueOf(analysisId)));
        mockMvc.perform(post("/rest/results-entry/analysis/" + analysisId + "/result")
                .contentType(MediaType.APPLICATION_JSON)
                .content(saveBody(analysisId, resultId, "1", "13", currentToken(analysisId)).replace("13333", "12345"))
                .session(session)).andExpect(status().isOk());

        assertEquals("a correction is not a new result", Map.of(), statResultNotices());
    }

    @Test
    public void save_ofAFirstResultOnARoutineOrder_tellsNoOne() throws Exception {
        String analysisId = statTestAwaitingAResult("ROUTINE");

        mockMvc.perform(post("/rest/results-entry/analysis/" + analysisId + "/result")
                .contentType(MediaType.APPLICATION_JSON)
                .content(saveBody(analysisId, "", "1", "12", currentToken(analysisId)).replace("13333", "12345"))
                .session(session)).andExpect(status().isOk());

        assertEquals(Map.of(), statResultNotices());
    }

    /**
     * A test of order 12345 (lab unit 1) with no result yet, the order given the
     * priority, one active validator in lab unit 1 and one in lab unit 2 (role 10
     * is Validation in result.xml).
     */
    private String statTestAwaitingAResult(String priority) {
        jdbc.update("UPDATE clinlims.sample SET order_priority = ? WHERE id = 1", priority);
        jdbc.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, revision, status_id,"
                + " analysis_type, is_reportable, lastupdated) VALUES (9605, 601, 1, 1, 0, ?::numeric,"
                + " 'MANUAL', 'Y', NOW())", statusService.getStatusID(AnalysisStatus.NotStarted));
        validator(UNIT_ONE_VALIDATOR, "1");
        validator(UNIT_TWO_VALIDATOR, "2");
        clearInvocations(notificationDAO);
        return "9605";
    }

    private void validator(String id, String labUnit) {
        jdbc.update(
                "INSERT INTO clinlims.system_user (id, login_name, last_name, first_name, is_active, is_employee,"
                        + " lastupdated) VALUES (?, ?, 'Stat', 'Validator', 'Y', 'Y', NOW())",
                Integer.valueOf(id), "stat" + id);
        userService.saveUserLabUnitRoles(systemUserService.get(id), Map.of(labUnit, Set.of("10")), "1");
    }

    /** The STAT result notices saved for the two validators, by recipient. */
    private Map<String, List<String>> statResultNotices() {
        return mockingDetails(notificationDAO).getInvocations().stream()
                .filter(call -> "save".equals(call.getMethod().getName()))
                .map(call -> (Notification) call.getArgument(0))
                .filter(notice -> notice.getMessage().startsWith("STAT priority Test Results"))
                .filter(notice -> Set.of(UNIT_ONE_VALIDATOR, UNIT_TWO_VALIDATOR).contains(notice.getUser().getId()))
                .collect(Collectors.groupingBy(notice -> notice.getUser().getId(),
                        Collectors.mapping(Notification::getMessage, Collectors.toList())));
    }

    /**
     * OGC-1015 FR-F3: test 1 records the instrument its results were measured on.
     */
    private void requireInstrumentForTest1() {
        jdbc.update("INSERT INTO clinlims.test_qc_policy (test_id, instrument_required) VALUES (1, true)"
                + " ON CONFLICT (test_id) DO UPDATE SET instrument_required = true");
    }

    @After
    public void removeTest1Policy() {
        if (jdbc != null) {
            jdbc.update("DELETE FROM clinlims.test_qc_policy WHERE test_id = 1");
        }
    }

    @Test
    public void save_ofAResultWithNoInstrument_isRefusedWhenItsTestRecordsTheInstrument() throws Exception {
        requireInstrumentForTest1();
        String before = resultService.get("3").getValue();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "91.0", currentToken("1"), "\"analyzerId\":\"\""))
                .session(session)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value(MessageUtil.getMessage("analyzer.picker.instrumentRequired")));
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "91.0", currentToken("1"))).session(session))
                .andExpect(status().isUnprocessableEntity());

        assertEquals("a refused save writes nothing", before, resultService.get("3").getValue());
    }

    @Test
    public void save_ofAResultNamingItsInstrument_isSavedWhenItsTestRecordsTheInstrument() throws Exception {
        requireInstrumentForTest1();

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "91.0", currentToken("1"), "\"analyzerId\":\"9201\""))
                .session(session)).andExpect(status().isOk());
        assertEquals("91.0", resultService.get("3").getValue());
        assertEquals("9201", analysisService.get("1").getAnalyzerId());

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBody("1", "3", "1", "92.0", currentToken("1"))).session(session))
                .andExpect(status().isOk());
        assertEquals("a save that leaves the instrument out keeps the analysis's own", "92.0",
                resultService.get("3").getValue());
    }

    @Test
    public void save_withNoInstrument_isSavedWhenItsTestDoesNotRecordIt() throws Exception {
        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(saveBodyWithExtras("1", "3", "1", "91.0", currentToken("1"), "\"analyzerId\":\"\""))
                .session(session)).andExpect(status().isOk());

        assertEquals("91.0", resultService.get("3").getValue());
        assertNull(analysisService.get("1").getAnalyzerId());
    }

    /**
     * A value accepted from an analyzer run was measured on the run's instrument,
     * so the row needs no instrument chosen by hand.
     */
    @Test
    public void accept_ofARunValue_isSavedWhenItsTestRecordsTheInstrument_becauseTheRunNamesIt() throws Exception {
        requireInstrumentForTest1();
        jdbc.update("UPDATE clinlims.result SET value = NULL WHERE analysis_id = 1");
        long run = openRun();
        String staged = stage(run, "12345", "91");

        mockMvc.perform(post("/rest/results-entry/analysis/1/result").contentType(MediaType.APPLICATION_JSON)
                .content(runAcceptBody("91", currentToken("1"), staged, "")).session(session))
                .andExpect(status().isOk());

        Map<String, Object> result = jdbc.queryForMap("SELECT value, run_id FROM clinlims.result WHERE id = 3");
        assertEquals("91", result.get("value"));
        assertEquals(run, ((Number) result.get("run_id")).longValue());
    }

    @Test
    public void worklist_marksTheRowsOfATestThatRecordsItsInstrument() throws Exception {
        loadWorklistFor12345().andExpect(status().isOk())
                .andExpect(jsonPath("$.testResult[?(@.analysisId == '1')].instrumentRequired").value(hasItem(false)));

        requireInstrumentForTest1();
        loadWorklistFor12345().andExpect(status().isOk())
                .andExpect(jsonPath("$.testResult[?(@.analysisId == '1')].instrumentRequired").value(hasItem(true)));
    }
}
