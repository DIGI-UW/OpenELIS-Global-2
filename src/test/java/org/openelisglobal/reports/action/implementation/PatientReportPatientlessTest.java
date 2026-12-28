package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.internationalization.UiMessages;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1192 §2 — patient-scoped reports meet patientless (environmental)
 * samples. Looking the patient up for such a sample must leave the report
 * without a current patient instead of throwing, so the report loop can skip
 * the sample. An order taken without a patient on purpose is the exception: it
 * prints, with its no-patient decision where the patient's name would be
 * (OGC-1239).
 */
public class PatientReportPatientlessTest extends BaseWebContextSensitiveTest {

    @Autowired
    private SampleService sampleService;

    @Autowired
    private SampleOrderOverrideService overrideService;

    @Autowired
    private DataSource dataSource;

    @Rule
    public TemporaryFolder overrides = new TemporaryFolder();

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/order-dashboard-patientless.xml");
        removeNoPatientDecision();
    }

    @After
    public void removeNoPatientDecision() {
        Sample patientless = sampleService.getSampleByAccessionNumber("DASH-0025");
        if (patientless != null) {
            new JdbcTemplate(dataSource).update("DELETE FROM clinlims.sample_order_override WHERE sample_id = ?",
                    Long.valueOf(patientless.getId()));
        }
    }

    private PatientReport reportOn(Sample sample) {
        PatientReport report = new PatientClinicalReport();
        ReflectionTestUtils.setField(report, "currentSample", sample);
        ReflectionTestUtils.invokeMethod(report, "findPatientFromSample");
        ReflectionTestUtils.invokeMethod(report, "findNoPatientDecision");
        return report;
    }

    private String printedName(PatientReport report) {
        ClinicalPatientData data = new ClinicalPatientData();
        ReflectionTestUtils.invokeMethod(report, "setPatientName", data);
        return data.getPatientName();
    }

    private Sample decided(OverrideReasonCode code, String reason) {
        Sample sample = sampleService.getSampleByAccessionNumber("DASH-0025");
        overrideService.record(Long.valueOf(sample.getId()), OverrideType.NO_PATIENT, code, reason, 1L);
        return sample;
    }

    @Test
    public void aSampleWithoutAPatientOrADecisionIsStillSkipped() {
        PatientReport report = reportOn(sampleService.getSampleByAccessionNumber("DASH-0025"));

        assertFalse(ReflectionTestUtils.<Boolean>invokeMethod(report, "hasSubject"));
    }

    @Test
    public void anOrderTakenWithoutAPatientPrintsWithItsReasonAsTheName() {
        PatientReport report = reportOn(decided(OverrideReasonCode.MANUAL, "Unconscious, unidentified"));

        assertTrue(ReflectionTestUtils.<Boolean>invokeMethod(report, "hasSubject"));
        assertEquals("No patient: Unconscious, unidentified", printedName(report));
    }

    @Test
    public void anEqaPanelPrintsAsOne() {
        PatientReport report = reportOn(decided(OverrideReasonCode.EQA, "EQA"));

        assertTrue(ReflectionTestUtils.<Boolean>invokeMethod(report, "hasSubject"));
        assertEquals("No patient (EQA)", printedName(report));
    }

    @Test
    public void aDecisionSavedWithoutAReasonPrintsNoCodeAsIfTyped() {
        PatientReport report = reportOn(decided(OverrideReasonCode.MANUAL, "MANUAL"));

        assertEquals("No patient", printedName(report));
    }

    private static SampleOrderOverride noPatient(OverrideReasonCode code, String reason) {
        SampleOrderOverride decision = new SampleOrderOverride();
        decision.setOverrideType(OverrideType.NO_PATIENT);
        decision.setReasonCode(code);
        decision.setReason(reason);
        return decision;
    }

    @Test
    public void theNoPatientNameIsTheScreensTagInTheReadersLanguage() throws IOException {
        Path directory = overrides.getRoot().toPath();
        Files.writeString(directory.resolve("fr.json"),
                "{\"order.noPatient.badge\": \"Sans patient\", \"order.noPatient.badge.eqa\": \"Sans patient (EEQ)\"}",
                StandardCharsets.UTF_8);
        UiMessages french = UiMessages.forLocale(Locale.FRENCH, directory);

        assertEquals("Sans patient (EEQ)",
                PatientReport.noPatientName(noPatient(OverrideReasonCode.EQA, "EQA"), french));
        assertEquals("Sans patient: Inconscient",
                PatientReport.noPatientName(noPatient(OverrideReasonCode.MANUAL, "Inconscient"), french));
        assertEquals("Sans patient",
                PatientReport.noPatientName(noPatient(OverrideReasonCode.MANUAL, "MANUAL"), french));
    }

    @Test
    public void anOrderWithoutAPatientPrintsNoAddressFromThePatientPrintedBeforeIt() {
        PatientReport report = reportOn(decided(OverrideReasonCode.EQA, "EQA"));
        ReflectionTestUtils.setField(report, "patientDept", "Ouest");
        ReflectionTestUtils.setField(report, "patientCommune", "Delmas");

        ReflectionTestUtils.invokeMethod(report, "findPatientInfo");

        assertEquals("", ReflectionTestUtils.getField(report, "patientDept"));
        assertEquals("", ReflectionTestUtils.getField(report, "patientCommune"));
    }

    @Test
    public void findPatientFromSample_leavesNoCurrentPatient_forAPatientlessSample() {
        PatientReport report = new PatientClinicalReport();
        Sample patientless = sampleService.getSampleByAccessionNumber("DASH-0025");
        assertNotNull(patientless);
        ReflectionTestUtils.setField(report, "currentSample", patientless);
        ReflectionTestUtils.setField(report, "currentPatient", new Patient());

        ReflectionTestUtils.invokeMethod(report, "findPatientFromSample");

        assertNull("a patientless sample must clear the current patient",
                ReflectionTestUtils.getField(report, "currentPatient"));
    }
}
