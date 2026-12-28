package org.openelisglobal.sampleitem.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.sampleitem.controller.SampleManagementRestController;
import org.openelisglobal.sampleitem.dto.CancelTestResponse;
import org.openelisglobal.sampleitem.form.CancelTestForm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Retest from the Results page cancels a test and orders it again on its tube
 * in one save. Order V1RPT0000009301 holds Urea (9302, awaiting validation)
 * alone on tube 9302, which has no volume recorded.
 */
public class SampleManagementRetestTest extends BaseWebContextSensitiveTest {

    private static final String ADMIN = "1";
    private static final String UREA = "9302";
    private static final String TUBE = "9302";

    @Autowired
    private SampleManagementService sampleManagementService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private SampleManagementRestController controller;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
    }

    @After
    public void removeRepeats() {
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE sampitem_id = 9302 AND id <> 9302");
    }

    private CancelTestForm ureaOnItsTube() {
        CancelTestForm form = new CancelTestForm();
        form.setAnalysisId(UREA);
        form.setSampleItemId(TUBE);
        return form;
    }

    private String statusOf(String analysisId) {
        return jdbcTemplate.queryForObject("SELECT status_id FROM clinlims.analysis WHERE id = ?", String.class,
                Integer.valueOf(analysisId));
    }

    private int testsOnTheTube() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.analysis WHERE sampitem_id = 9302",
                Integer.class);
    }

    @Test
    public void aRetestCancelsTheTestAndOrdersItAgainOnTheSameTube() {
        jdbcTemplate.update("UPDATE clinlims.sample_item SET quantity = 5, remaining_quantity = 2 WHERE id = 9302");

        CancelTestResponse response = sampleManagementService.retest(ureaOnItsTube(), ADMIN);

        assertNotEquals(UREA, response.getAnalysisId());
        assertEquals(statusService.getStatusID(AnalysisStatus.Canceled), statusOf(UREA));
        Map<String, Object> repeat = jdbcTemplate.queryForMap(
                "SELECT test_id, sampitem_id, status_id FROM clinlims.analysis WHERE id = ?",
                Integer.valueOf(response.getAnalysisId()));
        assertEquals("9302", String.valueOf(repeat.get("test_id")));
        assertEquals(TUBE, String.valueOf(repeat.get("sampitem_id")));
        assertEquals(statusService.getStatusID(AnalysisStatus.NotStarted), String.valueOf(repeat.get("status_id")));
    }

    @Test
    public void aTubeWithNoVolumeRecordedCanBeRetested() {
        sampleManagementService.retest(ureaOnItsTube(), ADMIN);

        assertEquals(statusService.getStatusID(AnalysisStatus.Canceled), statusOf(UREA));
        assertEquals(2, testsOnTheTube());
    }

    @Test
    public void aTubeWhoseRecordedVolumeIsUsedUpIsRefusedAndKeepsItsTest() {
        jdbcTemplate.update("UPDATE clinlims.sample_item SET quantity = 5, remaining_quantity = 0 WHERE id = 9302");

        assertThrows(IllegalStateException.class, () -> sampleManagementService.retest(ureaOnItsTube(), ADMIN));

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(UREA));
        assertEquals(1, testsOnTheTube());
    }

    @Test
    public void aReleasedTestIsRefusedAndNothingIsOrdered() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = ? WHERE id = 9302",
                Integer.valueOf(statusService.getStatusID(AnalysisStatus.Finalized)));

        assertThrows(IllegalStateException.class, () -> sampleManagementService.retest(ureaOnItsTube(), ADMIN));

        assertEquals(statusService.getStatusID(AnalysisStatus.Finalized), statusOf(UREA));
        assertEquals(1, testsOnTheTube());
    }

    @Test
    public void aTestOnAnotherTubeIsRefused() {
        CancelTestForm form = ureaOnItsTube();
        form.setSampleItemId("9301");

        assertThrows(IllegalArgumentException.class, () -> sampleManagementService.retest(form, ADMIN));

        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(UREA));
        assertEquals(1, testsOnTheTube());
    }

    @Test
    public void aRetestThatLosesARaceToAnotherSaveIsToldSoAndChangesNothing() {
        RuntimeException lost = assertThrows(RuntimeException.class,
                () -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                    analysisService.get(UREA);
                    jdbcTemplate.update(
                            "UPDATE clinlims.analysis SET lastupdated = lastupdated + interval '1 second' WHERE id = 9302");
                    sampleManagementService.retest(ureaOnItsTube(), ADMIN);
                }));

        ResponseEntity<SampleManagementRestController.ErrorResponse> answer = controller.handleGeneralException(lost);
        assertEquals(lost.toString(), HttpStatus.CONFLICT, answer.getStatusCode());
        assertEquals("This test was changed by someone else at the same time. Reload to see its current state.",
                answer.getBody().getMessage());
        assertEquals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), statusOf(UREA));
        assertEquals(1, testsOnTheTube());
    }
}
