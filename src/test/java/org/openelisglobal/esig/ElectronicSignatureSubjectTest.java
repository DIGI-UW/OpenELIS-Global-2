package org.openelisglobal.esig;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.esig.service.ElectronicSignatureService;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.test.service.TestServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Electronic Signature Log names what each signature was given on in words
 * (OGC-1496), not as a record type code and id. Fixture:
 * {@code testdata/validation-review-panel.xml}, analyses 100 and 102 of order
 * VAL-RP-001.
 */
@Transactional
public class ElectronicSignatureSubjectTest extends BaseWebContextSensitiveTest {

    private static final String ACCESSION = "VAL-RP-001";
    private static final long FIRST_UNUSED_ID = 900_000_000L;

    @Autowired
    private ElectronicSignatureService electronicSignatureService;
    @Autowired
    private AnalysisService analysisService;

    private String testName;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/validation-review-panel.xml");
        testName = TestServiceImpl.getUserLocalizedTestName(analysisService.get("100").getTest());
    }

    @Test
    public void aResultSignatureNamesTheTestAndLabNumber() {
        ElectronicSignature signature = signature("RESULT", 100L);

        assertEquals("Result: " + testName + " on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void aValidationSignedOffForSeveralResultsCountsThem() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        signOff(100, signature.getId());
        signOff(102, signature.getId());

        assertEquals("Validation batch: 2 results on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void aValidationSignedOffForOneResultNamesIt() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        signOff(100, signature.getId());

        assertEquals("Validation batch: " + testName + " on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void aValidationOfOneResultNamesTheTestAndLabNumber() {
        ElectronicSignature signature = signature("VALIDATION", 100L);

        assertEquals("Result validation: " + testName + " on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void aValidationWithoutSignOffsNamesOnlyTheOrderItReleasedFrom() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 102L);

        assertEquals("Validation batch on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void aBatchReleasedWithoutSignOffsCountsTheResultsItReleased() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        recordRelease(signature, "1", "100", "102");

        assertEquals("Validation batch: 2 results on " + ACCESSION, subjectOf(signature));
    }

    /**
     * With multi-level validation on, a Release all clear signs off each result at
     * its final level and also records it as released under the same signature.
     */
    @Test
    public void aBatchSignedOffAndRecordedForTheSameResultsCountsEachOnce() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        signOff(100, signature.getId());
        signOff(102, signature.getId());
        recordRelease(signature, "1", "100", "102");

        assertEquals("Validation batch: 2 results on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void eachResultOfABatchFindsTheSignatureThatReleasedIt() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        recordRelease(signature, "1", "100", "102");

        assertEquals(List.of(signature.getId()), validationSignatureIds(102L));
        assertEquals(List.of(signature.getId()), validationSignatureIds(100L));
    }

    @Test
    public void theSearchFindsABatchByAResultItReleased() {
        ElectronicSignature batch = signature("VALIDATION_BATCH", 999_999L);
        recordRelease(batch, "1", "102");

        assertTrue(search(ACCESSION.toLowerCase()).contains(batch.getId()));
        assertTrue(search(testName).contains(batch.getId()));
    }

    /**
     * A batch signature that recorded one release records no other, even sent with
     * its own record among the rows: the page signs afresh for every release
     * (OGC-1754 review).
     */
    @Test
    public void aSignatureThatRecordedAReleaseRecordsNoOther() {
        ElectronicSignature signature = signature("VALIDATION_BATCH", 100L);
        recordRelease(signature, "1", "100");
        recordRelease(signature, "1", "100", "102");

        assertEquals(1, released(signature));
        assertTrue(validationSignatureIds(102L).isEmpty());
        assertEquals("Validation batch: " + testName + " on " + ACCESSION, subjectOf(signature));
    }

    @Test
    public void onlyTheSignersOwnReleaseSignatureRecordsResults() {
        ElectronicSignature someoneElses = signature("VALIDATION_BATCH", 100L);
        recordRelease(someoneElses, "2", "102");
        ElectronicSignature review = signature("VALIDATION_BATCH", 100L, "REVIEWED");
        recordRelease(review, "1", "102");
        ElectronicSignature result = signature("RESULT", 100L);
        recordRelease(result, "1", "102");

        assertEquals(0, released(someoneElses) + released(review) + released(result));
        assertTrue(validationSignatureIds(102L).isEmpty());
    }

    /**
     * A second tab released the batch's first row on its own, so the batch released
     * only the other result: the log names that one, and the first row neither
     * finds the batch nor is found by it.
     */
    @Test
    public void aBatchThatSkippedItsRecordIsKnownByTheResultItReleased() {
        String copper = secondTestOn102();
        ElectronicSignature batch = signature("VALIDATION_BATCH", 100L);
        recordRequest(batch, "1", List.of("100", "102"), List.of("102"));

        assertEquals("Validation batch: " + copper + " on " + ACCESSION, subjectOf(batch));
        assertEquals(List.of(batch.getId()), validationSignatureIds(102L));
        assertTrue(validationSignatureIds(100L).isEmpty());
        assertTrue(search(copper).contains(batch.getId()));
        assertFalse(search(testName).contains(batch.getId()));
    }

    @Test
    public void aSignatureGivenForAnotherReleaseRecordsNothing() {
        ElectronicSignature batch = signature("VALIDATION_BATCH", 100L);
        recordRequest(batch, "1", List.of("102"), List.of("102"));
        ElectronicSignature single = signature("VALIDATION", 102L);
        recordRelease(single, "1", "102");

        assertEquals(0, released(batch) + released(single));
        assertEquals("Validation batch on " + ACCESSION, subjectOf(batch));
    }

    /**
     * The analyst is the latest author or modifier whose save of the result
     * committed: a newer signature whose save was refused, a rejection, a batch
     * type and another result's entry do not count.
     */
    @Test
    public void theResultIsEnteredByTheLatestAuthorOrModifierWhoseSaveLanded() {
        recordSave(signatureAt("RESULT", 100L, "AUTHORED", "2 hours"), "1", "100");
        ElectronicSignature modified = signatureAt("RESULT", 100L, "MODIFIED", "1 hour");
        recordSave(modified, "1", "100");
        signatureAt("RESULT", 100L, "MODIFIED", "30 minutes");
        recordSave(signatureAt("RESULT", 100L, "REJECTED", "1 minute"), "1", "100");
        recordSave(signatureAt("RESULT_BATCH", 100L, "AUTHORED", "1 minute"), "1", "100");
        signatureAt("VALIDATION", 100L, "VALIDATED_AND_RELEASED", "1 minute");
        recordSave(signatureAt("RESULT", 102L, "AUTHORED", "1 minute"), "1", "102");

        assertEquals(modified.getId(), analystOf(100L));
    }

    @Test
    public void aResultEnteredUnsignedHasNoEntrySignature() {
        signatureAt("VALIDATION", 100L, "VALIDATED_AND_RELEASED", "1 minute");

        assertTrue(electronicSignatureService.getResultEntrySignature(100L).isEmpty());
    }

    @Test
    public void aSaveUnderAnotherUsersOrAnotherResultsSignatureRecordsNoAnalyst() {
        recordSave(signatureAt("RESULT", 100L, "AUTHORED", "1 hour"), "2", "100");
        recordSave(signatureAt("RESULT", 102L, "AUTHORED", "1 hour"), "1", "100");

        assertNull(analystOf(100L));
    }

    @Test
    public void theSearchFindsTheLabNumberTestAndKindThatTheSubjectShows() {
        ElectronicSignature result = signature("RESULT", 100L);
        ElectronicSignature batch = signature("VALIDATION_BATCH", 999_999L);
        signOff(102, batch.getId());
        ElectronicSignature single = signature("VALIDATION", 102L);
        ElectronicSignature qcResult = signature("QC_RESULT", 42L);
        ElectronicSignature unknownResult = signature("RESULT", 999_998L);

        List<Long> byLabNumber = search(ACCESSION.substring(0, 6).toLowerCase());
        assertTrue(byLabNumber.containsAll(List.of(result.getId(), batch.getId(), single.getId())));
        assertFalse(byLabNumber.contains(qcResult.getId()));
        assertFalse(byLabNumber.contains(unknownResult.getId()));

        List<Long> byTestName = search(testName.toUpperCase());
        assertTrue(byTestName.contains(result.getId()));
        assertFalse(byTestName.contains(unknownResult.getId()));

        List<Long> byKind = search("qc RESULT");
        assertTrue(byKind.contains(qcResult.getId()));
        assertFalse(byKind.contains(result.getId()));
        assertEquals(byKind.size(),
                electronicSignatureService.countSearchSignatures(dayAgo(), dayAhead(), null, null, null, "qc RESULT"));
    }

    @Test
    public void otherRecordsNameTheirKindAndId() {
        ElectronicSignature qcResult = signature("QC_RESULT", 42L);
        ElectronicSignature report = signature("REPORT", 5L);
        ElectronicSignature missingAnalysis = signature("RESULT", 999999L);
        ElectronicSignature beyondAnyAnalysis = signature("RESULT", 1_796_411_176_764L);
        ElectronicSignature noRecordId = new ElectronicSignature();
        noRecordId.setId(FIRST_UNUSED_ID - 1);
        noRecordId.setRecordType("VALIDATION_BATCH");

        Map<Long, String> subjects = electronicSignatureService
                .describeSubjects(List.of(qcResult, report, missingAnalysis, beyondAnyAnalysis, noRecordId));

        assertEquals("QC result 42", subjects.get(qcResult.getId()));
        assertEquals("Report 5", subjects.get(report.getId()));
        assertEquals("Result 999999", subjects.get(missingAnalysis.getId()));
        assertEquals("Result 1796411176764", subjects.get(beyondAnyAnalysis.getId()));
        assertEquals("Validation batch", subjects.get(noRecordId.getId()));
    }

    @Test
    public void aFullExportPageIsDescribedInChunks() {
        List<ElectronicSignature> signatures = new ArrayList<>();
        for (long id = FIRST_UNUSED_ID; id < FIRST_UNUSED_ID + 2501; id++) {
            ElectronicSignature signature = new ElectronicSignature();
            signature.setId(id);
            signature.setRecordType("RESULT");
            signature.setRecordId(id % 2 == 0 ? 100L : 102L);
            signatures.add(signature);
        }

        Map<Long, String> subjects = electronicSignatureService.describeSubjects(signatures);

        assertEquals(2501, subjects.size());
        assertEquals("Result: " + testName + " on " + ACCESSION, subjects.get(FIRST_UNUSED_ID));
        assertEquals("Result: " + testName + " on " + ACCESSION, subjects.get(FIRST_UNUSED_ID + 2500));
    }

    private List<Long> search(String text) {
        return electronicSignatureService.searchSignatures(dayAgo(), dayAhead(), null, null, null, text, 0, 1000)
                .stream().map(ElectronicSignature::getId).toList();
    }

    private static Timestamp dayAgo() {
        return new Timestamp(System.currentTimeMillis() - 86_400_000L);
    }

    private static Timestamp dayAhead() {
        return new Timestamp(System.currentTimeMillis() + 86_400_000L);
    }

    private String subjectOf(ElectronicSignature signature) {
        return electronicSignatureService.describeSubjects(List.of(signature)).get(signature.getId());
    }

    /** A release that asked for the signature's record and released these. */
    private void recordRelease(ElectronicSignature signature, String sysUserId, String... analysisIds) {
        List<String> requested = new ArrayList<>(List.of(analysisIds));
        requested.add(String.valueOf(signature.getRecordId()));
        recordRequest(signature, sysUserId, requested, List.of(analysisIds));
    }

    private void recordRequest(ElectronicSignature signature, String sysUserId, List<String> requested,
            List<String> released) {
        electronicSignatureService.releasedResultsRecorder(signature.getId(), sysUserId, requested, released)
                .transactionalUpdate(null);
    }

    /** A result save of the analysis, committed under the signature. */
    private void recordSave(ElectronicSignature signature, String sysUserId, String analysisId) {
        electronicSignatureService.enteredResultRecorder(signature.getId(), sysUserId, analysisId)
                .transactionalUpdate(null);
    }

    private Long analystOf(Long analysisId) {
        return electronicSignatureService.getResultEntrySignature(analysisId).map(ElectronicSignature::getId)
                .orElse(null);
    }

    /** Analysis 102 becomes a test of its own, so the two results read apart. */
    private String secondTestOn102() {
        Long localizationId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.localization_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description) VALUES (?, 'Test Name')",
                localizationId);
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization_value (id, localization_id, locale, value)"
                        + " VALUES (nextval('clinlims.localization_value_seq'), ?, 'en', 'Copper (Cu)')",
                localizationId);
        Long testId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.test_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, lastupdated,"
                + " name_localization_id) VALUES (?, 'Copper', 'Copper (Cu)', 'Y', 'test-copper-1754', now(), ?)",
                testId, localizationId);
        jdbcTemplate.update("UPDATE clinlims.analysis SET test_id = ? WHERE id = 102", testId);
        return "Copper (Cu)";
    }

    private int released(ElectronicSignature signature) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.electronic_signature_result WHERE electronic_signature_id = ?",
                Integer.class, signature.getId());
    }

    private List<Long> validationSignatureIds(Long analysisId) {
        return electronicSignatureService.getValidationSignatures(analysisId).stream().map(ElectronicSignature::getId)
                .toList();
    }

    private ElectronicSignature signature(String recordType, Long recordId) {
        return signature(recordType, recordId, "VALIDATED_AND_RELEASED");
    }

    private ElectronicSignature signature(String recordType, Long recordId, String meaning) {
        return signatureAt(recordType, recordId, meaning, "0 seconds");
    }

    private ElectronicSignature signatureAt(String recordType, Long recordId, String meaning, String ago) {
        Long id = jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id,"
                + " signer_name_printed, signature_meaning, signed_at, record_type, record_id, session_signing_sequence,"
                + " auth_method) VALUES (nextval('clinlims.electronic_signature_seq'), 1, 'Signer',"
                + " ?, now() - CAST(? AS interval), ?, ?, 1, 'LOCAL') RETURNING id", Long.class, meaning, ago,
                recordType, recordId);
        ElectronicSignature signature = new ElectronicSignature();
        signature.setId(id);
        signature.setRecordType(recordType);
        signature.setRecordId(recordId);
        return signature;
    }

    private void signOff(int analysisId, Long signatureId) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.analysis_review_sign_off (id, analysis_id, level, review_levels,"
                        + " signer_id, role_id, signed_at, electronic_signature_id)"
                        + " VALUES (nextval('clinlims.analysis_review_sign_off_seq'), ?, 1, 1, 1, 9400, now(), ?)",
                analysisId, signatureId);
    }
}
