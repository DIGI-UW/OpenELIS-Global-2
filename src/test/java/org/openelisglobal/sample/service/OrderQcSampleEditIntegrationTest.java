package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;
import org.junit.Before;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.qc.dao.SampleItemQcProfileDAO;
import org.openelisglobal.qc.valueholder.SampleItemQcProfile;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * An order with a QC sample (a duplicate of a field sample, or a control) can
 * be saved again from Enter Order. The QC sample keeps one QC profile: the one
 * written when the order was entered is updated, not inserted a second time.
 */
@Transactional
public class OrderQcSampleEditIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private SamplePatientEntryService samplePatientEntryService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private TestService testService;
    @Autowired
    private SampleItemQcProfileDAO sampleItemQcProfileDAO;

    private String userId;
    private Patient patient;
    private TypeOfSample sampleType;
    private Sample sample;
    private SampleItem fieldSample;
    private SampleItem qcSample;
    private Test test;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        fixtures.ensureRequiredWorkflowStatuses();
        userId = fixtures.defaultUserId();
        patient = fixtures.createPatient("OQE");
        sampleType = fixtures.getOrCreateActiveSampleType();
        fieldSample = fixtures.createSampleWithSampleItem("OQE");
        fieldSample.setTypeOfSample(sampleType);
        sampleItemService.update(fieldSample);
        sample = fieldSample.getSample();

        qcSample = new SampleItem();
        qcSample.setSample(sample);
        qcSample.setSortOrder("2");
        qcSample.setTypeOfSample(sampleType);
        qcSample.setStatusId(fixtures.ensureSampleEnteredStatus());
        qcSample.setSysUserId(userId);
        sampleItemService.insert(qcSample);

        test = fixtures.createCatalogTest();
        test.setTestSection(fixtures.createLabUnit());
        testService.update(test);
        fixtures.createAnalysis(fieldSample, test);
        fixtures.createAnalysis(qcSample, test);
    }

    @org.junit.Test
    public void anOrderSavedAgainKeepsOneDuplicateProfileOnItsFieldSample() {
        save("DUPLICATE", "");

        save("DUPLICATE", "");

        List<SampleItemQcProfile> profiles = profilesOfTheQcSample();
        assertEquals(1, profiles.size());
        assertEquals("DUPLICATE", profiles.getFirst().getQcType());
        assertEquals(Integer.valueOf(fieldSample.getId()), profiles.getFirst().getParentSampleItemId());
    }

    @org.junit.Test
    public void anOrderSavedAgainKeepsTheControlsEditedExpectedValue() {
        save("CONTROL", "12.5");

        save("CONTROL", "13");

        List<SampleItemQcProfile> profiles = profilesOfTheQcSample();
        assertEquals(1, profiles.size());
        assertEquals(0, new BigDecimal("13").compareTo(profiles.getFirst().getExpectedValue()));
    }

    private List<SampleItemQcProfile> profilesOfTheQcSample() {
        return sampleItemQcProfileDAO.findBySampleItemIds(List.of(Integer.valueOf(qcSample.getId())));
    }

    private void save(String qcType, String qcExpectedValue) {
        sample = sampleService.get(sample.getId());
        String samplesXml = "<samples>" + sampleElement(fieldSample, "", "", "")
                + sampleElement(qcSample, qcType, "0", qcExpectedValue) + "</samples>";
        SampleAddService sampleAddService = new SampleAddService(samplesXml, userId, sample, "");
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());
        sample.setEnteredDate(new Date(System.currentTimeMillis()));

        SamplePatientEntryForm form = new SamplePatientEntryForm();
        PatientManagementInfo patientInfo = new PatientManagementInfo();
        patientInfo.setPatientPK(patient.getId());
        form.setPatientProperties(patientInfo);

        samplePatientEntryService.persistData(updateData, SpringContext.getBean(PatientManagementUpdate.class),
                patientInfo, form, new MockHttpServletRequest());
    }

    private String sampleElement(SampleItem item, String qcType, String qcParentSampleIndex, String qcExpectedValue) {
        return "<sample typeId='" + sampleType.getId() + "' sampleItemId='" + item.getId() + "' tests='" + test.getId()
                + "' testSectionMap='' testSampleTypeMap='' panels='' initialConditionIds='' qcType='" + qcType
                + "' qcParentSampleIndex='" + qcParentSampleIndex + "' qcExpectedValue='" + qcExpectedValue + "'/>";
    }
}
