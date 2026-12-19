package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.internationalization.UiMessages;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.spring.util.SpringContext;

/**
 * OGC-1745: a test cancelled in Modify Order and ordered again on the same
 * specimen has two analyses, the cancelled first order and the new one. The
 * patient report prints the test once, with the new result, as it did when the
 * re-order revived the cancelled analysis. A test cancelled on one specimen
 * still prints as cancelled when the same test is ordered on another specimen.
 * Fixture: {@code testdata/patient-report-v1.xml}, order V1RPT0000009301, where
 * Glucose (analysis 9301, 6.3) is the re-order and Potassium is ordered on the
 * rejected specimen 9303.
 */
public class PatientReportReorderedCancellationTest extends BaseWebContextSensitiveTest {

    private static final long CANCELLED_GLUCOSE = 9300L;
    private static final long CANCELLED_GLUCOSE_RESULT = 9300L;
    private static final long CANCELLED_POTASSIUM = 9307L;
    private static final String GLUCOSE = "9301";
    private static final String POTASSIUM = "9303";

    private String originalBillingLabel;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        originalBillingLabel = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, "9309");
        String cancelled = SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled);
        insertAnalysis(CANCELLED_GLUCOSE, 9301L, Long.parseLong(GLUCOSE), cancelled);
        jdbcTemplate
                .update("INSERT INTO clinlims.result (id, analysis_id, value, result_type, is_reportable, lastupdated)"
                        + " VALUES (?, ?, '9.9', 'N', 'Y', now())", CANCELLED_GLUCOSE_RESULT, CANCELLED_GLUCOSE);
        insertAnalysis(CANCELLED_POTASSIUM, 9302L, Long.parseLong(POTASSIUM), cancelled);
    }

    @After
    public void removeCancellations() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL,
                originalBillingLabel);
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE id = ?", CANCELLED_GLUCOSE_RESULT);
        jdbcTemplate.update("DELETE FROM clinlims.analysis WHERE id IN (?, ?)", CANCELLED_GLUCOSE, CANCELLED_POTASSIUM);
    }

    @Test
    public void aTestCancelledAndOrderedAgainPrintsOnceWithTheNewResult() {
        List<ClinicalPatientData> glucose = rowsOf(GLUCOSE, statusReport().reportItems);

        assertEquals("one Glucose row, the re-order", 1, glucose.size());
        assertEquals(GLUCOSE, glucose.get(0).getAnalysisId());
        assertEquals("6.3", glucose.get(0).getResult());
    }

    @Test
    public void aTestCancelledOnOneSpecimenAndOrderedOnAnotherStillPrintsAsCancelled() {
        List<ClinicalPatientData> cancelledPotassium = statusReport().reportItems.stream()
                .filter(item -> String.valueOf(CANCELLED_POTASSIUM).equals(item.getAnalysisId())).toList();

        assertEquals(1, cancelledPotassium.size());
        assertEquals(POTASSIUM, cancelledPotassium.get(0).getTestId());
        assertEquals(UiMessages.current().get("order.status.cancelled"), cancelledPotassium.get(0).getResult());
    }

    private void insertAnalysis(long id, long sampleItemId, long testId, String statusId) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.analysis (id, test_sect_id, sampitem_id, test_id, status_id,"
                        + " analysis_type, is_reportable, revision, lastupdated)"
                        + " VALUES (?, 9301, ?, ?, ?, 'MANUAL', 'Y', 0, now())",
                id, sampleItemId, testId, Long.parseLong(statusId));
    }

    private static List<ClinicalPatientData> rowsOf(String testId, List<ClinicalPatientData> items) {
        return items.stream().filter(item -> testId.equals(item.getTestId())).toList();
    }

    private static PatientCILNSPClinical_vreduit statusReport() {
        PatientCILNSPClinical_vreduit report = new PatientCILNSPClinical_vreduit() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        ReportForm form = new ReportForm();
        form.setAnalysisIds(List.of(GLUCOSE));
        report.initializeReport(form);
        return report;
    }
}
