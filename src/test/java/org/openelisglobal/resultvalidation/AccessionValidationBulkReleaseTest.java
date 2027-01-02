package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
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

/**
 * OGC-1029 (Validation v4 slice V3) — the guarded bulk release: the server
 * re-derives the Clear lane from its own load of the queue and releases only
 * the requested analyses that are clear, under the "allow bulk release of clear
 * results" flag. Fixture: {@code testdata/validation-bulk-release.xml} —
 * accession VAL-BR-001; analysis 100 is clear (10.5 in 5.0 - 20.0, no QC
 * evaluation, as on any patient result), analysis 102 is abnormal (25.0),
 * analysis 104 is in range but carries a recorded QC failure (OGC-1226).
 */
@Transactional
public class AccessionValidationBulkReleaseTest extends BaseWebContextSensitiveTest {

    @PersistenceContext
    private EntityManager entityManager;

    private static final String ACCESSION = "VAL-BR-001";
    private static final String CLEAR_ID = "100";
    private static final String ABNORMAL_ID = "102";
    private static final String QC_FAILED_ACCESSION = "VAL-BR-002";
    private static final String QC_FAILED_ID = "104";

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private ResultsValidationUtility validationUtility;

    @Autowired
    private org.openelisglobal.typeoftestresult.service.TypeOfTestResultService typeOfTestResultService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    private MockHttpSession session;
    private String bulkFlagBefore;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/validation-bulk-release.xml");
        // DbUnit cannot represent the Infinity sentinel for an all-ages limit.
        // Resolve the migration-owned Numeric type; do not recreate missing seeds
        // or reinitialize the production service to match damaged shared state.
        org.openelisglobal.typeoftestresult.valueholder.TypeOfTestResult numeric = typeOfTestResultService
                .getTypeOfTestResultByType("N");
        assertNotNull("Numeric result type must be provided by database migrations", numeric);
        jdbcTemplate.update(
                "UPDATE clinlims.result_limits SET max_age = 'Infinity', test_result_type_id = ? WHERE id = 1",
                Integer.valueOf(numeric.getId()));
        authenticateAs("testUser");
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of("9400")), "1");
        entityManager.flush();
        entityManager.clear();
        session = buildValidatorSession();
        bulkFlagBefore = ConfigurationProperties.getInstance().getPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR);
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR, "true");
    }

    @After
    public void restoreConfiguration() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR,
                bulkFlagBefore == null ? "true" : bulkFlagBefore);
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

    private String requestBody(String... rowsJson) {
        return "{\"accessionNumber\":\"" + ACCESSION + "\",\"doRange\":false,\"rows\":[" + String.join(",", rowsJson)
                + "]}";
    }

    private String rowJson(String analysisId, String note, String visibility) {
        return "{\"analysisId\":\"" + analysisId + "\",\"accessionNumber\":\"" + ACCESSION + "\",\"note\":\"" + note
                + "\",\"noteVisibility\":\"" + visibility + "\",\"noteContext\":\"VALIDATION\"}";
    }

    @Test
    public void theQueueGetServesEveryRowToThisValidatorWithItsLane() throws Exception {
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.resultList.length()").value(2))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='" + CLEAR_ID + "')].clear").value(true))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='" + ABNORMAL_ID + "')].clear").value(false));
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", QC_FAILED_ACCESSION)
                .param("doRange", "false").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList.length()").value(1))
                .andExpect(jsonPath("$.resultList[0].analysisId").value(QC_FAILED_ID))
                .andExpect(jsonPath("$.resultList[0].qcStatus").value("FAIL"))
                .andExpect(jsonPath("$.resultList[0].clear").value(false));
    }

    @Test
    public void theServedRowsPutOnlyTheInRangeRowWithoutAQcFailureInTheClearLane() {
        List<AnalysisItem> rows = new java.util.ArrayList<>(
                validationUtility.getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(ACCESSION)));
        rows.addAll(validationUtility
                .getValidationAnalysisBySample(sampleService.getSampleByAccessionNumber(QC_FAILED_ACCESSION)));
        assertEquals(3, rows.size());
        validationUtility.markServedRows(rows);
        for (AnalysisItem row : rows) {
            boolean clear = org.openelisglobal.resultvalidation.util.ValidationSignals.isClear(row);
            assertEquals("the served verdict is the rule's verdict for " + row.getAnalysisId(), clear, row.isClear());
            if (CLEAR_ID.equals(row.getAnalysisId())) {
                assertTrue("10.5 inside 5.0 - 20.0 with no QC evaluation is clear: " + row.getNormalRange() + " / "
                        + row.getQcStatus() + " / normal=" + row.isNormal(), clear);
                assertEquals(org.openelisglobal.resultvalidation.util.ValidationSignals.QC_UNKNOWN, row.getQcStatus());
            } else if (ABNORMAL_ID.equals(row.getAnalysisId())) {
                assertTrue("25.0 above the range is not clear", !clear);
            } else {
                assertEquals(org.openelisglobal.resultvalidation.util.ValidationSignals.QC_FAIL, row.getQcStatus());
                assertTrue("a recorded QC failure is not clear", !clear);
            }
        }
    }

    @Test
    public void bulkRelease_whenTheFlagIsOff_returns403AndReleasesNothing() throws Exception {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR, "false");

        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("bulkReleaseDisabled"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(CLEAR_ID).getStatusId());
    }

    @Test
    public void aClearRowHeldByAFailedControlLeavesTheClearLaneAndIsNotBulkReleased() throws Exception {
        QcHoldFixture.holdByAFailedControl(jdbcTemplate, CLEAR_ID);

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='" + CLEAR_ID + "')].qcHold").value(true))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='" + CLEAR_ID + "')].qcStatus").value("FAIL"))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='" + CLEAR_ID + "')].clear").value(false));
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(0))
                .andExpect(jsonPath("$.skipped[0].analysisId").value(CLEAR_ID))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(CLEAR_ID).getStatusId());
    }

    private long runOfTheClearRow(String controlVerdict, String decision) {
        long runId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.result_run (id, source, state, opened_at, last_activity_at)"
                + " VALUES (?, 'ANALYZER', 'OPEN', now(), now())", runId);
        jdbcTemplate.update("UPDATE clinlims.result SET run_id = ? WHERE analysis_id = ?::numeric", runId, CLEAR_ID);
        if (controlVerdict != null) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.qc_result (id, test_id, run_date_time, sys_user_id, source,"
                            + " result_value, expected_value, uncertainty, run_id, run_verdict, verdict_source) VALUES"
                            + " (?, 1, now(), 1, 'ASTM', ?, 100, 5, ?, ?, 'COMPUTED')",
                    "ogc1200-s6-" + runId, "FAIL".equals(controlVerdict) ? 120 : 102, runId, controlVerdict);
        }
        if (decision != null) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.result_run_test_disposition (id, run_id, test_id, action, reason,"
                            + " sys_user_id, decided_at) VALUES (?, ?, 1, ?, 'Checked against a second run', 1, now())",
                    runId, runId, decision);
        }
        return runId;
    }

    @Test
    public void aResultAcceptedDespiteItsRunsFailedControlReadsQcFailedAndIsNotBulkReleased() throws Exception {
        long runId = runOfTheClearRow("FAIL", "ACCEPT_DESPITE");
        String row = "$.resultList[?(@.analysisId=='" + CLEAR_ID + "')]";

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath(row + ".qcHold").value(false))
                .andExpect(jsonPath(row + ".nceOpen").value(false)).andExpect(jsonPath(row + ".qcStatus").value("FAIL"))
                .andExpect(jsonPath(row + ".clear").value(false))
                .andExpect(jsonPath(row + ".runQc.runId").value((int) runId))
                .andExpect(jsonPath(row + ".runQc.runLabel").value("RUN-" + runId))
                .andExpect(jsonPath(row + ".runQc.verdict").value("FAIL"))
                .andExpect(jsonPath(row + ".runQc.decision").value("ACCEPT_DESPITE"))
                .andExpect(jsonPath(row + ".runQc.reason").value("Checked against a second run"))
                .andExpect(jsonPath(row + ".runQc.controls[0].observed").value("120"))
                .andExpect(jsonPath(row + ".runQc.controls[0].verdict").value("FAIL"))
                .andExpect(jsonPath(row + ".runQc.controls[0].verdictSource").value("COMPUTED"));
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(0))
                .andExpect(jsonPath("$.skipped[0].analysisId").value(CLEAR_ID))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(CLEAR_ID).getStatusId());
    }

    private void withQcFailBlocking(String value, org.junit.function.ThrowingRunnable check) throws Throwable {
        String before = ConfigurationProperties.getInstance().getPropertyValue(Property.QC_FAIL_BLOCKS_VALIDATION);
        ConfigurationProperties.getInstance().setPropertyValue(Property.QC_FAIL_BLOCKS_VALIDATION, value);
        try {
            check.run();
        } finally {
            ConfigurationProperties.getInstance().setPropertyValue(Property.QC_FAIL_BLOCKS_VALIDATION,
                    before == null ? "false" : before);
        }
    }

    @Test
    public void aResultItsRunHoldsIsMarkedUnreleasableWhateverTheSiteSays() throws Throwable {
        runOfTheClearRow("FAIL", null);
        String row = "$.resultList[?(@.analysisId=='" + CLEAR_ID + "')]";

        withQcFailBlocking("false", () -> mockMvc
                .perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                        .session(session))
                .andExpect(status().isOk()).andExpect(jsonPath(row + ".qcHold").value(true))
                .andExpect(jsonPath(row + ".qcHoldBlocksRelease").value(true))
                .andExpect(jsonPath(row + ".qcStatus").value("FAIL")));
    }

    @Test
    public void aResultAnOpenQcNonConformityHoldsIsUnreleasableOnlyWhereTheSiteBlocksOnQc() throws Throwable {
        QcHoldFixture.holdByAFailedControl(jdbcTemplate, CLEAR_ID);
        String row = "$.resultList[?(@.analysisId=='" + CLEAR_ID + "')]";

        withQcFailBlocking("false", () -> mockMvc
                .perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                        .session(session))
                .andExpect(status().isOk()).andExpect(jsonPath(row + ".qcHold").value(true))
                .andExpect(jsonPath(row + ".qcHoldBlocksRelease").value(false)));
        withQcFailBlocking("true",
                () -> mockMvc
                        .perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION)
                                .param("doRange", "false").session(session))
                        .andExpect(status().isOk()).andExpect(jsonPath(row + ".qcHoldBlocksRelease").value(true)));
    }

    @Test
    public void aResultFromARunWhoseControlPassedReadsQcPassedAndStaysClear() throws Exception {
        runOfTheClearRow("PASS", null);
        String row = "$.resultList[?(@.analysisId=='" + CLEAR_ID + "')]";

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath(row + ".qcStatus").value("PASS"))
                .andExpect(jsonPath(row + ".clear").value(true))
                .andExpect(jsonPath(row + ".runQc.verdict").value("PASS"))
                .andExpect(jsonPath(row + ".runQc.controls[0].observed").value("102"));
    }

    @Test
    public void aResultFromARunWithNoControlKeepsItsQcSlotEmptyAndItsRun() throws Exception {
        long runId = runOfTheClearRow(null, null);
        String row = "$.resultList[?(@.analysisId=='" + CLEAR_ID + "')]";

        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath(row + ".qcStatus").value("UNKNOWN"))
                .andExpect(jsonPath(row + ".clear").value(true))
                .andExpect(jsonPath(row + ".runQc.runLabel").value("RUN-" + runId))
                .andExpect(jsonPath(row + ".runQc.verdict").value("NOT_REQUIRED"));
    }

    @Test
    public void bulkRelease_releasesOnlyTheServerSideClearRowsAndReportsTheRest() throws Exception {
        mockMvc.perform(
                post("/rest/AccessionValidation/release-clear").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(rowJson(CLEAR_ID, "Batch reviewed", "E"), rowJson(ABNORMAL_ID, "", ""),
                                rowJson("999999", "", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(1))
                .andExpect(jsonPath("$.released[0]").value(CLEAR_ID)).andExpect(jsonPath("$.skipped.length()").value(2))
                .andExpect(jsonPath("$.skipped[0].analysisId").value(ABNORMAL_ID))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"))
                .andExpect(jsonPath("$.skipped[1].analysisId").value("999999"))
                .andExpect(jsonPath("$.skipped[1].reason").value("notFound"));
        entityManager.flush();
        entityManager.clear();

        Analysis released = analysisService.get(CLEAR_ID);
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), released.getStatusId());
        assertNotNull("release must stamp released_date", released.getReleasedDate());

        Analysis abnormal = analysisService.get(ABNORMAL_ID);
        assertEquals("an abnormal row is never released in bulk",
                statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), abnormal.getStatusId());
        assertNull(abnormal.getReleasedDate());

        List<Map<String, Object>> notes = jdbcTemplate.queryForList(
                "SELECT note_type, text FROM clinlims.note WHERE reference_id = ? AND subject = ?",
                Integer.valueOf(CLEAR_ID), "Result Note (Validation)");
        assertEquals(1, notes.size());
        assertEquals("E", notes.get(0).get("note_type"));
        assertEquals("Batch reviewed", notes.get(0).get("text"));
    }

    // The fixture has no completed order status. Keep one analysis outside the
    // batch.
    private void keepOrderOpen() {
        jdbcTemplate.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, revision,"
                + " status_id, started_date, lastupdated, analysis_type, is_reportable)"
                + " VALUES (106, 100, 1, 1, 0, 2, now(), now(), 'MANUAL', 'Y')");
    }

    private Long batchSignature() {
        return jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id,"
                + " signer_name_printed, signature_meaning, signed_at, record_type, record_id, session_signing_sequence,"
                + " auth_method) VALUES (nextval('clinlims.electronic_signature_seq'), 1, 'Signer',"
                + " 'VALIDATED_AND_RELEASED', now(), 'VALIDATION_BATCH', 100, 1, 'LOCAL') RETURNING id", Long.class);
    }

    // Put all three fixture rows on one accession without a QC hold. Only the
    // numeric interpretation should distinguish the two bounds from the exact
    // value.
    private String comparatorBatch() {
        entityManager.find(ResultLimit.class, "1").setLowNormal(10d);
        analysisService.get("104").setSampleItem(analysisService.get("100").getSampleItem());
        entityManager.find(Result.class, "104").setQcEvaluation(null);
        entityManager.find(Result.class, "102").setValue("<10");
        entityManager.find(Result.class, "100").setValue("15");
        entityManager.find(Result.class, "104").setValue(">20");
        entityManager.flush();
        entityManager.clear();
        return requestBody(rowJson("102", "", ""), rowJson("100", "", ""), rowJson("104", "", ""));
    }

    @Test
    public void comparatorQueuePreservesBothBoundsAndClearsOnlyTheExactValue() throws Exception {
        comparatorBatch();
        mockMvc.perform(get("/rest/AccessionValidation").param("accessionNumber", ACCESSION).param("doRange", "false")
                .session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.resultList.length()").value(3))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='102')].result").value("<10"))
                .andExpect(jsonPath("$.resultList[?(@.analysisId=='104')].result").value(">20"))
                .andExpect(jsonPath("$.resultList[?(@.normal==true)].analysisId").value("100"))
                .andExpect(jsonPath("$.resultList[?(@.clear==true)].analysisId").value("100"));
    }

    @Test
    public void comparatorBatchReleasesAndLinksOnlyTheExactValueToTheSignature() throws Exception {
        keepOrderOpen();
        String body = comparatorBatch();
        Long signatureId = batchSignature();
        body = body.substring(0, body.length() - 1) + ",\"signatureId\":" + signatureId + "}";
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.released.length()").value(1)).andExpect(jsonPath("$.released[0]").value("100"))
                .andExpect(jsonPath("$.skipped.length()").value(2))
                .andExpect(jsonPath("$.skipped[0].analysisId").value("102"))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"))
                .andExpect(jsonPath("$.skipped[1].analysisId").value("104"))
                .andExpect(jsonPath("$.skipped[1].reason").value("notClear"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), analysisService.get("100").getStatusId());
        assertNotNull(analysisService.get("100").getReleasedDate());
        assertComparatorsStillInReview();
        assertEquals(List.of(100),
                entityManager.createQuery(
                        "select r.analysisId from ElectronicSignatureResult r where r.electronicSignatureId = :id",
                        Integer.class).setParameter("id", signatureId).getResultList());
    }

    private void assertComparatorsStillInReview() {
        for (String id : List.of("102", "104")) {
            assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                    analysisService.get(id).getStatusId());
            assertNull(analysisService.get(id).getReleasedDate());
        }
        assertEquals("<10", entityManager.find(Result.class, "102").getEnteredValue());
        assertEquals(">20", entityManager.find(Result.class, "104").getEnteredValue());
    }

    @Test
    public void comparatorBatchSignsOnlyTheExactValue() throws Exception {
        withTwoReviews(() -> {
            mockMvc.perform(post("/rest/AccessionValidation/sign-clear").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content(comparatorBatch())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.signed.length()").value(1)).andExpect(jsonPath("$.signed[0]").value("100"))
                    .andExpect(jsonPath("$.skipped.length()").value(2))
                    .andExpect(jsonPath("$.skipped[0].analysisId").value("102"))
                    .andExpect(jsonPath("$.skipped[0].reason").value("notClear"))
                    .andExpect(jsonPath("$.skipped[1].analysisId").value("104"))
                    .andExpect(jsonPath("$.skipped[1].reason").value("notClear"));
            entityManager.flush();
            entityManager.clear();
            assertEquals(1, signOffsOf("100").size());
            assertEquals(0, signOffsOf("102").size());
            assertEquals(0, signOffsOf("104").size());
            assertComparatorsStillInReview();
        });
    }

    /**
     * OGC-1754: both clear results are released under one signature, and each is
     * recorded against it. A third result stays unreleased so the order is not
     * finished: the fixture holds no order status for that.
     */
    @Test
    public void bulkRelease_recordsEveryResultItReleasesUnderItsSignature() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '10.5' WHERE id = 102");
        keepOrderOpen();
        Long signatureId = batchSignature();

        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accessionNumber\":\"" + ACCESSION + "\",\"doRange\":false,\"signatureId\":" + signatureId
                        + ",\"rows\":[" + rowJson(CLEAR_ID, "", "") + "," + rowJson(ABNORMAL_ID, "", "") + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(2));

        assertEquals(List.of(100, 102),
                jdbcTemplate.queryForList(
                        "SELECT analysis_id FROM clinlims.electronic_signature_result"
                                + " WHERE electronic_signature_id = ? ORDER BY analysis_id",
                        Integer.class, signatureId));
    }

    /**
     * A signature given for other results (here a batch whose record is not among
     * the rows asked for) still lets the release through, as before, but records
     * nothing under it (OGC-1754 review).
     */
    @Test
    public void bulkRelease_aSignatureGivenForOtherResultsRecordsNothing() throws Exception {
        Long signatureId = jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id,"
                + " signer_name_printed, signature_meaning, signed_at, record_type, record_id, session_signing_sequence,"
                + " auth_method) VALUES (nextval('clinlims.electronic_signature_seq'), 1, 'Signer',"
                + " 'VALIDATED_AND_RELEASED', now(), 'VALIDATION_BATCH', 102, 1, 'LOCAL') RETURNING id", Long.class);

        mockMvc.perform(
                post("/rest/AccessionValidation/release-clear").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessionNumber\":\"" + ACCESSION + "\",\"doRange\":false,\"signatureId\":"
                                + signatureId + ",\"rows\":[" + rowJson(CLEAR_ID, "", "") + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released[0]").value(CLEAR_ID));

        assertEquals(0,
                (int) jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM clinlims.electronic_signature_result WHERE electronic_signature_id = ?",
                        Integer.class, signatureId));
    }

    /**
     * The batch is signed on the page's first clear row; when the server skips that
     * row (released from another page, or no longer clear), the signature still
     * records the results it did release, because it is bound to the rows the page
     * asked for, not to the ones released (OGC-1754 review).
     */
    @Test
    public void bulkRelease_aBatchWhoseFirstRowIsSkippedRecordsTheResultsItReleased() throws Exception {
        Long signatureId = jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id,"
                + " signer_name_printed, signature_meaning, signed_at, record_type, record_id, session_signing_sequence,"
                + " auth_method) VALUES (nextval('clinlims.electronic_signature_seq'), 1, 'Signer',"
                + " 'VALIDATED_AND_RELEASED', now(), 'VALIDATION_BATCH', 102, 1, 'LOCAL') RETURNING id", Long.class);

        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accessionNumber\":\"" + ACCESSION + "\",\"doRange\":false,\"signatureId\":" + signatureId
                        + ",\"rows\":[" + rowJson(ABNORMAL_ID, "", "") + "," + rowJson(CLEAR_ID, "", "") + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(1))
                .andExpect(jsonPath("$.released[0]").value(CLEAR_ID))
                .andExpect(jsonPath("$.skipped[0].analysisId").value(ABNORMAL_ID));

        assertEquals(List.of(100), jdbcTemplate.queryForList(
                "SELECT analysis_id FROM clinlims.electronic_signature_result" + " WHERE electronic_signature_id = ?",
                Integer.class, signatureId));
    }

    @Test
    public void bulkRelease_theReleasedRowsAreNotListedAsAutoValidated() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released[0]").value(CLEAR_ID));
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), analysisService.get(CLEAR_ID).getStatusId());

        mockMvc.perform(
                get("/rest/AccessionValidation/auto-validated").param("accessionNumber", ACCESSION).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    public void bulkRelease_withOnlyNonClearRowsRequested_releasesNothing() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(ABNORMAL_ID, "", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(0))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"));
        entityManager.flush();
        entityManager.clear();

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(ABNORMAL_ID).getStatusId());
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(CLEAR_ID).getStatusId());
    }

    @Test
    public void bulkRelease_neverReleasesARowWithARecordedQcFailure() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"accessionNumber\":\"" + QC_FAILED_ACCESSION + "\",\"doRange\":false,\"rows\":["
                        + "{\"analysisId\":\"" + QC_FAILED_ID + "\",\"accessionNumber\":\"" + QC_FAILED_ACCESSION
                        + "\",\"note\":\"\",\"noteVisibility\":\"\",\"noteContext\":\"VALIDATION\"}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(0))
                .andExpect(jsonPath("$.skipped[0].analysisId").value(QC_FAILED_ID))
                .andExpect(jsonPath("$.skipped[0].reason").value("notClear"));

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                analysisService.get(QC_FAILED_ID).getStatusId());
    }

    @Test
    public void bulkRelease_withoutRows_returns400() throws Exception {
        mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"accessionNumber\":\"" + ACCESSION + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("noRows"));
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    public void withSequentialSignOffOnlyRowsAtTheirLastLevelAreBulkReleased() throws Exception {
        org.openelisglobal.validationpolicy.service.ValidationPolicyService policies = org.openelisglobal.spring.util.SpringContext
                .getBean(org.openelisglobal.validationpolicy.service.ValidationPolicyService.class);
        ConfigurationProperties configuration = ConfigurationProperties.getInstance();
        String flagBefore = configuration.getPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION);
        try {
            configuration.setPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION, "true");
            policies.saveLabWideDefault(
                    new org.openelisglobal.validationpolicy.form.ValidationPolicyForm("NEEDS_REVIEW", 2, null), "1");
            entityManager.flush();
            entityManager.clear();

            mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.released.length()").value(0))
                    .andExpect(jsonPath("$.skipped[0].reason").value("earlierLevel"));
            entityManager.flush();
            entityManager.clear();
            assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                    analysisService.get(CLEAR_ID).getStatusId());

            policies.saveLabWideDefault(
                    new org.openelisglobal.validationpolicy.form.ValidationPolicyForm("NEEDS_REVIEW", 1, null), "1");
            entityManager.flush();
            entityManager.clear();
            mockMvc.perform(post("/rest/AccessionValidation/release-clear").session(session)
                    .contentType(MediaType.APPLICATION_JSON).content(requestBody(rowJson(CLEAR_ID, "", ""))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.released[0]").value(CLEAR_ID));
            entityManager.flush();
            entityManager.clear();
            assertEquals(statusService.getStatusID(AnalysisStatus.Finalized),
                    analysisService.get(CLEAR_ID).getStatusId());
            List<Map<String, Object>> signOffs = jdbcTemplate
                    .queryForList("SELECT level, review_levels, signer_id FROM clinlims.analysis_review_sign_off"
                            + " WHERE analysis_id = ?", Integer.valueOf(CLEAR_ID));
            assertEquals("the release records its one sign-off", 1, signOffs.size());
            assertEquals(1, ((Number) signOffs.get(0).get("review_levels")).intValue());
        } finally {
            configuration.setPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION,
                    flagBefore == null ? "false" : flagBefore);
        }
    }

    @Test
    public void signClear_signsTheNextLevelOfEveryClearRowAndLeavesThemInReview() throws Exception {
        withTwoReviews(() -> {
            mockMvc.perform(post("/rest/AccessionValidation/sign-clear").session(session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(requestBody(rowJson(CLEAR_ID, "Looks fine", "I"), rowJson(ABNORMAL_ID, "", ""))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.signed[0]").value(CLEAR_ID))
                    .andExpect(jsonPath("$.signed.length()").value(1))
                    .andExpect(jsonPath("$.skipped[0].analysisId").value(ABNORMAL_ID))
                    .andExpect(jsonPath("$.skipped[0].reason").value("notClear"));
            entityManager.flush();
            entityManager.clear();
            assertEquals("level 1 of 2 keeps the result in review",
                    statusService.getStatusID(AnalysisStatus.TechnicalAcceptance),
                    analysisService.get(CLEAR_ID).getStatusId());
            List<Map<String, Object>> signOffs = signOffsOf(CLEAR_ID);
            assertEquals(1, signOffs.size());
            assertEquals(1, ((Number) signOffs.get(0).get("level")).intValue());
            assertEquals(1, ((Number) signOffs.get(0).get("signer_id")).intValue());
            assertEquals(0, signOffsOf(ABNORMAL_ID).size());
            assertEquals(1,
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM clinlims.note WHERE reference_id = ?" + " AND text = 'Looks fine'",
                            Integer.class, Integer.valueOf(CLEAR_ID)).intValue());
        });
    }

    @Test
    public void signClear_skipsARowThePersonAlreadySignedAndARowAtItsLastLevel() throws Exception {
        withTwoReviews(() -> {
            signClear(null).andExpect(status().isOk()).andExpect(jsonPath("$.signed[0]").value(CLEAR_ID));
            signClear(null).andExpect(status().isOk()).andExpect(jsonPath("$.signed.length()").value(0))
                    .andExpect(jsonPath("$.skipped[0].reason").value("alreadySigned"));

            jdbcTemplate.update("DELETE FROM clinlims.analysis_review_sign_off WHERE analysis_id = ?",
                    Integer.valueOf(CLEAR_ID));
            jdbcTemplate.update("DELETE FROM clinlims.analysis_review_plan WHERE analysis_id = ?",
                    Integer.valueOf(CLEAR_ID));
            policies().saveLabWideDefault(
                    new org.openelisglobal.validationpolicy.form.ValidationPolicyForm("NEEDS_REVIEW", 1, null), "1");
            entityManager.flush();
            entityManager.clear();
            signClear(null).andExpect(status().isOk()).andExpect(jsonPath("$.signed.length()").value(0))
                    .andExpect(jsonPath("$.skipped[0].reason").value("finalLevel"));
        });
    }

    @Test
    public void signClear_skipsARowAnotherValidatorStartedSigningAtTheSameMoment() throws Exception {
        withTwoReviews(() -> {
            Object reviewService = org.springframework.test.util.AopTestUtils
                    .getTargetObject(org.openelisglobal.spring.util.SpringContext
                            .getBean(org.openelisglobal.validationpolicy.service.AnalysisReviewService.class));
            org.openelisglobal.validationpolicy.dao.AnalysisReviewPlanDAO dao = (org.openelisglobal.validationpolicy.dao.AnalysisReviewPlanDAO) org.springframework.test.util.ReflectionTestUtils
                    .getField(reviewService, "planDAO");
            Object planWrittenByTheOther = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { org.openelisglobal.validationpolicy.dao.AnalysisReviewPlanDAO.class },
                    (proxy, method, args) -> {
                        if ("get".equals(method.getName())) {
                            return java.util.Optional.empty();
                        }
                        if ("insert".equals(method.getName())) {
                            throw new org.hibernate.exception.ConstraintViolationException(
                                    "could not execute statement",
                                    new java.sql.SQLException("ERROR: duplicate key value violates unique"
                                            + " constraint \"pk_analysis_review_plan\""),
                                    "pk_analysis_review_plan");
                        }
                        try {
                            return method.invoke(dao, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
            org.springframework.test.util.ReflectionTestUtils.setField(reviewService, "planDAO", planWrittenByTheOther);
            try {
                signClear(null).andExpect(status().isOk()).andExpect(jsonPath("$.signed.length()").value(0))
                        .andExpect(jsonPath("$.skipped[0].analysisId").value(CLEAR_ID))
                        .andExpect(jsonPath("$.skipped[0].reason").value("levelAlreadySigned"));
            } finally {
                org.springframework.test.util.ReflectionTestUtils.setField(reviewService, "planDAO", dao);
            }
        });
    }

    @Test
    public void signClear_skipsARowAnotherValidatorChangedAtTheSameMoment() throws Exception {
        withTwoReviews(() -> {
            Object reviewService = org.springframework.test.util.AopTestUtils
                    .getTargetObject(org.openelisglobal.spring.util.SpringContext
                            .getBean(org.openelisglobal.validationpolicy.service.AnalysisReviewService.class));
            Object realAnalysisService = org.springframework.test.util.ReflectionTestUtils.getField(reviewService,
                    "analysisService");
            Object updatedByTheOther = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { AnalysisService.class }, (proxy, method, args) -> {
                        if ("update".equals(method.getName())) {
                            throw new org.hibernate.StaleObjectStateException(Analysis.class.getName(), CLEAR_ID);
                        }
                        try {
                            return method.invoke(realAnalysisService, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
            org.springframework.test.util.ReflectionTestUtils.setField(reviewService, "analysisService",
                    updatedByTheOther);
            try {
                signClear(null).andExpect(status().isOk()).andExpect(jsonPath("$.signed.length()").value(0))
                        .andExpect(jsonPath("$.skipped[0].analysisId").value(CLEAR_ID))
                        .andExpect(jsonPath("$.skipped[0].reason").value("stale"));
            } finally {
                org.springframework.test.util.ReflectionTestUtils.setField(reviewService, "analysisService",
                        realAnalysisService);
            }
        });
    }

    @Test
    public void signClear_refusesASignatureThatDoesNotMeanReviewedAndSignsNothing() throws Exception {
        withTwoReviews(() -> {
            Long releaseSignature = jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id,"
                    + " signer_id, signer_name_printed, signature_meaning, signed_at, record_type, record_id,"
                    + " session_signing_sequence, auth_method) VALUES (nextval('clinlims.electronic_signature_seq'),"
                    + " 1, 'Signer', 'VALIDATED_AND_RELEASED', now(), 'VALIDATION_BATCH', 100, 1, 'LOCAL')"
                    + " RETURNING id", Long.class);
            signClear(releaseSignature).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("signatureMismatch"));
            assertEquals(0, signOffsOf(CLEAR_ID).size());
        });
    }

    @Test
    public void signClear_withoutSequentialSignOff_isRefused() throws Exception {
        signClear(null).andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("sequentialSignOffOff"));
        assertEquals(0, signOffsOf(CLEAR_ID).size());
    }

    @Test
    public void signClear_whenBulkActionsAreOff_returns403() throws Exception {
        withTwoReviews(() -> {
            ConfigurationProperties.getInstance().setPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR, "false");
            signClear(null).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("bulkReleaseDisabled"));
        });
    }

    private interface Steps {
        void run() throws Exception;
    }

    private void withTwoReviews(Steps steps) throws Exception {
        ConfigurationProperties configuration = ConfigurationProperties.getInstance();
        String flagBefore = configuration.getPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION);
        try {
            configuration.setPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION, "true");
            policies().saveLabWideDefault(
                    new org.openelisglobal.validationpolicy.form.ValidationPolicyForm("NEEDS_REVIEW", 2, null), "1");
            entityManager.flush();
            entityManager.clear();
            steps.run();
        } finally {
            configuration.setPropertyValue(Property.USE_MULTI_LEVEL_VALIDATION,
                    flagBefore == null ? "false" : flagBefore);
        }
    }

    private org.openelisglobal.validationpolicy.service.ValidationPolicyService policies() {
        return org.openelisglobal.spring.util.SpringContext
                .getBean(org.openelisglobal.validationpolicy.service.ValidationPolicyService.class);
    }

    private org.springframework.test.web.servlet.ResultActions signClear(Long signatureId) throws Exception {
        String body = requestBody(rowJson(CLEAR_ID, "", ""));
        if (signatureId != null) {
            body = body.substring(0, body.length() - 1) + ",\"signatureId\":" + signatureId + "}";
        }
        return mockMvc.perform(post("/rest/AccessionValidation/sign-clear").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private List<Map<String, Object>> signOffsOf(String analysisId) {
        return jdbcTemplate.queryForList(
                "SELECT level, signer_id FROM clinlims.analysis_review_sign_off"
                        + " WHERE analysis_id = ? AND superseded_at IS NULL ORDER BY level",
                Integer.valueOf(analysisId));
    }
}
