package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.provider.validation.SiteYearAccessionValidator;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1691: a patient report of an order whose lab numbers are alphanumeric
 * prints its referred tests, at every stage of the referral, and gives the
 * order the same complete or partial flag as its other rows.
 */
public class PatientReportReferralLabNumberTest extends BaseWebContextSensitiveTest {

    private static final long SAMPLE = 9301L;
    private static final String ALPHANUM_LAB_NO = "2600024R";
    private static final String ALPHANUM_DISPLAY = "26-000-24R";
    private static final long REFERRED_ANALYSIS = 9302L;
    private static final long REFERRAL = 9301L;
    private static final long REFERRAL_LAB = 9301L;
    private static final long REFERRAL_RESULT = 9306L;
    private static final String LEGACY_LAB_NO = "V1RPT0000009301";

    @Autowired
    private AccessionNumberValidatorFactory accessionNumberValidatorFactory;

    private String originalAccessionFormat;
    private String originalBillingLabel;
    private String originalValidateFlag;
    private String originalAlphanumPrefix;
    private String originalConfigurationName;

    /**
     * PatientReportDashedAccessionTest, earlier in the suite, builds these reports
     * with every bean mocked, the status service included; a report built after it
     * must still read the statuses of the database it runs against.
     */
    @BeforeClass
    public static void anEarlierClassBuildsTheReportsWithMockedBeans() {
        Object context = ReflectionTestUtils.getField(SpringContext.class, "context");
        Object factory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        Object messageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        try {
            MessageUtil.setMessageSource(new StaticMessageSource());
            AutowireCapableBeanFactory beans = mock(AutowireCapableBeanFactory.class, invocation -> {
                Object type = invocation.getArguments().length == 1 ? invocation.getArgument(0) : null;
                if (!"getBean".equals(invocation.getMethod().getName()) || !(type instanceof Class)) {
                    return null;
                }
                return mock((Class<?>) type);
            });
            ApplicationContext mocked = mock(ApplicationContext.class);
            when(mocked.getAutowireCapableBeanFactory()).thenReturn(beans);
            new SpringContext().setApplicationContext(mocked);
            new PatientClinicalReport();
            new PatientCILNSPClinical();
            new PatientCILNSPClinical_vreduit();
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "context", context);
            ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
            ReflectionTestUtils.setField(MessageUtil.class, "instance", messageUtil);
        }
    }

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        originalAccessionFormat = ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat);
        originalBillingLabel = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, "9309");
        originalValidateFlag = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.ACCESSION_NUMBER_VALIDATE);
        originalAlphanumPrefix = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.ALPHANUM_ACCESSION_PREFIX);
        originalConfigurationName = ConfigurationProperties.getInstance().getPropertyValue(Property.configurationName);
        removeReferral();
    }

    @After
    public void restore() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat, originalAccessionFormat);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL,
                originalBillingLabel);
        ConfigurationProperties.getInstance().setPropertyValue(Property.ACCESSION_NUMBER_VALIDATE,
                originalValidateFlag);
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALPHANUM_ACCESSION_PREFIX,
                originalAlphanumPrefix);
        ConfigurationProperties.getInstance().setPropertyValue(Property.configurationName, originalConfigurationName);
        reset(accessionNumberValidatorFactory);
        removeReferral();
    }

    @Test
    public void aRequestedReferralOnAnAlphanumericOrderPrintsTheReferredTest() throws Exception {
        useAlphanumericLabNumbers();
        referUrea();
        addReferralResult("");

        PatientCILNSPClinical_vreduit report = statusReport();

        assertOrderRowsCarryTheDisplayNumber(report.reportItems);
        assertPartial(report.reportItems);
        String text = PdfText.of(report.renderReport());
        assertTrue(text, text.contains("26-000-24R"));
        assertTrue(text, text.contains("Urea (Urine)"));
    }

    @Test
    public void aReturnedReferralResultOnAnAlphanumericOrderPrintsThePerformingLab() throws Exception {
        useAlphanumericLabNumbers();
        referUrea();
        addReferralResult("5.6");

        PatientCILNSPClinical_vreduit report = statusReport();

        assertOrderRowsCarryTheDisplayNumber(report.reportItems);
        assertPartial(report.reportItems);
        String text = PdfText.of(report.renderReport());
        assertTrue(text, text.contains("Urea (Urine)"));
        assertTrue(text, text.contains("Performed by Queen"));
    }

    /** A control: a referral with no result row printed on develop as well. */
    @Test
    public void aReferralWithNoResultRowYetOnAnAlphanumericOrderStillPrintsTheReferredTest() throws Exception {
        useAlphanumericLabNumbers();
        referUrea();

        PatientCILNSPClinical_vreduit report = statusReport();

        assertOrderRowsCarryTheDisplayNumber(report.reportItems);
        assertTrue(PdfText.of(report.renderReport()).contains("Urea (Urine)"));
    }

    @Test
    public void aReturnedReferralResultOnANumericOrderKeepsItsLabNumber() throws Exception {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat,
                AccessionFormat.SITEYEARNUM.toString());
        referUrea();
        addReferralResult("5.6");

        PatientCILNSPClinical_vreduit report = statusReport();

        for (ClinicalPatientData item : report.reportItems) {
            assertEquals(item.getTestName(), "V1RPT0000009301", item.getAccessionNumber());
        }
        assertPartial(report.reportItems);
    }

    @Test
    public void theClinicalPatientReportBuildsAnAlphanumericOrder() {
        useAlphanumericLabNumbers();

        PatientClinicalReport report = clinicalReport();

        assertFalse(report.reportItems.isEmpty());
        assertOrderRowsCarryTheDisplayNumber(report.reportItems);
    }

    @Test
    public void theClinicalPatientReportMarksAnOrderWithAPendingReferralPartial() {
        useAlphanumericLabNumbers();
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id IN (9302, 9303)");
        referUrea();
        addReferralResult("");

        PatientClinicalReport report = clinicalReport();

        assertOrderRowsCarryTheDisplayNumber(report.reportItems);
        assertPartial(report.reportItems);
    }

    @Test
    public void aReferredTestsRowOnTheClinicalReportCarriesTheOrderDate() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id IN (9302, 9303)");
        referUrea();
        addReferralResult("5.6");

        assertEveryRowCarriesTheOrderDate(clinicalReport().reportItems);
    }

    @Test
    public void aReferredTestsRowOnTheCilnspReportCarriesTheOrderDate() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = 6 WHERE id IN (9302, 9303)");
        referUrea();
        addReferralResult("5.6");

        assertEveryRowCarriesTheOrderDate(cilnspReport().reportItems);
    }

    /**
     * Orders keep the lab number they were given when the site changes its lab
     * number format; the reports print that number, not alphanumeric groups cut out
     * of it.
     */
    @Test
    public void anOrderNumberedBeforeTheSiteSwitchedToAlphanumericPrintsItsOwnNumber() throws Exception {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat,
                AccessionFormat.ALPHANUM.toString());
        referUrea();
        addReferralResult("5.6");

        PatientCILNSPClinical_vreduit report = statusReport();

        assertOrderRowsCarry(LEGACY_LAB_NO, report.reportItems);
        assertPartial(report.reportItems);
        assertTrue(PdfText.of(report.renderReport()).contains(LEGACY_LAB_NO));
        assertOrderRowsCarry(LEGACY_LAB_NO, clinicalReport().reportItems);
    }

    @Test
    public void aDashedOrderNumberPrintsWholeAfterTheSiteSwitchedToAlphanumeric() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat,
                AccessionFormat.ALPHANUM.toString());
        jdbcTemplate.update("UPDATE clinlims.sample SET accession_number = '26-000001' WHERE id = ?", SAMPLE);
        referUrea();
        addReferralResult("");

        PatientCILNSPClinical_vreduit report = statusReport();

        assertOrderRowsCarry("26-000001", report.reportItems);
        assertPartial(report.reportItems);
    }

    @Test
    public void anOrderNumberedBeforeTheSiteSwitchedToAlphanumericIsFoundByItsLabNumber() throws Exception {
        validateLabNumbersAs(AccessionFormat.ALPHANUM, AlphanumAccessionValidator.class);

        PatientCILNSPClinical_vreduit report = statusReportFor(LEGACY_LAB_NO);

        assertFalse(report.errorFound);
        assertOrderRowsCarry(LEGACY_LAB_NO, report.reportItems);
    }

    @Test
    public void anAlphanumericOrderIsFoundByItsLabNumberAfterTheSiteSwitchedAway() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.sample SET accession_number = ? WHERE id = ?", ALPHANUM_LAB_NO, SAMPLE);
        validateLabNumbersAs(AccessionFormat.SITEYEARNUM, SiteYearAccessionValidator.class);

        PatientCILNSPClinical_vreduit report = statusReportFor(ALPHANUM_LAB_NO);

        assertFalse(report.errorFound);
        assertOrderRowsCarry(ALPHANUM_LAB_NO, report.reportItems);
    }

    /** A control: a number in another format that no order holds is not found. */
    @Test
    public void aLabNumberNoOrderHoldsInAnotherFormatIsStillNotFound() throws Exception {
        validateLabNumbersAs(AccessionFormat.ALPHANUM, AlphanumAccessionValidator.class);

        PatientCILNSPClinical_vreduit report = statusReportFor("V1RPT0000009399");

        assertTrue(report.errorFound);
        assertTrue(report.reportItems == null || report.reportItems.isEmpty());
    }

    /**
     * The national lab footer follows the site's configuration name as it is when
     * the report runs, as the other report settings do.
     */
    @Test
    public void theNationalLabFooterFollowsTheSitesConfigurationName() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.configurationName, "CI LNSP");
        assertEquals("CILNSPFooter.jasper", statusReport().reportParameters.get("footerName"));
        assertEquals("CILNSPFooter.jasper", cilnspReport().reportParameters.get("footerName"));

        ConfigurationProperties.getInstance().setPropertyValue(Property.configurationName, "Haiti Clinical");
        assertEquals("", statusReport().reportParameters.get("footerName"));
    }

    /**
     * A site prefix made only of digits cannot be told from a numeric lab number by
     * its shape, so the site's own prefix decides.
     */
    @Test
    public void anAllDigitPrefixIsGroupedOnlyWhenItIsTheSitesPrefix() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ALPHANUM_ACCESSION_PREFIX, "CPHL");
        assertEquals("260000001", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("260000001"));

        ConfigurationProperties.getInstance().setPropertyValue(Property.ALPHANUM_ACCESSION_PREFIX, "0");
        assertEquals("26-0-000-001", AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay("260000001"));
    }

    /**
     * The format check of the site's validator, built without the generator beans
     * its constructor looks up: the test context has none.
     */
    private void validateLabNumbersAs(AccessionFormat format, Class<? extends IAccessionNumberValidator> validator)
            throws Exception {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat, format.toString());
        ConfigurationProperties.getInstance().setPropertyValue(Property.ACCESSION_NUMBER_VALIDATE, "true");
        when(accessionNumberValidatorFactory.getValidator(AccessionFormat.GENERAL))
                .thenReturn(mock(validator, CALLS_REAL_METHODS));
    }

    private void useAlphanumericLabNumbers() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat,
                AccessionFormat.ALPHANUM.toString());
        jdbcTemplate.update("UPDATE clinlims.sample SET accession_number = ? WHERE id = ?", ALPHANUM_LAB_NO, SAMPLE);
    }

    private void referUrea() {
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, short_name, is_active, lastupdated)"
                + " VALUES (?, 'Queen Mary Reference Lab', 'QMRL', 'Y', now())", REFERRAL_LAB);
        jdbcTemplate.update("UPDATE clinlims.analysis SET referred_out = true WHERE id = ?", REFERRED_ANALYSIS);
        jdbcTemplate.update(
                "INSERT INTO clinlims.referral (id, analysis_id, organization_id, organization_name,"
                        + " referral_type_id, status, referral_request_date, canceled, lastupdated)"
                        + " VALUES (?, ?, ?, 'Queen Mary Reference Lab',"
                        + " (SELECT min(id) FROM clinlims.referral_type), 'SENT', now(), false, now())",
                REFERRAL, REFERRED_ANALYSIS, REFERRAL_LAB);
    }

    /** The reference lab's result is the referred analysis's own result row. */
    private void addReferralResult(String value) {
        jdbcTemplate.update("INSERT INTO clinlims.result (id, analysis_id, value, result_type, is_reportable,"
                + " lastupdated) VALUES (?, ?, ?, 'N', 'Y', now())", REFERRAL_RESULT, REFERRED_ANALYSIS, value);
        jdbcTemplate.update("INSERT INTO clinlims.referral_result (id, referral_id, test_id, result_id, lastupdated)"
                + " VALUES (?, ?, 9302, ?, now())", REFERRAL, REFERRAL, REFERRAL_RESULT);
    }

    private void removeReferral() {
        jdbcTemplate.update("DELETE FROM clinlims.referral_result WHERE id = ?", REFERRAL);
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE id = ?", REFERRAL_RESULT);
        jdbcTemplate.update("DELETE FROM clinlims.referral WHERE id = ?", REFERRAL);
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id = ?", REFERRAL_LAB);
    }

    private PatientCILNSPClinical_vreduit statusReport() {
        PatientCILNSPClinical_vreduit report = new PatientCILNSPClinical_vreduit() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        report.initializeReport(orderForm());
        return report;
    }

    private PatientClinicalReport clinicalReport() {
        PatientClinicalReport report = new PatientClinicalReport() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        report.initializeReport(orderForm());
        return report;
    }

    private PatientCILNSPClinical cilnspReport() {
        PatientCILNSPClinical report = new PatientCILNSPClinical() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        report.initializeReport(orderForm());
        return report;
    }

    private PatientCILNSPClinical_vreduit statusReportFor(String labNumber) {
        PatientCILNSPClinical_vreduit report = new PatientCILNSPClinical_vreduit() {
            @Override
            protected List<Analysis> filterAnalysesForReportUser(List<Analysis> analyses) {
                return analyses;
            }
        };
        ReportForm form = new ReportForm();
        form.setAccessionDirect(labNumber);
        report.initializeReport(form);
        return report;
    }

    private static ReportForm orderForm() {
        ReportForm form = new ReportForm();
        form.setAnalysisIds(List.of("9301"));
        return form;
    }

    private static void assertOrderRowsCarryTheDisplayNumber(List<ClinicalPatientData> items) {
        assertOrderRowsCarry(ALPHANUM_DISPLAY, items);
    }

    private static void assertOrderRowsCarry(String labNumber, List<ClinicalPatientData> items) {
        assertNotNull(items);
        assertFalse(items.isEmpty());
        for (ClinicalPatientData item : items) {
            assertEquals(item.getTestName(), labNumber, item.getAccessionNumber());
        }
    }

    private static void assertEveryRowCarriesTheOrderDate(List<ClinicalPatientData> items) {
        assertTrue(items.stream().anyMatch(item -> item.getReferralResult() != null));
        String orderDate = items.get(0).getOrderDate();
        assertFalse(orderDate == null || orderDate.isBlank());
        for (ClinicalPatientData item : items) {
            assertEquals(item.getTestName(), orderDate, item.getOrderDate());
        }
    }

    private static void assertPartial(List<ClinicalPatientData> items) {
        String partial = MessageUtil.getMessage("report.status.partial");
        for (ClinicalPatientData item : items) {
            assertEquals(item.getTestName(), partial, item.getCompleteFlag());
        }
    }
}
