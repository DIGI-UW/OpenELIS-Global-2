package org.openelisglobal.esig;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

    private ElectronicSignature signature(String recordType, Long recordId) {
        Long id = jdbcTemplate.queryForObject("INSERT INTO clinlims.electronic_signature (id, signer_id,"
                + " signer_name_printed, signature_meaning, signed_at, record_type, record_id, session_signing_sequence,"
                + " auth_method) VALUES (nextval('clinlims.electronic_signature_seq'), 1, 'Signer',"
                + " 'VALIDATED_AND_RELEASED', now(), ?, ?, 1, 'LOCAL') RETURNING id", Long.class, recordType, recordId);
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
