package org.openelisglobal.common.services;

import java.util.List;
import java.util.Map;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.ExternalOrderStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.StatusService.RecordStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.config.CacheConfig;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.SimpleKey;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class StatusServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private IStatusService statusService;

    @Autowired
    private ObservationHistoryService observationHistoryService;

    @Autowired
    private ObservationHistoryTypeService observationHistoryTypeService;

    @Autowired
    private StatusOfSampleService statusOfSampleService;

    @Autowired
    private CacheManager cacheManager;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/status_service.xml");
    }

    @Test
    public void testGetAllStatusLookups_shouldReturnCorrectIds() {
        Assert.assertEquals("101", statusService.getStatusID(OrderStatus.Entered));
        Assert.assertEquals("206", statusService.getStatusID(AnalysisStatus.Finalized));
        Assert.assertEquals("301", statusService.getStatusID(SampleStatus.Entered));
        Assert.assertEquals("401", statusService.getStatusID(ExternalOrderStatus.Entered));

        Assert.assertEquals("1", statusService.getDictionaryID(RecordStatus.NotRegistered));
        Assert.assertEquals("2", statusService.getDictionaryID(RecordStatus.InitialRegistration));
        Assert.assertEquals("3", statusService.getDictionaryID(RecordStatus.ValidationRegistration));
    }

    @Test
    public void testMatches_shouldReturnTrueForMatchingStatus() {
        Assert.assertTrue(statusService.matches("101", OrderStatus.Entered));
        Assert.assertFalse(statusService.matches("101", OrderStatus.Finished));

        Assert.assertTrue(statusService.matches("206", AnalysisStatus.Finalized));
        Assert.assertTrue(statusService.matches("301", SampleStatus.Entered));
        Assert.assertTrue(statusService.matches("401", ExternalOrderStatus.Entered));
    }

    @Test
    public void testGetStatusName_shouldReturnConfiguredNamesWhenNotLocalized() {
        Assert.assertEquals("Test Entered", statusService.getStatusName(OrderStatus.Entered));
        Assert.assertEquals("Finalized", statusService.getStatusName(AnalysisStatus.Finalized));
        Assert.assertEquals("SampleEntered", statusService.getStatusName(SampleStatus.Entered));
        Assert.assertEquals("Entered", statusService.getStatusName(ExternalOrderStatus.Entered));
        Assert.assertEquals("Not Start", statusService.getStatusName(RecordStatus.NotRegistered));
    }

    @Test
    public void testGetStatusForIDReverseLookup_shouldReturnCorrectEnums() {
        Assert.assertEquals(OrderStatus.Entered, statusService.getOrderStatusForID("101"));
        Assert.assertEquals(AnalysisStatus.Finalized, statusService.getAnalysisStatusForID("206"));
        Assert.assertEquals(SampleStatus.Entered, statusService.getSampleStatusForID("301"));
        Assert.assertEquals(ExternalOrderStatus.Entered, statusService.getExternalOrderStatusForID("401"));
        Assert.assertEquals(RecordStatus.NotRegistered, statusService.getRecordStatusForID("1"));

        Assert.assertEquals("Test Entered", statusService.getStatusNameFromId("101"));
        Assert.assertEquals("Finalized", statusService.getStatusNameFromId("206"));
    }

    @Test
    public void testStatusSetForSampleId_shouldBuildAggregatedSet() {
        StatusSet statusSet = statusService.getStatusSetForSampleId("6000");

        Assert.assertEquals("6000", statusSet.getSampleId());
        Assert.assertEquals("5000", statusSet.getPatientId());
        Assert.assertEquals(OrderStatus.Entered, statusSet.getSampleStatus());

        Map<Analysis, AnalysisStatus> analysisMap = statusSet.getAnalysisStatus();
        Assert.assertEquals(1, analysisMap.size());

        Map.Entry<Analysis, AnalysisStatus> entry = analysisMap.entrySet().iterator().next();
        Assert.assertEquals("9000", entry.getKey().getId());
        Assert.assertEquals(AnalysisStatus.Finalized, entry.getValue());
    }

    @Test
    public void testStatusSetForAccessionNumber_shouldBuildAggregatedSet() {
        StatusSet statusSet = statusService.getStatusSetForAccessionNumber("123456789");

        Assert.assertEquals("6000", statusSet.getSampleId());
        Assert.assertEquals("5000", statusSet.getPatientId());
        Assert.assertEquals(OrderStatus.Entered, statusSet.getSampleStatus());

        Map<Analysis, AnalysisStatus> analysisMap = statusSet.getAnalysisStatus();
        Assert.assertEquals(1, analysisMap.size());

        Map.Entry<Analysis, AnalysisStatus> entry = analysisMap.entrySet().iterator().next();
        Assert.assertEquals("9000", entry.getKey().getId());
        Assert.assertEquals(AnalysisStatus.Finalized, entry.getValue());
    }

    @Test
    public void testPersistRecordStatus_shouldCreateObservationHistoryRecords() {
        Sample sample = new Sample();
        sample.setId("6000");

        Patient patient = new Patient();
        patient.setId("5000");

        statusService.persistRecordStatusForSample(sample, RecordStatus.InitialRegistration, patient,
                RecordStatus.ValidationRegistration, TEST_SYS_USER_ID);

        List<ObservationHistory> obsList = observationHistoryService.getAll(patient, sample);
        Assert.assertEquals(2, obsList.size());

        boolean foundSampleRec = false;
        boolean foundPatientRec = false;

        // Resolve the type ids the same way the service does, by name: this schema
        // seeds these types too, so their ids are not the fixture's.
        String sampleRecordStatusId = observationHistoryTypeService.getByName("SampleRecordStatus").getId();
        String patientRecordStatusId = observationHistoryTypeService.getByName("PatientRecordStatus").getId();

        for (ObservationHistory obs : obsList) {
            if (sampleRecordStatusId.equals(obs.getObservationHistoryTypeId())) {
                Assert.assertEquals("2", obs.getValue()); // Init Ent dict ID
                foundSampleRec = true;
            } else if (patientRecordStatusId.equals(obs.getObservationHistoryTypeId())) {
                Assert.assertEquals("3", obs.getValue()); // Valid Ent dict ID
                foundPatientRec = true;
            }
        }

        Assert.assertTrue("Sample record status not found", foundSampleRec);
        Assert.assertTrue("Patient record status not found", foundPatientRec);
    }

    @Test
    public void testDeleteRecordStatus_shouldRemoveObservationHistoryRecords() {
        Sample sample = new Sample();
        sample.setId("6000");

        Patient patient = new Patient();
        patient.setId("5000");

        statusService.persistRecordStatusForSample(sample, RecordStatus.InitialRegistration, patient,
                RecordStatus.ValidationRegistration, TEST_SYS_USER_ID);

        List<ObservationHistory> beforeDelete = observationHistoryService.getAll(patient, sample);
        Assert.assertEquals(2, beforeDelete.size());

        statusService.deleteRecordStatus(sample, patient, TEST_SYS_USER_ID);

        List<ObservationHistory> afterDelete = observationHistoryService.getAll(patient, sample);
        Assert.assertEquals(0, afterDelete.size());
    }

    @Test
    public void testInsertingAStatus_shouldEvictTheCachedLookups() {
        Assert.assertEquals("-1", statusService.getStatusID(AnalysisStatus.RejectedByReferenceLab));

        // Written through the service, with no refreshCache(): the write itself
        // must evict, or the cached "-1" would still be served.
        StatusOfSample rejectedByReferenceLab = new StatusOfSample();
        rejectedByReferenceLab.setStatusOfSampleName("RejectedByReferenceLab");
        rejectedByReferenceLab.setDescription("RejectedByReferenceLab");
        rejectedByReferenceLab.setStatusType("ANALYSIS");
        rejectedByReferenceLab.setCode("99");
        rejectedByReferenceLab.setIsActive("Y");
        rejectedByReferenceLab.setSysUserId(TEST_SYS_USER_ID);
        String id = statusOfSampleService.insert(rejectedByReferenceLab);

        Assert.assertEquals(id, statusService.getStatusID(AnalysisStatus.RejectedByReferenceLab));
    }

    @Test
    public void testRefreshCache_shouldEvictTheCachedStatuses() {
        statusService.getStatusID(OrderStatus.Entered);
        Cache statuses = cacheManager.getCache(CacheConfig.STATUSES);
        Assert.assertNotNull(statuses.get(SimpleKey.EMPTY));

        statusService.refreshCache();

        Assert.assertNull(statuses.get(SimpleKey.EMPTY));
        Assert.assertEquals("Test Entered", statusService.getStatusNameFromId("101"));
    }
}
