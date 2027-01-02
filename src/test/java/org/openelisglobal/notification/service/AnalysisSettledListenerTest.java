package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.sample.service.SampleItemRejectionService;
import org.openelisglobal.sampleitem.form.CancelTestForm;
import org.openelisglobal.sampleitem.service.SampleManagementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The ready notice hears about every save that settles a test, whichever
 * workflow made it. Order V1RPT0000009301 holds Glucose (9301, released), Urea
 * (9302, awaiting validation, alone on tube 9302), Potassium (9303, sample
 * rejected) and Creatinine (9305, released). The context holds a mocked
 * {@link TestNotificationService}, so these tests see what the listener hands
 * over, and TestNotificationServiceImplTest covers what the order check does
 * with it.
 */
public class AnalysisSettledListenerTest extends BaseWebContextSensitiveTest {

    private static final String ADMIN = "1";
    private static final String GLUCOSE = "9301";
    private static final String UREA = "9302";

    @Autowired
    private TestNotificationService testNotificationService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private SampleItemRejectionService sampleItemRejectionService;
    @Autowired
    private SampleManagementService sampleManagementService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        Mockito.reset(testNotificationService);
    }

    @After
    public void cleanUp() {
        Mockito.reset(testNotificationService);
        jdbcTemplate.update("DELETE FROM clinlims.note WHERE subject = 'Sample rejection' AND reference_id = 9302");
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id = 9302 AND id <> 9302");
    }

    private void moveTo(AnalysisStatus status, String... analysisIds) {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            for (String analysisId : analysisIds) {
                Analysis analysis = analysisService.get(analysisId);
                analysis.setStatusId(statusService.getStatusID(status));
                analysis.setSysUserId(ADMIN);
                analysisService.update(analysis);
            }
        });
    }

    /**
     * Result validation finalizes the tests and announces them in the same save, as
     * ResultValidationServiceImpl does.
     */
    private void validate(String... analysisIds) {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Set<Long> ids = new HashSet<>();
            for (String analysisId : analysisIds) {
                Analysis analysis = analysisService.get(analysisId);
                analysis.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
                analysis.setSysUserId(ADMIN);
                analysisService.update(analysis);
                ids.add(Long.valueOf(analysisId));
            }
            eventPublisher.publishEvent(new ResultsValidatedEvent(Set.of(9301L), ids));
        });
    }

    @Test
    public void aTestReleasedByResultValidationIsLeftToTheRelease() {
        validate(UREA);

        assertEquals("the release was written", statusService.getStatusID(AnalysisStatus.Finalized), String.valueOf(
                jdbcTemplate.queryForObject("SELECT status_id FROM clinlims.analysis WHERE id = 9302", Integer.class)));
        verify(testNotificationService, never()).notifyOrdersSettled(any());
    }

    @Test
    public void aSaveThatValidatesOneTestAndCancelsAnotherHandsOverOnlyTheCancel() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Analysis urea = analysisService.get(UREA);
            urea.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
            urea.setSysUserId(ADMIN);
            analysisService.update(urea);
            Analysis glucose = analysisService.get(GLUCOSE);
            glucose.setStatusId(statusService.getStatusID(AnalysisStatus.Canceled));
            glucose.setSysUserId(ADMIN);
            analysisService.update(glucose);
            eventPublisher.publishEvent(new ResultsValidatedEvent(Set.of(9301L), Set.of(Long.valueOf(UREA))));
        });

        verify(testNotificationService, times(1)).notifyOrdersSettled(List.of(GLUCOSE));
    }

    @Test
    public void aCommittedCancelHandsTheTestOver() {
        moveTo(AnalysisStatus.Canceled, UREA);

        verify(testNotificationService).notifyOrdersSettled(List.of(UREA));
    }

    /**
     * The statuses are read on first use. Reading them while Hibernate writes the
     * save broke the save with a ConcurrentModificationException.
     */
    @Test
    public void aCancelIsSavedAndHandedOverWhenTheStatusesAreNotLoadedYet() {
        String canceled = statusService.getStatusID(AnalysisStatus.Canceled);

        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Analysis urea = analysisService.get(UREA);
            urea.setStatusId(canceled);
            urea.setSysUserId(ADMIN);
            statusService.refreshCache();
            analysisService.update(urea);
        });

        assertEquals("the cancel was written", canceled, String.valueOf(
                jdbcTemplate.queryForObject("SELECT status_id FROM clinlims.analysis WHERE id = 9302", Integer.class)));
        verify(testNotificationService, times(1)).notifyOrdersSettled(List.of(UREA));
    }

    @Test
    public void aRejectedSpecimenHandsItsOpenTestOver() {
        sampleItemRejectionService.reject("9302", "Specimen lost", ADMIN);

        verify(testNotificationService).notifyOrdersSettled(List.of(UREA));
    }

    @Test
    public void aReleaseOutsideResultValidationHandsTheTestOver() {
        moveTo(AnalysisStatus.Finalized, UREA);

        verify(testNotificationService).notifyOrdersSettled(List.of(UREA));
    }

    @Test
    public void oneSaveThatSettlesTwoTestsHandsThemOverInOneCall() {
        moveTo(AnalysisStatus.Canceled, GLUCOSE, UREA);

        verify(testNotificationService, times(1)).notifyOrdersSettled(List.of(GLUCOSE, UREA));
    }

    @Test
    public void aSaveThatRollsBackHandsNothingOver() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Analysis urea = analysisService.get(UREA);
            urea.setStatusId(statusService.getStatusID(AnalysisStatus.Canceled));
            urea.setSysUserId(ADMIN);
            analysisService.update(urea);
            tx.setRollbackOnly();
        });

        verify(testNotificationService, never()).notifyOrdersSettled(any());
    }

    /**
     * A status the site's database lacks resolves to "-1". Two of them made the
     * settled-status set throw on every save, so no ready notice ever went out.
     */
    @Test
    public void aReleaseIsHandedOverWhenTwoSettledStatusesAreMissing() {
        Object listener = AopTestUtils.getTargetObject(webApplicationContext.getBean(AnalysisSettledListener.class));
        Object real = ReflectionTestUtils.getField(listener, "statusService");
        IStatusService missingTwo = Mockito.mock(IStatusService.class);
        Mockito.when(missingTwo.getStatusID(AnalysisStatus.Finalized))
                .thenReturn(statusService.getStatusID(AnalysisStatus.Finalized));
        Mockito.when(missingTwo.getStatusID(AnalysisStatus.Canceled)).thenReturn("-1");
        Mockito.when(missingTwo.getStatusID(AnalysisStatus.SampleRejected)).thenReturn("-1");
        ReflectionTestUtils.setField(listener, "statusService", missingTwo);
        try {
            moveTo(AnalysisStatus.Finalized, UREA);
        } finally {
            ReflectionTestUtils.setField(listener, "statusService", real);
        }

        verify(testNotificationService).notifyOrdersSettled(List.of(UREA));
    }

    @Test
    public void aTestStillInProgressIsNotHandedOver() {
        moveTo(AnalysisStatus.TechnicalAcceptance, UREA);

        verify(testNotificationService, never()).notifyOrdersSettled(any());
    }

    @Test
    public void aSaveThatLeavesAReleasedTestReleasedIsNotHandedOver() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Analysis glucose = analysisService.get(GLUCOSE);
            glucose.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
            glucose.setStartedDate(Timestamp.valueOf("2026-10-02 08:30:00"));
            glucose.setSysUserId(ADMIN);
            analysisService.update(glucose);
        });

        assertEquals("the save was written", Timestamp.valueOf("2026-10-02 08:30:00"), jdbcTemplate
                .queryForObject("SELECT started_date FROM clinlims.analysis WHERE id = 9301", Timestamp.class));
        verify(testNotificationService, never()).notifyOrdersSettled(any());
    }

    @Test
    public void aRetestHandsTheTestOverOnlyOnceItsRepeatIsOrdered() {
        List<Integer> repeatsSeen = new ArrayList<>();
        Mockito.doAnswer(call -> repeatsSeen.add(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.analysis WHERE sampitem_id = 9302 AND id <> 9302", Integer.class)))
                .when(testNotificationService).notifyOrdersSettled(any());
        CancelTestForm form = new CancelTestForm();
        form.setAnalysisId(UREA);
        form.setSampleItemId("9302");

        sampleManagementService.retest(form, ADMIN);

        verify(testNotificationService, times(1)).notifyOrdersSettled(List.of(UREA));
        assertEquals("the repeat was already ordered when the order was checked", List.of(1), repeatsSeen);
    }
}
