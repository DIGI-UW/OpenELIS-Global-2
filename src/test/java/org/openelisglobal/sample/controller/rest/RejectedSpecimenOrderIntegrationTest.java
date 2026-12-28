package org.openelisglobal.sample.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.sample.service.OrderProgressService;
import org.openelisglobal.sampleacceptance.service.ResampleService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * testdata/resample-workflow.xml holds order 1 (24-00001) with specimen 1 and
 * its analysis 1.
 */
public class RejectedSpecimenOrderIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String ORDER_ID = "1";
    private static final String LAB_NUMBER = "24-00001";

    @Autowired
    private ResampleService resampleService;
    @Autowired
    private OrderProgressService orderProgressService;
    @Autowired
    private OrderSearchRestController orderSearchRestController;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private IStatusService statusService;

    @Before
    public void rejectOneSpecimenOfAnOrderWhoseOtherTestIsReferred() throws Exception {
        executeDataSetWithStateManagement("testdata/resample-workflow.xml");
        statusService.refreshCache();
        jdbcTemplate.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, typeosamp_id,"
                + " lastupdated) VALUES (2, 1, 2, 1, 1, now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.analysis (id, sampitem_id, test_id, status_id, analysis_type,"
                        + " is_reportable, lastupdated) VALUES (2, 2, 1, ?::numeric, 'NORMAL', 'Y', now())",
                statusService.getStatusID(AnalysisStatus.NotStarted));
        jdbcTemplate.update("INSERT INTO clinlims.referral_type (id, name, description, lastupdated)"
                + " VALUES (9701, 'Rejected specimen test', 'Rejected specimen test', now())");
        jdbcTemplate.update("INSERT INTO clinlims.referral (id, analysis_id, referral_type_id, status, lastupdated)"
                + " VALUES (9701, 2, 9701, 'REQUESTED', now())");
        resampleService.reject("1", null, "Tube cracked in transit", 1);
    }

    @After
    public void removeTheReferralAndTheRejectionNce() {
        jdbcTemplate.update("DELETE FROM clinlims.referral WHERE id = 9701");
        jdbcTemplate.update("DELETE FROM clinlims.referral_type WHERE id = 9701");
        String nces = "(SELECT id FROM clinlims.nc_event WHERE lab_order_number = ?)";
        jdbcTemplate.update("DELETE FROM clinlims.nce_specimen WHERE nce_id IN " + nces, LAB_NUMBER);
        jdbcTemplate.update("DELETE FROM clinlims.nce_history WHERE nce_id IN " + nces, LAB_NUMBER);
        jdbcTemplate.update("DELETE FROM clinlims.nc_event WHERE lab_order_number = ?", LAB_NUMBER);
    }

    @Test
    public void theRestOfTheOrderCanBeCancelledAndTheRejectedTestStaysRejected() {
        orderProgressService.cancel(ORDER_ID, "Duplicate order", "1");

        assertTrue(statusService.matches(analysisService.get("1").getStatusId(), AnalysisStatus.SampleRejected));
        assertTrue(statusService.matches(analysisService.get("2").getStatusId(), AnalysisStatus.Canceled));
    }

    @Test
    public void theOrderIsFullyReferredWhenEveryTestStillToDoIsReferred() {
        assertTrue(orderProgressService.isFullyReferred(ORDER_ID));
    }

    @Test
    public void theDashboardCountsTheRejectedTestOutOfTheOrdersTests() {
        Map<String, Object> summary = orderSearchRestController
                .referralSummary(sampleItemService.getSampleItemsBySampleId(ORDER_ID));

        assertEquals(1, summary.get("totalTests"));
        assertEquals(1, summary.get("referredTests"));
    }
}
