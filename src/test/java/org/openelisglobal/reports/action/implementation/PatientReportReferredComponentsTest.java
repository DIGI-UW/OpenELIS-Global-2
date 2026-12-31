package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.referral.service.ReferralSetService;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.reports.action.implementation.reportBeans.ReportComponentLine;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class PatientReportReferredComponentsTest extends BaseWebContextSensitiveTest {

    private static final String REFERENCE_LAB = "Queen Mary Reference Lab";

    @Autowired
    private ReferralSetService referralSetService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ResultService resultService;

    @PersistenceContext
    private EntityManager em;

    private String billingLabel;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        billingLabel = ConfigurationProperties.getInstance().getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, "9309");
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, short_name, is_active, lastupdated)"
                + " VALUES (9321, ?, 'QMRL', 'Y', now())", REFERENCE_LAB);
        component("v1u-value", "VALUE", "Value", 1, "N", true);
        component("v1u-interp", "INTERP", "Interpretation", 2, "A", false);
        jdbcTemplate.update("INSERT INTO clinlims.test_result (id, test_id, result_group, tst_rslt_type, component_id,"
                + " reporting_decimal_places, lastupdated, sort_order, is_quantifiable, is_active, is_normal)"
                + " VALUES (9321, 9302, 1, 'N', 'v1u-value', 1, now(), 1, false, true, true),"
                + " (9322, 9302, 2, 'A', 'v1u-interp', 0, now(), 2, false, true, true)");
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6, released_date = now() WHERE id = 9302");
    }

    @After
    public void restoreBillingLabel() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, billingLabel);
    }

    @Test
    public void anInHouseMultiComponentTestPrintsEveryComponent() {
        jdbcTemplate.update("UPDATE clinlims.result SET test_result_id = 9321, value = '42', validated_date = now()"
                + " WHERE id = 9302");
        addInterpretation();

        ClinicalPatientData row = ureaRow();

        assertEquals(List.of("Value", "Interpretation"), labels(row));
        assertEquals("Positive", row.getComponents().get(1).value());
        assertNull(row.getPerformingLabName());
    }

    @Test
    public void aTestReferredFromResultsEntryPrintsEveryComponentPerformedByTheReferenceLab() throws Exception {
        referFromResultsEntry();

        PatientCILNSPClinical_vreduit report = statusReport();
        ClinicalPatientData row = ureaRow(report);

        assertEquals(List.of("Value", "Interpretation"), labels(row));
        assertEquals("42.0", row.getComponents().get(0).value());
        assertEquals("Positive", row.getComponents().get(1).value());
        assertEquals(REFERENCE_LAB, row.getPerformingLabName());
        String text = PdfText.of(report.renderReport());
        assertTrue(text, text.contains("Positive"));
        assertTrue(text, text.contains("Performed by Queen"));
    }

    @Test
    public void theClinicalReportPrintsEveryComponentOfATestReferredFromResultsEntry() {
        referFromResultsEntry();

        ClinicalPatientData row = ureaRow(built(new PatientClinicalReport() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        }));

        assertEquals(List.of("Value", "Interpretation"), labels(row));
        assertTrue(row.getNote(), row.getNote().contains(REFERENCE_LAB));
    }

    @Test
    public void theCilnspReportPrintsEveryComponentOfATestReferredFromResultsEntry() {
        referFromResultsEntry();

        ClinicalPatientData row = ureaRow(built(new PatientCILNSPClinical() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        }));

        assertEquals(List.of("Value", "Interpretation"), labels(row));
        assertTrue(row.getNote(), row.getNote().contains(REFERENCE_LAB));
    }

    @Test
    public void aTestReferredAtOrderEntryPrintsEveryComponentPerformedByTheReferenceLab() {
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE id = 9302");
        Analysis urea = analysisService.get("9302");
        referralSetService.createDraftForAnalysis(urea, referralItem(), "1");
        em.flush();
        String draftRow = resultService.getResultsByAnalysis(urea).get(0).getId();
        em.clear();
        jdbcTemplate.update("UPDATE clinlims.result SET value = '42', validated_date = now() WHERE id = ?",
                Long.valueOf(draftRow));
        addInterpretation();

        ClinicalPatientData row = ureaRow();

        assertEquals(List.of("Value", "Interpretation"), labels(row));
        assertEquals("Positive", row.getComponents().get(1).value());
        assertEquals(REFERENCE_LAB, row.getPerformingLabName());
    }

    private void component(String id, String code, String label, int order, String type, boolean primary) {
        jdbcTemplate.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order,"
                + " result_type, display_log10, allow_multiple_readings, is_primary, show_on_report, is_required,"
                + " is_active, last_updated, lastupdated)"
                + " VALUES (?, 9302, ?, ?, ?, ?, false, false, ?, true, false, 'Y', now(), now())", id, code, label,
                order, type, primary);
    }

    private void referFromResultsEntry() {
        jdbcTemplate.update("UPDATE clinlims.result SET test_result_id = 9321, value = '42', validated_date = now()"
                + " WHERE id = 9302");
        addInterpretation();
        jdbcTemplate.update("UPDATE clinlims.analysis SET referred_out = true WHERE id = 9302");
        jdbcTemplate.update("INSERT INTO clinlims.referral (id, analysis_id, organization_id, organization_name,"
                + " referral_type_id, status, referral_request_date, canceled, lastupdated)"
                + " VALUES (9321, 9302, 9321, ?, (SELECT min(id) FROM clinlims.referral_type), 'SENT', now(),"
                + " false, now())", REFERENCE_LAB);
        jdbcTemplate.update("INSERT INTO clinlims.referral_result (id, referral_id, test_id, result_id, lastupdated)"
                + " VALUES (9321, 9321, 9302, 9302, now())");
    }

    private void addInterpretation() {
        jdbcTemplate.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, value, result_type,"
                + " is_reportable, validated_date, lastupdated) VALUES (9322, 9302, 9322, 'Positive', 'A', 'Y', now(),"
                + " now())");
    }

    private static ReferralItem referralItem() {
        ReferralItem item = new ReferralItem();
        item.setReferredInstituteId("9321");
        item.setReferredTestId("9302");
        item.setReferrer("Dr Okello");
        return item;
    }

    private ClinicalPatientData ureaRow() {
        return ureaRow(statusReport());
    }

    private static ClinicalPatientData ureaRow(PatientReport report) {
        List<ClinicalPatientData> rows = report.reportItems.stream()
                .filter(item -> item.getTestName() != null && item.getTestName().contains("Urea")).toList();
        assertEquals(1, rows.size());
        return rows.get(0);
    }

    private static List<String> labels(ClinicalPatientData row) {
        return row.getComponents().stream().map(ReportComponentLine::label).toList();
    }

    private PatientCILNSPClinical_vreduit statusReport() {
        return built(new PatientCILNSPClinical_vreduit() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        });
    }

    private static <T extends PatientReport> T built(T report) {
        ReportForm form = new ReportForm();
        form.setAnalysisIds(List.of("9301"));
        report.initializeReport(form);
        return report;
    }
}
