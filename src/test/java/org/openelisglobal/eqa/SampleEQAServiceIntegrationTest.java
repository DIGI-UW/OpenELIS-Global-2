package org.openelisglobal.eqa;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.eqa.valueholder.EQAPriority;
import org.openelisglobal.eqa.valueholder.SampleEQA;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lookups of {@link SampleEQAService} against the real schema: finding an EQA
 * row by its sample, by deadline, by enrollment and by the EQA flag. The order
 * status and the per-analyst scheme are covered by
 * {@code SampleEQAOrderStatusIntegrationTest} and
 * {@code EQAPerAnalystCaptureIntegrationTest}.
 *
 * <p>
 * Three samples of the shared {@code eqa-order-status.xml} fixture (1, 2 and 3)
 * carry the rows, so the order of the answers comes from the deadlines and not
 * from the order they were inserted in:
 *
 * <pre>
 * sample 1  EQA      enrollment 9001  deadline LATE
 * sample 2  EQA      enrollment 9001  deadline EARLY
 * sample 3  not EQA  enrollment 9002  deadline EARLIER (before EARLY)
 * </pre>
 */
@Transactional
public class SampleEQAServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final Long SAMPLE_LATE = 1L;
    private static final Long SAMPLE_EARLY = 2L;
    private static final Long SAMPLE_NOT_EQA = 3L;
    private static final Long SAMPLE_WITHOUT_ROW = 999L;

    private static final Long ENROLLMENT_OF_EQA_SAMPLES = 9001L;
    private static final Long ENROLLMENT_OF_NOT_EQA_SAMPLE = 9002L;
    private static final Long ENROLLMENT_WITHOUT_SAMPLES = 9999L;

    private static final Timestamp EARLIER = Timestamp.valueOf("2030-03-05 08:00:00");
    private static final Timestamp EARLY = Timestamp.valueOf("2030-03-10 08:00:00");
    private static final Timestamp LATE = Timestamp.valueOf("2030-03-20 08:00:00");

    @Autowired
    private SampleEQAService sampleEQAService;

    @Before
    public void insertRows() throws Exception {
        executeDataSetWithStateManagement("testdata/eqa-order-status.xml");
        // Inserted out of deadline order on purpose.
        insert(SAMPLE_LATE, true, ENROLLMENT_OF_EQA_SAMPLES, LATE, "PT-LATE");
        insert(SAMPLE_EARLY, true, ENROLLMENT_OF_EQA_SAMPLES, EARLY, "PT-EARLY");
        insert(SAMPLE_NOT_EQA, false, ENROLLMENT_OF_NOT_EQA_SAMPLE, EARLIER, "PT-NOT-EQA");
    }

    private void insert(Long sampleId, boolean eqaSample, Long enrollmentId, Timestamp deadline,
            String providerSampleId) {
        SampleEQA eqa = new SampleEQA();
        eqa.setSampleId(sampleId);
        eqa.setIsEqaSample(eqaSample);
        eqa.setEqaEnrollmentId(enrollmentId);
        eqa.setEqaDeadline(deadline);
        eqa.setEqaProviderSampleId(providerSampleId);
        eqa.setSysUserId(TEST_SYS_USER_ID);
        sampleEQAService.insert(eqa);
    }

    private static List<Long> sampleIds(List<SampleEQA> rows) {
        return rows.stream().map(SampleEQA::getSampleId).collect(Collectors.toList());
    }

    @Test
    public void findBySampleId_returnsTheRowStoredForThatSample() {
        Optional<SampleEQA> found = sampleEQAService.findBySampleId(SAMPLE_EARLY);

        assertTrue(found.isPresent());
        SampleEQA row = found.get();
        assertEquals(SAMPLE_EARLY, row.getSampleId());
        assertEquals(Boolean.TRUE, row.getIsEqaSample());
        assertEquals(ENROLLMENT_OF_EQA_SAMPLES, row.getEqaEnrollmentId());
        assertEquals(EARLY, row.getEqaDeadline());
        assertEquals("PT-EARLY", row.getEqaProviderSampleId());
        assertEquals(EQAPriority.STANDARD, row.getEqaPriority());
        assertNull(row.getCycleId());
    }

    @Test
    public void findBySampleId_alsoReturnsTheRowOfASampleFlaggedNotEqa() {
        Optional<SampleEQA> found = sampleEQAService.findBySampleId(SAMPLE_NOT_EQA);

        assertTrue(found.isPresent());
        assertEquals(Boolean.FALSE, found.get().getIsEqaSample());
        assertEquals("PT-NOT-EQA", found.get().getEqaProviderSampleId());
    }

    @Test
    public void findBySampleId_returnsNothingForASampleWithoutARow() {
        assertFalse(sampleEQAService.findBySampleId(SAMPLE_WITHOUT_ROW).isPresent());
    }

    @Test
    public void findByDeadlineBefore_returnsEqaSamplesDueByTheDeadlineEarliestFirst() {
        List<SampleEQA> due = sampleEQAService.findByDeadlineBefore(LATE);

        assertEquals(List.of(SAMPLE_EARLY, SAMPLE_LATE), sampleIds(due));
    }

    @Test
    public void findByDeadlineBefore_includesASampleDueExactlyAtTheDeadline() {
        List<SampleEQA> due = sampleEQAService.findByDeadlineBefore(EARLY);

        assertEquals(List.of(SAMPLE_EARLY), sampleIds(due));
    }

    @Test
    public void findByDeadlineBefore_leavesOutASampleNotFlaggedEqaEvenWhenItIsDueEarlier() {
        List<SampleEQA> due = sampleEQAService.findByDeadlineBefore(EARLY);

        assertFalse(sampleIds(due).contains(SAMPLE_NOT_EQA));
    }

    @Test
    public void findByDeadlineBefore_returnsNothingBeforeTheEarliestEqaDeadline() {
        assertTrue(sampleEQAService.findByDeadlineBefore(Timestamp.valueOf("2030-03-09 23:59:59")).isEmpty());
    }

    @Test
    public void findByProgramId_returnsTheSamplesOfThatEnrollmentEarliestDeadlineFirst() {
        List<SampleEQA> rows = sampleEQAService.findByProgramId(ENROLLMENT_OF_EQA_SAMPLES);

        assertEquals(List.of(SAMPLE_EARLY, SAMPLE_LATE), sampleIds(rows));
    }

    @Test
    public void findByProgramId_doesNotRequireTheSampleToBeFlaggedEqa() {
        List<SampleEQA> rows = sampleEQAService.findByProgramId(ENROLLMENT_OF_NOT_EQA_SAMPLE);

        assertEquals(List.of(SAMPLE_NOT_EQA), sampleIds(rows));
    }

    @Test
    public void findByProgramId_returnsNothingForAnEnrollmentWithoutSamples() {
        assertTrue(sampleEQAService.findByProgramId(ENROLLMENT_WITHOUT_SAMPLES).isEmpty());
    }

    @Test
    public void findEqaSamples_returnsOnlyTheSamplesFlaggedEqaEarliestDeadlineFirst() {
        List<SampleEQA> rows = sampleEQAService.findEqaSamples();

        assertEquals(List.of(SAMPLE_EARLY, SAMPLE_LATE), sampleIds(rows));
    }
}
