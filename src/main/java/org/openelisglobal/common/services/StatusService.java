/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) ITECH, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.common.services;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.config.CacheConfig;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory.ValueType;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@DependsOn("liquibase")
public class StatusService implements IStatusService {
    public enum OrderStatus {
        Entered, Started, Finished, NonConforming_depricated
    }

    public enum AnalysisStatus {
        SampleRejected, NotStarted, Canceled, TechnicalAcceptance, TechnicalRejected, BiologistRejected,
        NonConforming_depricated, Finalized, RejectedByReferenceLab
    }

    public enum RecordStatus {
        NotRegistered, InitialRegistration, ValidationRegistration
    }

    public enum SampleStatus {
        SampleRejected, Entered, Canceled, Disposed
    }

    public enum StatusType {
        Analysis, Sample, Order, SampleEntry, PatientEntry
    }

    public enum ExternalOrderStatus {
        // AwaitingSpecimen (OGC-1145 FR-8): queued like Entered, but flags that
        // the coded test runs on several sample types and the message carried no
        // specimen — the accessioner resolves it via the order-entry chooser.
        Entered, Cancelled, Realized, NonConforming, AwaitingSpecimen
    }

    /**
     * The status lookup tables, built once by {@link #loadStatusMaps()} and held in
     * the {@link CacheConfig#STATUSES} cache. Not modified after it is built.
     */
    static final class StatusMaps {
        final Map<String, OrderStatus> idToOrderStatusMap = new HashMap<>();
        final Map<String, SampleStatus> idToSampleStatusMap = new HashMap<>();
        final Map<String, AnalysisStatus> idToAnalysisStatusMap = new HashMap<>();
        final Map<String, RecordStatus> idToRecordStatusMap = new HashMap<>();
        final Map<String, ExternalOrderStatus> idToExternalOrderStatusMap = new HashMap<>();

        final Map<OrderStatus, StatusOfSample> orderStatusToObjectMap = new HashMap<>();
        final Map<SampleStatus, StatusOfSample> sampleStatusToObjectMap = new HashMap<>();
        final Map<AnalysisStatus, StatusOfSample> analysisStatusToObjectMap = new HashMap<>();
        final Map<RecordStatus, Dictionary> recordStatusToObjectMap = new HashMap<>();
        final Map<ExternalOrderStatus, StatusOfSample> externalOrderStatusToObjectMap = new HashMap<>();

        String orderRecordStatusID;
        String patientRecordStatusID;
    }

    // Calls to the cached loader must go through the Spring proxy; a call on
    // "this" would skip the cache.
    @Autowired
    @Lazy
    private StatusService self;

    @Autowired
    ObservationHistoryService observationHistoryService;
    @Autowired
    SampleService sampleService;
    @Autowired
    StatusOfSampleService statusOfSampleService;
    @Autowired
    DictionaryService dictionaryService;
    @Autowired
    ObservationHistoryTypeService observationTypeService;
    @Autowired
    AnalysisService analysisService;
    @Autowired
    SampleHumanService sampleHumanService;

    /**
     * Loads the status lookup tables on first use, in a read-only transaction. Not
     * for callers outside this class: use the lookup methods.
     */
    @Cacheable(CacheConfig.STATUSES)
    @Transactional(readOnly = true)
    public StatusMaps loadStatusMaps() {
        StatusMaps maps = new StatusMaps();

        buildStatusToIdMaps(maps);

        // now put everything in the reverse map
        buildIdToStatusMapsFromStatusToIdMaps(maps);

        getObservationHistoryTypeIDs(maps);

        return maps;
    }

    private StatusMaps statusMaps() {
        return self.loadStatusMaps();
    }

    public static IStatusService getInstance() {
        return SpringContext.getBean(IStatusService.class);
    }

    @Override
    public boolean matches(String id, SampleStatus sampleStatus) {
        return getStatusID(sampleStatus).equals(id);
    }

    @Override
    public boolean matches(String id, AnalysisStatus analysisStatus) {
        return getStatusID(analysisStatus).equals(id);
    }

    @Override
    public boolean matches(String id, OrderStatus orderStatus) {
        return getStatusID(orderStatus).equals(id);
    }

    @Override
    public boolean matches(String id, ExternalOrderStatus externalOrderStatus) {
        return getStatusID(externalOrderStatus).equals(id);
    }

    @Override
    public String getStatusID(OrderStatus statusType) {
        StatusOfSample status = statusMaps().orderStatusToObjectMap.get(statusType);
        return status == null ? "-1" : status.getId();
    }

    @Override
    public String getStatusID(SampleStatus statusType) {
        StatusOfSample status = statusMaps().sampleStatusToObjectMap.get(statusType);
        return status == null ? "-1" : status.getId();
    }

    @Override
    public String getStatusID(AnalysisStatus statusType) {
        StatusOfSample status = statusMaps().analysisStatusToObjectMap.get(statusType);
        return status == null ? "-1" : status.getId();
    }

    @Override
    public String getStatusID(ExternalOrderStatus statusType) {
        StatusOfSample status = statusMaps().externalOrderStatusToObjectMap.get(statusType);
        return status == null ? "-1" : status.getId();
    }

    @Override
    public String getStatusName(RecordStatus statusType) {
        Dictionary dictionary = statusMaps().recordStatusToObjectMap.get(statusType);
        return dictionary == null ? "unknown" : dictionary.getLocalizedName();
    }

    @Override
    public String getStatusName(OrderStatus statusType) {
        StatusOfSample status = statusMaps().orderStatusToObjectMap.get(statusType);
        return status == null ? "unknown" : status.getLocalizedName();
    }

    @Override
    public String getStatusName(SampleStatus statusType) {
        StatusOfSample status = statusMaps().sampleStatusToObjectMap.get(statusType);
        return status == null ? "unknown" : status.getLocalizedName();
    }

    @Override
    public String getStatusName(AnalysisStatus statusType) {
        StatusOfSample status = statusMaps().analysisStatusToObjectMap.get(statusType);
        return status == null ? "unknown" : status.getLocalizedName();
    }

    @Override
    public String getStatusName(ExternalOrderStatus statusType) {
        StatusOfSample status = statusMaps().externalOrderStatusToObjectMap.get(statusType);
        return status == null ? "unknown" : status.getLocalizedName();
    }

    @Override
    public String getDictionaryID(RecordStatus statusType) {
        Dictionary dictionary = statusMaps().recordStatusToObjectMap.get(statusType);
        return dictionary == null ? "-1" : dictionary.getId();
    }

    @Override
    public OrderStatus getOrderStatusForID(String id) {
        return statusMaps().idToOrderStatusMap.get(id);
    }

    @Override
    public SampleStatus getSampleStatusForID(String id) {
        return statusMaps().idToSampleStatusMap.get(id);
    }

    @Override
    public AnalysisStatus getAnalysisStatusForID(String id) {
        return statusMaps().idToAnalysisStatusMap.get(id);
    }

    @Override
    public ExternalOrderStatus getExternalOrderStatusForID(String id) {
        return statusMaps().idToExternalOrderStatusMap.get(id);
    }

    @Override
    public RecordStatus getRecordStatusForID(String id) {
        return statusMaps().idToRecordStatusMap.get(id);
    }

    @Override
    @Transactional(readOnly = true)
    public StatusSet getStatusSetForSampleId(String sampleId) {
        Sample sample = new Sample();
        sample.setId(sampleId);

        sampleService.getData(sample);

        return buildStatusSet(sample);
    }

    @Override
    @Transactional(readOnly = true)
    public StatusSet getStatusSetForAccessionNumber(String accessionNumber) {
        if (GenericValidator.isBlankOrNull(accessionNumber)) {
            return new StatusSet();
        }

        Sample sample = sampleService.getSampleByAccessionNumber(accessionNumber);

        return buildStatusSet(sample);
    }

    /*
     * Preconditions: It is called within a transaction Both the patient and sample
     * ids are valid
     *
     * For now it will fail silently Either sampleStatus or patient status may be
     * null
     */
    @Override
    @Transactional
    public void persistRecordStatusForSample(Sample sample, RecordStatus recordStatus, Patient patient,
            RecordStatus patientStatus, String sysUserId) {

        if (sample == null || patient == null) {
            return;
        }

        // Defensive check: can't persist status for entities without IDs
        if (sample.getId() == null || patient.getId() == null) {
            return;
        }

        StatusMaps maps = statusMaps();
        List<ObservationHistory> observationList = observationHistoryService.getAll(patient, sample);

        ObservationHistory sampleRecord = null;
        ObservationHistory patientRecord = null;

        for (ObservationHistory currentHistory : observationList) {
            if (currentHistory.getObservationHistoryTypeId().equals(maps.orderRecordStatusID)) {
                sampleRecord = currentHistory;
            } else if (currentHistory.getObservationHistoryTypeId().equals(maps.patientRecordStatusID)) {
                patientRecord = currentHistory;
            }
        }

        if (recordStatus != null) {
            insertOrUpdateStatus(sample, patient, recordStatus, sysUserId, sampleRecord, maps.orderRecordStatusID);
        }

        if (patientStatus != null) {
            insertOrUpdateStatus(sample, patient, patientStatus, sysUserId, patientRecord, maps.patientRecordStatusID);
        }
    }

    private void insertOrUpdateStatus(Sample sample, Patient patient, RecordStatus status, String sysUserId,
            ObservationHistory record, String historyTypeId) {

        if (record == null) {
            record = new ObservationHistory();
            record.setObservationHistoryTypeId(historyTypeId);
            record.setPatientId(patient.getId());
            record.setSampleId(sample.getId());
            record.setSysUserId(sysUserId);
            record.setValue(getDictionaryID(status));
            record.setValueType(ValueType.DICTIONARY);
            observationHistoryService.insert(record);
        } else {
            record.setSysUserId(sysUserId);
            record.setValue(getDictionaryID(status));
            observationHistoryService.update(record);
        }
    }

    @Override
    @Transactional
    public void deleteRecordStatus(Sample sample, Patient patient, String sysUserId) {

        if (sample == null || patient == null) {
            return;
        }

        StatusMaps maps = statusMaps();
        List<ObservationHistory> observations = observationHistoryService.getAll(patient, sample);

        List<ObservationHistory> records = new ArrayList<>();

        for (ObservationHistory observation : observations) {
            if (observation.getObservationHistoryTypeId().equals(maps.orderRecordStatusID)
                    || observation.getObservationHistoryTypeId().equals(maps.patientRecordStatusID)) {
                observation.setSysUserId(sysUserId);
                records.add(observation);
            }
        }

        observationHistoryService.deleteAll(records);
    }

    @Override
    public String getStatusNameFromId(String id) {
        StatusMaps maps = statusMaps();
        if (maps.idToAnalysisStatusMap.get(id) != null) {
            return getStatusName(maps.idToAnalysisStatusMap.get(id));
        } else if (maps.idToOrderStatusMap.get(id) != null) {
            return getStatusName(maps.idToOrderStatusMap.get(id));
        } else if (maps.idToSampleStatusMap.get(id) != null) {
            return getStatusName(maps.idToSampleStatusMap.get(id));
        } else if (maps.idToRecordStatusMap.get(id) != null) {
            return getStatusName(maps.idToRecordStatusMap.get(id));
        } else if (maps.idToExternalOrderStatusMap.get(id) != null) {
            return getStatusName(maps.idToExternalOrderStatusMap.get(id));
        }
        return null;
    }

    @Override
    @CacheEvict(cacheNames = CacheConfig.STATUSES, allEntries = true)
    public void refreshCache() {
        // the statuses are loaded again on next use
    }

    private void buildStatusToIdMaps(StatusMaps maps) {

        List<StatusOfSample> statusList = statusOfSampleService.getAllStatusOfSamples();

        // sorry about this but it is only done once and until Java 7 we have to
        // use if..else
        for (StatusOfSample status : statusList) {
            if (status.getStatusType().equals("ORDER")) {
                addToOrderMap(maps, status);
            } else if (status.getStatusType().equals("ANALYSIS")) {
                addToAnalysisMap(maps, status);
            } else if (status.getStatusType().equals("SAMPLE")) {
                addToSampleMap(maps, status);
            } else if (status.getStatusType().equals("EXTERNAL_ORDER")) {
                addToExternalOrderMap(maps, status);
            }
        }

        List<Dictionary> dictionaryList = dictionaryService
                .getDictionaryEntrysByCategoryNameLocalizedSort("REC_STATUS");

        for (Dictionary dictionary : dictionaryList) {
            addToRecordMap(maps, dictionary);
        }
    }

    private void addToOrderMap(StatusMaps maps, StatusOfSample status) {
        String name = status.getStatusOfSampleName();

        if (name.equals("Test Entered")) {
            maps.orderStatusToObjectMap.put(OrderStatus.Entered, status);
        } else if (name.equals("Testing Started")) {
            maps.orderStatusToObjectMap.put(OrderStatus.Started, status);
        } else if (name.equals("Testing finished")) {
            maps.orderStatusToObjectMap.put(OrderStatus.Finished, status);
        } else if (name.equals("NonConforming")) {
            maps.orderStatusToObjectMap.put(OrderStatus.NonConforming_depricated, status);
        }
    }

    private void addToAnalysisMap(StatusMaps maps, StatusOfSample status) {
        String name = status.getStatusOfSampleName();

        if (name.equals("Not Tested")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.NotStarted, status);
        } else if (name.equals("Test Canceled")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.Canceled, status);
        } else if (name.equals("Technical Acceptance")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.TechnicalAcceptance, status);
        } else if (name.equals("Technical Rejected")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.TechnicalRejected, status);
        } else if (name.equals("Biologist Rejection")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.BiologistRejected, status);
        } else if (name.equals("Finalized")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.Finalized, status);
        } else if (name.equals("NonConforming")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.NonConforming_depricated, status);
        } else if (name.equals("Sample Rejected")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.SampleRejected, status);
        } else if (name.equals("RejectedByReferenceLab")) {
            maps.analysisStatusToObjectMap.put(AnalysisStatus.RejectedByReferenceLab, status);
        }
    }

    private void addToExternalOrderMap(StatusMaps maps, StatusOfSample status) {
        String name = status.getStatusOfSampleName();

        if (name.equals("Entered")) {
            maps.externalOrderStatusToObjectMap.put(ExternalOrderStatus.Entered, status);
        } else if (name.equals("Cancelled")) {
            maps.externalOrderStatusToObjectMap.put(ExternalOrderStatus.Cancelled, status);
        } else if (name.equals("Realized")) {
            maps.externalOrderStatusToObjectMap.put(ExternalOrderStatus.Realized, status);
        } else if (name.equals("NonConforming")) {
            maps.externalOrderStatusToObjectMap.put(ExternalOrderStatus.NonConforming, status);
        } else if (name.equals("AwaitingSpecimen")) {
            maps.externalOrderStatusToObjectMap.put(ExternalOrderStatus.AwaitingSpecimen, status);
        }
    }

    private void addToSampleMap(StatusMaps maps, StatusOfSample status) {
        String name = status.getStatusOfSampleName();

        if (name.equals("SampleEntered")) {
            maps.sampleStatusToObjectMap.put(SampleStatus.Entered, status);
        } else if (name.equals("SampleCanceled")) {
            maps.sampleStatusToObjectMap.put(SampleStatus.Canceled, status);
        } else if (name.equals("Sample Rejected")) {
            maps.sampleStatusToObjectMap.put(SampleStatus.SampleRejected, status);
        } else if (name.equals("SampleDisposed")) {
            maps.sampleStatusToObjectMap.put(SampleStatus.Disposed, status);
        }
    }

    private void addToRecordMap(StatusMaps maps, Dictionary dictionary) {
        String name = dictionary.getLocalAbbreviation();

        if (name.equals("Not Start")) {
            maps.recordStatusToObjectMap.put(RecordStatus.NotRegistered, dictionary);
        } else if (name.equals("Init Ent")) {
            maps.recordStatusToObjectMap.put(RecordStatus.InitialRegistration, dictionary);
        } else if (name.equals("Valid Ent")) {
            maps.recordStatusToObjectMap.put(RecordStatus.ValidationRegistration, dictionary);
        }
    }

    private void buildIdToStatusMapsFromStatusToIdMaps(StatusMaps maps) {
        for (Entry<OrderStatus, StatusOfSample> status : maps.orderStatusToObjectMap.entrySet()) {
            maps.idToOrderStatusMap.put(status.getValue().getId(), status.getKey());
        }
        for (Entry<SampleStatus, StatusOfSample> status : maps.sampleStatusToObjectMap.entrySet()) {
            maps.idToSampleStatusMap.put(status.getValue().getId(), status.getKey());
        }

        for (Entry<AnalysisStatus, StatusOfSample> status : maps.analysisStatusToObjectMap.entrySet()) {
            maps.idToAnalysisStatusMap.put(status.getValue().getId(), status.getKey());
        }
        for (Entry<RecordStatus, Dictionary> status : maps.recordStatusToObjectMap.entrySet()) {
            maps.idToRecordStatusMap.put(status.getValue().getId(), status.getKey());
        }
        for (Entry<ExternalOrderStatus, StatusOfSample> status : maps.externalOrderStatusToObjectMap.entrySet()) {
            maps.idToExternalOrderStatusMap.put(status.getValue().getId(), status.getKey());
        }
    }

    @Transactional(readOnly = true)
    private void getObservationHistoryTypeIDs(StatusMaps maps) {
        List<ObservationHistoryType> obsrvationTypeList = observationTypeService.getAll();

        for (ObservationHistoryType observationType : obsrvationTypeList) {
            if ("SampleRecordStatus".equals(observationType.getTypeName())) {
                maps.orderRecordStatusID = observationType.getId();
            } else if ("PatientRecordStatus".equals(observationType.getTypeName())) {
                maps.patientRecordStatusID = observationType.getId();
            }
        }
    }

    private StatusSet buildStatusSet(Sample sample) {
        StatusSet statusSet = new StatusSet();
        if (sample == null || sample.getId() == null) {
            statusSet.setPatientRecordStatus(null);
            statusSet.setSampleRecordStatus(null);
        } else {

            statusSet.setSampleStatus(getOrderStatusForID(sample.getStatusId()));

            setAnalysisStatus(statusSet, sample);

            setRecordStatus(statusSet, sample);
        }

        return statusSet;
    }

    @Transactional(readOnly = true)
    private void setAnalysisStatus(StatusSet statusSet, Sample sample) {
        List<Analysis> analysisList = analysisService.getAnalysesBySampleId(sample.getId());

        Map<Analysis, AnalysisStatus> analysisStatusMap = new HashMap<>();

        for (Analysis analysis : analysisList) {
            analysisStatusMap.put(analysis, getAnalysisStatusForID(analysis.getStatusId()));
        }

        statusSet.setAnalysisStatus(analysisStatusMap);
    }

    @Transactional(readOnly = true)
    private void setRecordStatus(StatusSet statusSet, Sample sample) {
        if ("H".equals(sample.getDomain())) {
            SampleHuman sampleHuman = new SampleHuman();
            sampleHuman.setSampleId(sample.getId());
            sampleHuman = sampleHumanService.getDataBySample(sampleHuman);

            String patientId = sampleHuman.getPatientId();

            statusSet.setSampleId(sample.getId());
            statusSet.setPatientId(patientId);

            if (patientId != null) {
                Patient patient = new Patient();
                patient.setId(patientId);

                StatusMaps maps = statusMaps();
                List<ObservationHistory> observations = observationHistoryService.getAll(patient, sample);

                for (ObservationHistory observation : observations) {
                    if (observation.getObservationHistoryTypeId().equals(maps.orderRecordStatusID)) {
                        statusSet.setSampleRecordStatus(getRecordStatusForID(observation.getValue()));
                    } else if (observation.getObservationHistoryTypeId().equals(maps.patientRecordStatusID)) {
                        statusSet.setPatientRecordStatus(getRecordStatusForID(observation.getValue()));
                    }
                }
            }
        }
    }
}
