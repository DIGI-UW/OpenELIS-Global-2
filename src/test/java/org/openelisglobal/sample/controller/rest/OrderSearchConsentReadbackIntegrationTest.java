package org.openelisglobal.sample.controller.rest;

import static org.junit.Assert.assertEquals;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.sample.service.PatientManagementUpdate;
import org.openelisglobal.sample.service.SamplePatientEntryService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * The order read-back carries the informed consent recorded on the order, so a
 * step that reopens it (Prepare Samples) shows the consent as given instead of
 * asking for it again (OGC-1239).
 */
@Transactional
public class OrderSearchConsentReadbackIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private SamplePatientEntryService samplePatientEntryService;

    @Autowired
    private TestService testService;

    @Autowired
    private OrderSearchRestController orderSearchRestController;

    private String userId;
    private Patient patient;
    private TypeOfSample sampleType;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        userId = fixtures.defaultUserId();
        patient = fixtures.createPatient("CNSRB");
        sampleType = fixtures.createTypeOfSample();
    }

    @Test
    public void anOrderWithConsentReadsBackTheConsentAndItsRecord() {
        Timestamp recordedAt = Timestamp.from(Instant.parse("2026-11-30T09:00:00Z"));
        Sample sample = newSample();
        sample.setConsentGiven(true);
        sample.setConsentFormReference("CF-2026-01239");
        sample.setConsentRecordedAt(recordedAt);
        sample.setConsentRecordedBy("Nurse Aber");
        persist(sample);

        Map<String, Object> items = sampleOrderItems(sample.getAccessionNumber());

        assertEquals(Boolean.TRUE, items.get("consentGiven"));
        assertEquals("CF-2026-01239", items.get("consentFormReference"));
        assertEquals("Nurse Aber", items.get("consentRecordedBy"));
        assertEquals(DateUtil.convertTimestampToStringDate(recordedAt), items.get("consentRecordedAt"));
    }

    @Test
    public void anOrderWithoutConsentReadsBackNoConsent() {
        Sample sample = newSample();
        persist(sample);

        Map<String, Object> items = sampleOrderItems(sample.getAccessionNumber());

        assertEquals(Boolean.FALSE, items.get("consentGiven"));
        assertEquals("", items.get("consentFormReference"));
        assertEquals("", items.get("consentRecordedBy"));
        assertEquals("", items.get("consentRecordedAt"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sampleOrderItems(String labNumber) {
        ResponseEntity<Map<String, Object>> response = orderSearchRestController.searchOrder(labNumber,
                new MockHttpServletRequest());
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return (Map<String, Object>) response.getBody().get("sampleOrderItems");
    }

    private Sample newSample() {
        Sample sample = new Sample();
        sample.setAccessionNumber("CRB" + UUID.randomUUID().toString().replace("-", "").substring(0, 9));
        sample.setEnteredDate(new Date(System.currentTimeMillis()));
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(fixtures.ensureSampleEnteredStatus());
        sample.setSysUserId(userId);
        return sample;
    }

    private void persist(Sample sample) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        test.setName("ConsentReadbackIT " + suffix);
        test.setDescription("ConsentReadbackIT " + suffix);
        test.setIsActive("Y");
        test.setGuid(UUID.randomUUID().toString());
        test.setDomain("CLINICAL");
        test.setOrderable(true);
        test.setSysUserId(userId);
        testService.insert(test);

        String sampleXml = "<samples><sample sampleID='1' typeId='" + sampleType.getId()
                + "' sampleItemId='' clientKey='' tests='" + test.getId()
                + "' panels='' testSectionMap='' testSampleTypeMap='' rejected='false'/></samples>";
        SamplePatientEntryForm form = new SamplePatientEntryForm();
        SampleAddService sampleAddService = new SampleAddService(sampleXml, userId, sample, "");
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());

        PatientManagementInfo patientInfo = new PatientManagementInfo();
        patientInfo.setPatientPK(patient.getId());
        form.setPatientProperties(patientInfo);

        PatientManagementUpdate patientUpdate = SpringContext.getBean(PatientManagementUpdate.class);
        samplePatientEntryService.persistData(updateData, patientUpdate, patientInfo, form,
                new MockHttpServletRequest());
    }
}
