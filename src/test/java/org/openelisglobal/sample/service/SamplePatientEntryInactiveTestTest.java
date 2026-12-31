package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1415: an order save refuses a new test whose lab unit, or the test
 * itself, is inactive, and says which test and why, instead of saving the order
 * without it. Work already on the order is never blocked.
 */
@Transactional
public class SamplePatientEntryInactiveTestTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private SamplePatientEntryService samplePatientEntryService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private TestService testService;

    @Autowired
    private TestSectionService testSectionService;

    private String userId;
    private Patient patient;
    private TypeOfSample sampleType;
    private TestSection labUnit;
    private org.openelisglobal.test.valueholder.Test test;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        userId = fixtures.defaultUserId();
        fixtures.ensureRequiredWorkflowStatuses();
        patient = fixtures.createPatient("OGC1415");
        sampleType = fixtures.getOrCreateActiveSampleType();
        labUnit = fixtures.createLabUnit();
        test = fixtures.createCatalogTest();
        test.setTestSection(labUnit);
        test.setSysUserId(userId);
        testService.update(test);
    }

    @Test
    public void aTestInAnInactiveLabUnitIsRefusedWithTheTestAndUnitNamed() {
        deactivateLabUnit();

        String message = refusal(newSample());

        assertTrue(message, message.contains(testName()));
        assertTrue(message, message.contains(labUnit.getLocalizedName()));
        assertTrue(message, message.contains("lab unit"));
    }

    @Test
    public void anInactiveTestIsRefusedWithTheTestNamed() {
        org.openelisglobal.test.valueholder.Test current = testService.get(test.getId());
        current.setIsActive("N");
        current.setSysUserId(userId);
        testService.update(current);

        String message = refusal(newSample());

        assertTrue(message, message.contains(testName()));
        assertTrue(message, message.contains("the test is inactive"));
    }

    @Test
    public void aTestAlreadyOnTheOrderIsKeptWhenItsLabUnitIsSwitchedOffLater() {
        Sample sample = newSample();
        SamplePatientUpdateData firstSave = orderUpdate(sample, null);
        persist(firstSave);
        SampleItem item = firstSave.getSampleItemsTests().getFirst().item;
        Analysis ordered = analysisService.getAnalysisBySampleItemAndTest(item.getId(), test.getId());
        assertNotNull(ordered);

        deactivateLabUnit();
        persist(orderUpdate(sample, item.getId()));

        Analysis kept = analysisService.getAnalysisBySampleItemAndTest(item.getId(), test.getId());
        assertEquals(ordered.getId(), kept.getId());
    }

    @Test
    public void aTestInAnActiveLabUnitIsOrdered() {
        SamplePatientUpdateData save = orderUpdate(newSample(), null);

        persist(save);

        SampleItem item = save.getSampleItemsTests().getFirst().item;
        assertNotNull(analysisService.getAnalysisBySampleItemAndTest(item.getId(), test.getId()));
    }

    private void deactivateLabUnit() {
        labUnit.setIsActive("N");
        labUnit.setSysUserId(userId);
        testSectionService.update(labUnit);
    }

    private String testName() {
        return TestServiceImpl.getUserLocalizedTestName(testService.get(test.getId()));
    }

    private String refusal(Sample sample) {
        try {
            persist(orderUpdate(sample, null));
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        fail("the order was saved with a test that can no longer be ordered");
        return null;
    }

    private Sample newSample() {
        Sample sample = new Sample();
        sample.setAccessionNumber("IT" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        sample.setEnteredDate(new Date(System.currentTimeMillis()));
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(fixtures.ensureSampleEnteredStatus());
        sample.setSysUserId(userId);
        return sample;
    }

    private SamplePatientUpdateData orderUpdate(Sample sample, String existingSampleItemId) {
        String itemIdAttribute = existingSampleItemId == null ? "" : " sampleItemId='" + existingSampleItemId + "'";
        String sampleXml = "<samples><sample sampleID='" + sampleType.getId() + "' tests='" + test.getId()
                + "' testSectionMap='' testSampleTypeMap='' panels='' date='' time='' initialConditionIds=''"
                + itemIdAttribute + "/></samples>";
        SampleAddService sampleAddService = new SampleAddService(sampleXml, userId, sample, "");

        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());
        return updateData;
    }

    private void persist(SamplePatientUpdateData updateData) {
        PatientManagementInfo patientInfo = new PatientManagementInfo();
        patientInfo.setPatientPK(patient.getId());
        SamplePatientEntryForm form = new SamplePatientEntryForm();
        form.setPatientProperties(patientInfo);

        PatientManagementUpdate patientUpdate = SpringContext.getBean(PatientManagementUpdate.class);
        samplePatientEntryService.persistData(updateData, patientUpdate, patientInfo, form,
                new MockHttpServletRequest());
    }
}
