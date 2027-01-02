package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.bean.QcFailureItem;
import org.openelisglobal.resultvalidation.dao.ValidationQcAcknowledgmentDAO;
import org.openelisglobal.resultvalidation.exception.QcAcknowledgmentRequiredException;
import org.openelisglobal.resultvalidation.service.ResultValidationService;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.resultvalidation.valueholder.ValidationQcAcknowledgment;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the S-08 FR-04 validation QC acknowledgment flow: the
 * failure list lookup, the ack persistence DAO chain, and the service-level
 * release gate in {@link ResultValidationService#persistdata}.
 *
 * <p>
 * Fixture: {@code testdata/validation-qc-ack.xml} seeds one accession with a
 * client analysis (id=100) in TechnicalAcceptance and a BLANK QC analysis
 * (id=101) whose Result is pre-stamped {@code qc_evaluation=FAIL}.
 */
@Transactional
public class AccessionValidationQcAckTest extends BaseWebContextSensitiveTest {

    @PersistenceContext
    private EntityManager entityManager;

    private static final String ACCESSION = "VAL-QC-ACK-001";
    private static final String CLIENT_ANALYSIS_ID = "100";
    private static final String QC_ANALYSIS_ID = "101";
    private static final String CANCELLED_QC_ANALYSIS_ID = "102";

    @Autowired
    private ResultsValidationUtility validationUtility;

    @Autowired
    private ResultValidationService resultValidationService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ValidationQcAcknowledgmentDAO qcAckDAO;

    @Autowired
    private IStatusService statusService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/validation-qc-ack.xml");
        // The fixture CLEAN_INSERTs system_user with only testUser, wiping the
        // baseline admin row the base-class principal resolves to.
        authenticateAs("testUser");
        assertNotNull("SAMPLE_QAEVENT must be provided by the database migrations",
                referenceTablesService.getReferenceTableByName("SAMPLE_QAEVENT"));
    }

    @Test
    public void findUnacknowledgedQcFailures_returnsTheFailedBlank() {
        List<QcFailureItem> failures = validationUtility.findUnacknowledgedQcFailuresForAccessions(List.of(ACCESSION));
        assertEquals(1, failures.size());
        QcFailureItem item = failures.get(0);
        assertEquals(QC_ANALYSIS_ID, item.getAnalysisId());
        assertEquals(ACCESSION, item.getAccessionNumber());
        assertEquals("BLANK", item.getQcType());
        assertEquals("0.8", item.getResultValue());
        assertEquals("Result = 0.8 (threshold 0.5)", item.getQcEvaluationDetail());
    }

    @Test
    public void findUnacknowledgedQcFailures_unknownAccession_returnsEmpty() {
        assertTrue(validationUtility.findUnacknowledgedQcFailuresForAccessions(List.of("DOES-NOT-EXIST")).isEmpty());
    }

    @Test
    public void findUnacknowledgedQcFailures_leavesOutAnAcknowledgedFailure() {
        ValidationQcAcknowledgment ack = new ValidationQcAcknowledgment();
        ack.setAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        ack.setAcknowledgedBy(1);
        ack.setAcknowledgedAt(new Timestamp(System.currentTimeMillis()));
        ack.setJustification("Reviewed");
        resultValidationService.persistQcAcknowledgment(ack);
        entityManager.flush();
        entityManager.clear();

        assertTrue(validationUtility.findUnacknowledgedQcFailuresForAccessions(List.of(ACCESSION)).isEmpty());
    }

    @Test
    public void getValidationAnalysisBySample_excludesQcAnalyses() {
        // This is the path the controller uses when doRange=false. It must
        // exclude QC analyses — they don't need per-row validation.
        Sample sample = sampleService.getSampleByAccessionNumber(ACCESSION);
        assertNotNull(sample);
        java.util.List<org.openelisglobal.resultvalidation.bean.AnalysisItem> rows = validationUtility
                .getValidationAnalysisBySample(sample);
        assertEquals("Only the client analysis should appear; the failed BLANK is filtered out", 1, rows.size());
        assertEquals(CLIENT_ANALYSIS_ID, rows.get(0).getAnalysisId());
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.sample.service.SampleService sampleService;

    @Test
    public void persistdata_withoutAck_throwsQcAcknowledgmentRequiredException() {
        Analysis clientAnalysis = analysisService.get(CLIENT_ANALYSIS_ID);
        entityManager.detach(clientAnalysis);
        assertNotNull(clientAnalysis);

        // Simulate the validation controller's transition to Finalized for the
        // client analysis. The gate must block this because the batch's BLANK QC
        // has a failure without an acknowledgment row.
        String finalizedStatusId = statusService.getStatusID(AnalysisStatus.Finalized);
        assertNotNull("Finalized status must be seeded in the fixture", finalizedStatusId);
        assertTrue("Finalized status must not be the missing-status sentinel", !"-1".equals(finalizedStatusId));
        clientAnalysis.setStatusId(finalizedStatusId);

        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(clientAnalysis);

        try {
            resultValidationService.persistdata(Collections.emptyList(), analysisUpdateList, new ArrayList<Result>(),
                    new ArrayList<AnalysisItem>(), new ArrayList<Sample>(), new ArrayList<Note>(), null,
                    Collections.emptyList(), "1");
            fail("Expected QcAcknowledgmentRequiredException because the QC BLANK has no ack row");
        } catch (QcAcknowledgmentRequiredException expected) {
            assertTrue("Exception message should reference the unacknowledged analysis id",
                    expected.getMessage().contains(QC_ANALYSIS_ID));
        }
    }

    @Test
    public void persistdata_withAck_doesNotThrow() {
        // Seed the ack row that the gate expects.
        ValidationQcAcknowledgment ack = new ValidationQcAcknowledgment();
        ack.setAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        ack.setAcknowledgedBy(1);
        ack.setAcknowledgedAt(new Timestamp(System.currentTimeMillis()));
        ack.setJustification("Reviewed — repeat passed");
        resultValidationService.persistQcAcknowledgment(ack);
        entityManager.flush();
        entityManager.clear();

        // Confirm round-trip.
        List<ValidationQcAcknowledgment> persisted = qcAckDAO.findByAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        assertEquals(1, persisted.size());
        assertEquals("Reviewed — repeat passed", persisted.get(0).getJustification());

        // Now the gate should let the release through.
        Analysis clientAnalysis = analysisService.get(CLIENT_ANALYSIS_ID);
        entityManager.detach(clientAnalysis);
        clientAnalysis.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(clientAnalysis);

        // The acknowledged release must persist the client's status.
        try {
            resultValidationService.persistdata(Collections.emptyList(), analysisUpdateList, new ArrayList<Result>(),
                    new ArrayList<AnalysisItem>(), new ArrayList<Sample>(), new ArrayList<Note>(), null,
                    Collections.emptyList(), "1");
        } catch (QcAcknowledgmentRequiredException unexpected) {
            fail("Gate should pass once an ack row exists for the failed analysis");
        }
        entityManager.flush();
        entityManager.clear();
        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized),
                analysisService.get(CLIENT_ANALYSIS_ID).getStatusId());
    }

    @Test
    public void persistdata_release_transitionsQcAnalysesToFinalizedWithNullReleasedDate() {
        // Seed the ack so the gate passes.
        ValidationQcAcknowledgment ack = new ValidationQcAcknowledgment();
        ack.setAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        ack.setAcknowledgedBy(1);
        ack.setAcknowledgedAt(new Timestamp(System.currentTimeMillis()));
        ack.setJustification("ack");
        resultValidationService.persistQcAcknowledgment(ack);
        entityManager.flush();
        entityManager.clear();

        String finalizedId = statusService.getStatusID(AnalysisStatus.Finalized);
        Analysis clientAnalysis = analysisService.get(CLIENT_ANALYSIS_ID);
        entityManager.detach(clientAnalysis);
        clientAnalysis.setStatusId(finalizedId);
        clientAnalysis.setReleasedDate(new Timestamp(System.currentTimeMillis()));
        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(clientAnalysis);

        resultValidationService.persistdata(Collections.emptyList(), analysisUpdateList, new ArrayList<Result>(),
                new ArrayList<AnalysisItem>(), new ArrayList<Sample>(), new ArrayList<Note>(), null,
                Collections.emptyList(), "1");
        entityManager.flush();
        entityManager.clear();

        // QC analysis must have flipped to Finalized with released_date NULL.
        Analysis qcAfter = analysisService.get(QC_ANALYSIS_ID);
        assertEquals("QC analysis should transition to Finalized", finalizedId, qcAfter.getStatusId());
        assertNull("QC analysis released_date must stay null (not a patient release)", qcAfter.getReleasedDate());

        // Client analysis released_date should remain set (we set it above).
        Analysis clientAfter = analysisService.get(CLIENT_ANALYSIS_ID);
        assertEquals(finalizedId, clientAfter.getStatusId());
        assertNotNull("Client analysis released_date must persist", clientAfter.getReleasedDate());
    }

    @Test
    public void persistdata_release_recordsTheQcAnalysisMoveToFinalizedInItsAuditTrail() {
        acknowledgeTheFailedBlankAndReleaseTheClientAnalysis();

        List<String> updates = jdbcTemplate.queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h JOIN clinlims.reference_tables r"
                        + " ON r.id = h.reference_table WHERE upper(r.name) = 'ANALYSIS' AND h.reference_id = ?"
                        + " AND h.activity = 'U'",
                String.class, Integer.valueOf(QC_ANALYSIS_ID));
        assertEquals(1, updates.size());
        assertTrue("the history keeps the status the QC analysis left: " + updates.get(0), updates.get(0).contains(
                "<statusId>" + statusService.getStatusID(AnalysisStatus.TechnicalAcceptance) + "</statusId>"));
    }

    @Test
    public void persistdata_release_leavesACancelledQcAnalysisCancelled() {
        acknowledgeTheFailedBlankAndReleaseTheClientAnalysis();

        assertEquals(statusService.getStatusID(AnalysisStatus.Canceled),
                analysisService.get(CANCELLED_QC_ANALYSIS_ID).getStatusId());
    }

    private void acknowledgeTheFailedBlankAndReleaseTheClientAnalysis() {
        ValidationQcAcknowledgment ack = new ValidationQcAcknowledgment();
        ack.setAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        ack.setAcknowledgedBy(1);
        ack.setAcknowledgedAt(new Timestamp(System.currentTimeMillis()));
        ack.setJustification("ack");
        resultValidationService.persistQcAcknowledgment(ack);
        entityManager.flush();
        entityManager.clear();

        Analysis clientAnalysis = analysisService.get(CLIENT_ANALYSIS_ID);
        entityManager.detach(clientAnalysis);
        clientAnalysis.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
        clientAnalysis.setReleasedDate(new Timestamp(System.currentTimeMillis()));
        List<Analysis> analysisUpdateList = new ArrayList<>();
        analysisUpdateList.add(clientAnalysis);
        resultValidationService.persistdata(Collections.emptyList(), analysisUpdateList, new ArrayList<Result>(),
                new ArrayList<AnalysisItem>(), new ArrayList<Sample>(), new ArrayList<Note>(), null,
                Collections.emptyList(), "1");
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    public void persistQcAcknowledgment_recordsTheSavedAcknowledgmentAndActorInHistory() {
        ValidationQcAcknowledgment ack = new ValidationQcAcknowledgment();
        ack.setAnalysisId(Integer.valueOf(QC_ANALYSIS_ID));
        ack.setAcknowledgedBy(Integer.valueOf(TEST_SYS_USER_ID));
        ack.setAcknowledgedAt(new Timestamp(System.currentTimeMillis()));
        ack.setJustification("auditable note");
        resultValidationService.persistQcAcknowledgment(ack);
        entityManager.flush();
        entityManager.clear();

        assertNotNull(ack.getId());
        var rows = historyService.getHistoryByRefIdAndRefTableId(ack.getId().toString(),
                referenceTablesService.getReferenceTableByName("validation_qc_acknowledgment").getId());
        assertEquals(1, rows.size());
        var history = rows.get(0);
        assertEquals(ack.getId().toString(), history.getReferenceId());
        assertEquals(TEST_SYS_USER_ID, history.getSysUserId());
        assertEquals("I", history.getActivity());
        assertNotNull(history.getTimestamp());
        assertEquals("auditable note", qcAckDAO.get(ack.getId()).orElseThrow().getJustification());
    }

    @Autowired
    private org.openelisglobal.history.service.HistoryService historyService;
    @Autowired
    private org.openelisglobal.referencetables.service.ReferenceTablesService referenceTablesService;
}
