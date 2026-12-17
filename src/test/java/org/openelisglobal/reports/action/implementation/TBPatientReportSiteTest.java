package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.reports.form.ReportForm;

/**
 * The TB patient report prints the site an order was sent from. Orders entered
 * through the current order entry record their site as the requester and have
 * no sample organization row; the report printed those with an error.
 */
public class TBPatientReportSiteTest extends BaseWebContextSensitiveTest {

    private static final long SAMPLE_ORGANIZATION = 9311L;
    private static final long SENDING_SITE = 9311L;

    private String originalBillingLabel;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        originalBillingLabel = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, "9309");
        removeSampleOrganization();
    }

    @After
    public void restore() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL,
                originalBillingLabel);
        removeSampleOrganization();
    }

    @Test
    public void anOrderWithoutASampleOrganizationPrints() {
        TBPatientReport report = tbReport();

        assertFalse(report.errorFound);
        assertFalse(report.reportItems.isEmpty());
    }

    @Test
    public void anOrderWithASampleOrganizationPrintsThatSite() {
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, short_name, is_active, lastupdated)"
                + " VALUES (?, 'Hopital de Bouake', 'HBK', 'Y', now())", SENDING_SITE);
        jdbcTemplate.update("INSERT INTO clinlims.sample_organization (id, org_id, samp_id, lastupdated)"
                + " VALUES (?, ?, 9301, now())", SAMPLE_ORGANIZATION, SENDING_SITE);

        TBPatientReport report = tbReport();

        assertFalse(report.reportItems.isEmpty());
        for (ClinicalPatientData item : report.reportItems) {
            assertEquals(item.getTestName(), "Hopital de Bouake", item.getSiteInfo());
        }
    }

    private TBPatientReport tbReport() {
        TBPatientReport report = new TBPatientReport() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        ReportForm form = new ReportForm();
        form.setAnalysisIds(List.of("9301"));
        report.initializeReport(form);
        return report;
    }

    private void removeSampleOrganization() {
        jdbcTemplate.update("DELETE FROM clinlims.sample_organization WHERE id = ?", SAMPLE_ORGANIZATION);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", SENDING_SITE);
    }
}
