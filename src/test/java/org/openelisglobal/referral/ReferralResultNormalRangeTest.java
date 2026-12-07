package org.openelisglobal.referral;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.serviceBeans.ResultSaveBean;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.referral.service.ReferralSetService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A test referred out at order entry gets its result row before any result
 * exists. That row carries the test's normal range like a row made at result
 * entry, so the patient reports print the range and flag the returned value.
 */
public class ReferralResultNormalRangeTest extends BaseWebContextSensitiveTest {

    private static final String POTASSIUM_ANALYSIS = "9303";
    private static final long REFERENCE_LAB = 9311L;
    private static final long POTASSIUM_LIMIT = 9311L;
    private static final long POTASSIUM_RESULT_DEFINITION = 9311L;

    @Autowired
    private ReferralSetService referralSetService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private ResultLimitService resultLimitService;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        removeReferralRows();
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, short_name, is_active, lastupdated)"
                + " VALUES (?, 'Queen Mary Reference Lab', 'QMRL', 'Y', now())", REFERENCE_LAB);
        jdbcTemplate.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, low_normal,"
                + " high_normal, lastupdated) VALUES (?, 9303, 4, 3.5, 5.1, now())", POTASSIUM_LIMIT);
        jdbcTemplate.update("INSERT INTO clinlims.test_result (id, test_id, result_group, tst_rslt_type,"
                + " reporting_decimal_places, lastupdated, sort_order, is_quantifiable, is_active, is_normal)"
                + " VALUES (?, 9303, 1, 'N', 2, now(), 1, false, true, true)", POTASSIUM_RESULT_DEFINITION);
    }

    @After
    public void removeReferral() {
        removeReferralRows();
    }

    @Test
    public void aReferralMadeAtOrderEntryGivesItsResultRowTheTestsNormalRange() {
        Referral referral = referralSetService.createDraftForAnalysis(analysisService.get(POTASSIUM_ANALYSIS),
                referralItem(), "1");

        Result draft = resultService.getResultsByAnalysis(referral.getAnalysis()).get(0);
        assertEquals(Double.valueOf(3.5), draft.getMinNormal());
        assertEquals(Double.valueOf(5.1), draft.getMaxNormal());
        assertEquals("the range prints with the test's decimal places, as in-house", 2,
                draft.getReportingDecimalPlaces());
    }

    @Test
    public void aResultRowWithoutARangeTakesTheRangeOfItsLimit() {
        Result result = new Result();
        result.setAnalysis(analysisService.get(POTASSIUM_ANALYSIS));

        resultLimitService.setNormalRangeWhereMissing(result);

        assertEquals(Double.valueOf(3.5), result.getMinNormal());
        assertEquals(Double.valueOf(5.1), result.getMaxNormal());
        assertEquals(2, result.getReportingDecimalPlaces());
    }

    @Test
    public void aResultRowWithARangeKeepsIt() {
        Result result = new Result();
        result.setAnalysis(analysisService.get(POTASSIUM_ANALYSIS));
        result.setMinNormal(1.0);
        result.setMaxNormal(2.0);

        resultLimitService.setNormalRangeWhereMissing(result);

        assertEquals(Double.valueOf(1.0), result.getMinNormal());
        assertEquals(Double.valueOf(2.0), result.getMaxNormal());
        assertEquals(-1, result.getReportingDecimalPlaces());
    }

    @Test
    public void aTestWithoutALimitLeavesTheRowWithoutARange() {
        jdbcTemplate.update("DELETE FROM clinlims.result_limits WHERE id = ?", POTASSIUM_LIMIT);
        Result result = new Result();
        result.setAnalysis(analysisService.get(POTASSIUM_ANALYSIS));

        resultLimitService.setNormalRangeWhereMissing(result);

        assertNull(result.getMinNormal());
        assertNull(result.getMaxNormal());
    }

    /**
     * Result rows already stored without a range, by referrals made before the
     * draft carried one, take the range shown on the Results page when the value is
     * entered there.
     */
    @Test
    public void enteringAValueOnAStoredRowWithoutARangeSavesTheRangeShownWithIt() {
        Analysis analysis = analysisService.get(POTASSIUM_ANALYSIS);
        String rowId = storedRowWithoutRange(analysis);

        Result saved = save(analysis, rowId, 3.5, 5.1);

        assertEquals(Double.valueOf(3.5), saved.getMinNormal());
        assertEquals(Double.valueOf(5.1), saved.getMaxNormal());
        assertEquals(2, saved.getReportingDecimalPlaces());
    }

    @Test
    public void enteringAValueOnAStoredRowKeepsTheRangeItWasSavedWith() {
        Analysis analysis = analysisService.get(POTASSIUM_ANALYSIS);
        String rowId = storedRowWithoutRange(analysis);
        jdbcTemplate.update("UPDATE clinlims.result SET min_normal = 3.0, max_normal = 4.0 WHERE id = ?",
                Long.valueOf(rowId));

        Result saved = save(analysis, rowId, 3.5, 5.1);

        assertEquals(Double.valueOf(3.0), saved.getMinNormal());
        assertEquals(Double.valueOf(4.0), saved.getMaxNormal());
        assertEquals(-1, saved.getReportingDecimalPlaces());
    }

    private String storedRowWithoutRange(Analysis analysis) {
        Result row = new Result();
        row.setAnalysis(analysis);
        row.setResultType("N");
        row.setIsReportable("Y");
        row.setSysUserId("1");
        return resultService.insert(row);
    }

    private Result save(Analysis analysis, String rowId, double lower, double upper) {
        ResultSaveBean bean = new ResultSaveBean();
        bean.setResultId(rowId);
        bean.setTestId("9303");
        bean.setResultType("N");
        bean.setResultValue("6.2");
        bean.setReportable("Y");
        bean.setLowerNormalRange(lower);
        bean.setUpperNormalRange(upper);
        bean.setReportingDecimalPlaces(2);
        List<Result> results = new ResultSaveService(analysis, "1").createResultsFromTestResultItem(bean,
                new ArrayList<>());
        return results.get(0);
    }

    private static ReferralItem referralItem() {
        ReferralItem item = new ReferralItem();
        item.setReferredInstituteId(String.valueOf(REFERENCE_LAB));
        item.setReferredTestId("9303");
        item.setReferrer("Dr Okello");
        return item;
    }

    private void removeReferralRows() {
        List<Long> subcontracts = jdbcTemplate.queryForList(
                "SELECT subcontract_id FROM clinlims.referral WHERE analysis_id = 9303 AND subcontract_id IS NOT NULL",
                Long.class);
        jdbcTemplate.update("DELETE FROM clinlims.referral_result WHERE referral_id IN"
                + " (SELECT id FROM clinlims.referral WHERE analysis_id = 9303)");
        jdbcTemplate.update("DELETE FROM clinlims.referral_status_history WHERE referral_id IN"
                + " (SELECT id FROM clinlims.referral WHERE analysis_id = 9303)");
        jdbcTemplate.update("DELETE FROM clinlims.referral WHERE analysis_id = 9303");
        for (Long subcontract : subcontracts) {
            jdbcTemplate.update("DELETE FROM clinlims.referral_subcontract WHERE id = ?", subcontract);
        }
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE analysis_id = 9303");
        jdbcTemplate.update("UPDATE clinlims.analysis SET referred_out = false WHERE id = 9303");
        jdbcTemplate.update("DELETE FROM clinlims.result_limits WHERE id = ?", POTASSIUM_LIMIT);
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE id = ?", POTASSIUM_RESULT_DEFINITION);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", REFERENCE_LAB);
    }
}
