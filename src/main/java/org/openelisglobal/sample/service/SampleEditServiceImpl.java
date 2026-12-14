package org.openelisglobal.sample.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.RequesterService;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.common.services.SampleAddService.SampleTestCollection;
import org.openelisglobal.common.services.SampleOrderService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.services.registration.ResultUpdateRegister;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dataexchange.orderresult.OrderResponseWorker.Event;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.requester.service.SampleRequesterService;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.result.action.util.ResultSet;
import org.openelisglobal.result.action.util.ResultsUpdateDataSet;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.bean.SampleEditItem;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.form.SampleEditForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.storage.service.SampleStorageService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SampleEditServiceImpl implements SampleEditService {

    private static final Logger logger = LoggerFactory.getLogger(SampleEditServiceImpl.class);

    @PersistenceContext
    private EntityManager entityManager;

    private static final String DEFAULT_ANALYSIS_TYPE = "MANUAL";
    private final String SAMPLE_SUBJECT = "Sample Note";

    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private TestService testService;
    @Autowired
    private ObservationHistoryService observationService;
    @Autowired
    private TestSectionService testSectionService;
    @Autowired
    private PersonService personService;
    @Autowired
    private ProviderService providerService;
    @Autowired
    private SampleRequesterService sampleRequesterService;
    @Autowired
    private OrganizationService organizationService;
    // @Autowired
    // private OrganizationOrganizationTypeService orgOrgTypeService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    TypeOfSampleTestService typeOfSampleTestService;
    @Autowired
    ResultService resultService;
    @Autowired
    SampleHumanService sampleHumanService;
    @Autowired
    UserRoleService userRoleService;
    @Autowired
    NoteService noteService;
    @Autowired
    private SampleStorageService sampleStorageService;
    @Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO microCaseAnalyses;
    @Lazy
    @Autowired
    private SamplePatientEntryService samplePatientEntryService;
    @Lazy
    @Autowired
    private QuestionnaireStorageService questionnaireStorageService;
    private final ThreadLocal<List<String>> updatedAnalysisList = new ThreadLocal<>();

    /**
     * Stores the program answers Modify Order sends (OGC-1239). The page shows the
     * order's program questions with their stored answers and lets the user change
     * them, but the save never stored a change: it said "Successfully saved" and
     * the order kept the answers Enter Order stored. They are now stored the way
     * order entry stores them, under the order's program sample, and sent to the
     * FHIR store once the save commits, since reads prefer that copy and Modify
     * Order has no FHIR transform of its own. A form without a program or without
     * answers leaves the program alone.
     */
    private void saveProgramAnswers(SampleOrderItem orderItems, Sample sample, String sysUserId) {
        QuestionnaireResponse answers = orderItems == null ? null : orderItems.getAdditionalQuestions();
        if (answers == null || GenericValidator.isBlankOrNull(orderItems.getProgramId())) {
            return;
        }
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(sysUserId);
        updateData.setSample(sample);
        updateData.initProgramQuestions(orderItems.getProgramId(), answers);
        samplePatientEntryService.persistProgramSample(updateData);
        questionnaireStorageService.sendQuestionnaireResponseToFhirStoreAfterCommit(answers);
    }

    @Transactional
    @Override
    public void editSample(SampleEditForm form, HttpServletRequest request, Sample updatedSample, boolean sampleChanged,
            String sysUserId) {
        updatedAnalysisList.remove();
        List<SampleEditItem> existingTests = form.getExistingTests() != null ? form.getExistingTests()
                : new ArrayList<>();
        List<Analysis> cancelAnalysisList = createRemoveList(existingTests, sysUserId);
        Map<String, SampleItem> storedSampleItems = new HashMap<>();
        List<SampleItem> updateSampleItemList = createSampleItemUpdateList(existingTests, storedSampleItems, sysUserId);
        List<SampleItem> cancelSampleItemList = createCancelSampleList(existingTests, cancelAnalysisList,
                storedSampleItems, sysUserId);
        List<Analysis> addAnalysisList = createAddAanlysisList(
                form.getPossibleTests() != null ? form.getPossibleTests() : new ArrayList<>(), sysUserId,
                cancelAnalysisList);

        List<IResultUpdate> updaters = ResultUpdateRegister.getRegisteredUpdaters();
        ResultsUpdateDataSet actionDataSet = new ResultsUpdateDataSet(sysUserId);

        if (updatedSample == null) {
            updatedSample = sampleService.getSampleByAccessionNumber(form.getAccessionNumber());
        }
        Sample storedSample = new Sample();
        storedSample.setId(updatedSample.getId());
        sampleService.getData(storedSample);
        if (!Objects.equals(updatedSample.getPriority(), form.getSampleOrderItems().getPriority())) {
            updatedSample.setPriority(form.getSampleOrderItems().getPriority());
            updatedSample.setSysUserId(sysUserId);
            sampleChanged = true;
        }
        String receivedDateForDisplay = updatedSample.getReceivedDateForDisplay();
        String collectionDateFromRecieveDate = null;
        boolean useReceiveDateForCollectionDate = !FormFields.getInstance().useField(Field.CollectionDate);

        if (useReceiveDateForCollectionDate) {
            collectionDateFromRecieveDate = receivedDateForDisplay + " 00:00:00";
        }

        SampleAddService sampleAddService = new SampleAddService(form.getSampleXML(), sysUserId, updatedSample,
                collectionDateFromRecieveDate);
        List<SampleTestCollection> addedSamples = createAddSampleList(form, sampleAddService);

        SampleOrderService sampleOrderService = new SampleOrderService(form.getSampleOrderItems());
        sampleOrderService.setSample(updatedSample);
        SampleOrderService.SampleOrderPersistenceArtifacts orderArtifacts = sampleOrderService
                .getPersistenceArtifacts(updatedSample, sysUserId);

        if (orderArtifacts.getSample() != null) {
            sampleChanged = true;
            updatedSample = orderArtifacts.getSample();
        }

        // Update consent fields from form data including audit fields.
        // A null consentGiven means the form did not include the consent section
        // (e.g., modify-order flow); preserve the persisted values in that case
        // rather than wiping the existing consent record.
        Boolean newConsentGiven = form.getSampleOrderItems().getConsentGiven();
        boolean consentChanged = false;

        if (newConsentGiven != null) {
            String newConsentFormReference = form.getSampleOrderItems().getConsentFormReference();
            String newConsentRecordedAt = form.getSampleOrderItems().getConsentRecordedAt();
            String newConsentRecordedBy = form.getSampleOrderItems().getConsentRecordedBy();

            // Normalize empty strings to null for consistent comparison
            if (newConsentFormReference != null && newConsentFormReference.trim().isEmpty()) {
                newConsentFormReference = null;
            }
            if (newConsentRecordedAt != null && newConsentRecordedAt.trim().isEmpty()) {
                newConsentRecordedAt = null;
            }
            if (newConsentRecordedBy != null && newConsentRecordedBy.trim().isEmpty()) {
                newConsentRecordedBy = null;
            }

            // Check if any consent field has changed — including audit fields, so
            // edits that touch only the recorder name/date still mark the sample dirty.
            Boolean currentConsentGiven = updatedSample.getConsentGiven();
            String currentConsentFormReference = updatedSample.getConsentFormReference();
            String currentConsentRecordedBy = updatedSample.getConsentRecordedBy();
            String currentConsentRecordedAt = updatedSample.getConsentRecordedAt() == null ? null
                    : DateUtil.convertTimestampToStringDate(updatedSample.getConsentRecordedAt());

            consentChanged = !Objects.equals(currentConsentGiven, newConsentGiven)
                    || !Objects.equals(currentConsentFormReference, newConsentFormReference)
                    || !Objects.equals(currentConsentRecordedBy, newConsentRecordedBy)
                    || !Objects.equals(currentConsentRecordedAt, newConsentRecordedAt);

            // Update consent fields
            updatedSample.setConsentGiven(newConsentGiven);
            updatedSample.setConsentFormReference(newConsentFormReference);

            // Update audit fields from form data
            if (Boolean.TRUE.equals(newConsentGiven)) {
                // Set audit fields from form data when consent is given
                if (newConsentRecordedAt != null) {
                    java.sql.Date parsedDate = DateUtil.convertStringDateToSqlDate(newConsentRecordedAt);
                    updatedSample.setConsentRecordedAt(new java.sql.Timestamp(parsedDate.getTime()));
                } else {
                    updatedSample.setConsentRecordedAt(null);
                }
                updatedSample.setConsentRecordedBy(newConsentRecordedBy);
            } else {
                // Clear audit fields when consent is explicitly withdrawn
                updatedSample.setConsentRecordedAt(null);
                updatedSample.setConsentRecordedBy(null);
            }
        }

        sampleChanged = sampleChanged || consentChanged;
        Patient patient = sampleService.getPatient(updatedSample);
        String patientId = patient == null ? null : patient.getId();
        persistProviderData(orderArtifacts);
        SampleHuman sampleHuman = new SampleHuman();
        sampleHuman.setSampleId(updatedSample.getId());
        SampleHuman existingSampleHuman = sampleHumanService.getDataBySample(sampleHuman);
        boolean newSampleHuman = existingSampleHuman == null;
        if (newSampleHuman) {
            existingSampleHuman = new SampleHuman();
        }
        existingSampleHuman.setSysUserId(sysUserId);
        existingSampleHuman.setSampleId(updatedSample.getId());
        existingSampleHuman.setPatientId(patientId);
        if (orderArtifacts.getProvider() != null) {
            existingSampleHuman.setProviderId(orderArtifacts.getProvider().getId());
        } else if (orderArtifacts.getDeletableSamplePersonRequester() != null) {
            existingSampleHuman.setProviderId(null);
        }
        if (newSampleHuman) {
            sampleHumanService.insert(existingSampleHuman);
        } else {
            sampleHumanService.update(existingSampleHuman);
        }

        for (SampleItem sampleItem : updateSampleItemList) {
            updateAgainstStoredState(sampleItem, storedSampleItems);
        }

        List<String> analysisIds = new ArrayList<>();
        for (Analysis analysis : cancelAnalysisList) {
            analysisService.update(analysis);
            addExternalResultsToDeleteList(analysis, patient, updatedSample, actionDataSet);
            analysisIds.add(analysis.getId());
        }

        for (IResultUpdate updater : updaters) {
            updater.postTransactionalCommitUpdate(actionDataSet);
        }

        for (Analysis analysis : addAnalysisList) {
            String analysisId = analysis.getId();
            if (analysisId == null) {
                analysisId = analysisService.insert(analysis);
            } else {
                analysisService.update(analysis);
            }
            analysisIds.add(analysisId);
        }

        for (SampleItem sampleItem : cancelSampleItemList) {
            updateAgainstStoredState(sampleItem, storedSampleItems);
        }

        if (sampleChanged) {
            sampleService.updateAgainst(updatedSample, storedSample);
        }

        saveProgramAnswers(form.getSampleOrderItems(), updatedSample, sysUserId);

        // seems like this is unused
        /*
         * if (paymentObservation != null) {
         * paymentObservation.setPatientId(patient.getId());
         * observationDAO.insertOrUpdateData(paymentObservation); }
         */

        for (SampleTestCollection sampleTestCollection : addedSamples) {
            String sampleId = sampleItemService.insert(sampleTestCollection.item);
            SampleItem savedItem = sampleItemService.get(sampleId);
            if (savedItem.isRejected()) {
                String rejectReasonId = savedItem.getRejectReasonId();
                String currentUserId = savedItem.getSysUserId();
                for (IdValuePair rejectReason : DisplayListService.getInstance().getList(ListType.REJECTION_REASONS)) {
                    if (rejectReasonId.equals(rejectReason.getId())) {
                        Note note = noteService.createSavableNote(savedItem, NoteType.REJECTION_REASON,
                                rejectReason.getValue(), SAMPLE_SUBJECT, currentUserId);
                        noteService.insert(note);
                        break;
                    }
                }
            }

            for (Test test : sampleTestCollection.tests) {
                test = testService.get(test.getId());

                Analysis analysis = populateAnalysis(sampleTestCollection, test,
                        sampleTestCollection.testIdToUserSectionMap.get(test.getId()), sampleAddService);
                String analysisId = analysisService.insert(analysis);
                analysisIds.add(analysisId);
            }

            if (sampleTestCollection.initialSampleConditionIdList != null) {
                for (ObservationHistory observation : sampleTestCollection.initialSampleConditionIdList) {
                    observation.setPatientId(patientId);
                    observation.setSampleItemId(sampleTestCollection.item.getId());
                    observation.setSampleId(sampleTestCollection.item.getSample().getId());
                    observation.setSysUserId(sysUserId);
                    observationService.insert(observation);
                }
            }

            if (sampleTestCollection.sampleNature != null) {
                sampleTestCollection.sampleNature.setPatientId(patientId);
                sampleTestCollection.sampleNature.setSampleItemId(sampleTestCollection.item.getId());
                sampleTestCollection.sampleNature.setSampleId(sampleTestCollection.item.getSample().getId());
                sampleTestCollection.sampleNature.setSysUserId(sysUserId);
                observationService.insert(sampleTestCollection.sampleNature);
            }
        }

        for (ObservationHistory observation : orderArtifacts.getObservations()) {
            observationService.save(observation);
        }

        if (orderArtifacts.getSamplePersonRequester() != null) {
            SampleRequester samplePersonRequester = orderArtifacts.getSamplePersonRequester();
            samplePersonRequester.setRequesterId(orderArtifacts.getProviderPerson().getId());
            sampleRequesterService.save(samplePersonRequester);
        }

        if (orderArtifacts.getProviderOrganization() != null) {
            boolean link = orderArtifacts.getProviderOrganization().getId() == null;
            organizationService.save(orderArtifacts.getProviderOrganization());
            if (link) {
                organizationService.linkOrganizationAndType(orderArtifacts.getProviderOrganization(),
                        RequesterService.REFERRAL_ORG_TYPE_ID);
            }
        }

        if (orderArtifacts.getProviderDepartmentOrganization() != null) {
            boolean link = true;
            String orgTypeId = TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID;
            Organization org = orderArtifacts.getProviderDepartmentOrganization();
            if (org.getOrganizationTypes() != null) {
                if (org.getOrganizationTypes().stream().anyMatch(e -> e.getId().equals(orgTypeId))) {
                    link = false;
                }
            }
            organizationService.save(orderArtifacts.getProviderDepartmentOrganization());
            if (link) {
                organizationService.linkOrganizationAndType(orderArtifacts.getProviderDepartmentOrganization(),
                        orgTypeId);
            }
        }

        if (orderArtifacts.getSampleOrganizationRequester() != null) {
            if (orderArtifacts.getProviderOrganization() != null) {
                orderArtifacts.getSampleOrganizationRequester()
                        .setRequesterId(orderArtifacts.getProviderOrganization().getId());
            }
            sampleRequesterService.save(orderArtifacts.getSampleOrganizationRequester());
        }

        if (orderArtifacts.getSampleOrganizationDepartRequester() != null) {
            if (orderArtifacts.getProviderDepartmentOrganization() != null) {
                orderArtifacts.getSampleOrganizationDepartRequester()
                        .setRequesterId(orderArtifacts.getProviderDepartmentOrganization().getId());
            }
            sampleRequesterService.save(orderArtifacts.getSampleOrganizationDepartRequester());
        }

        if (orderArtifacts.getDeletableSampleOrganizationRequester() != null) {
            sampleRequesterService.delete(orderArtifacts.getDeletableSampleOrganizationRequester());
        }

        if (orderArtifacts.getDeletableSamplePersonRequester() != null) {
            sampleRequesterService.delete(orderArtifacts.getDeletableSamplePersonRequester());
        }

        persistSampleStorageLocation(addedSamples);

        Sample versioned = entityManager.find(Sample.class, updatedSample.getId());
        if (versioned != null) {
            entityManager.lock(versioned, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        }

        request.getSession().setAttribute("lastAccessionNumber", updatedSample.getAccessionNumber());
        request.getSession().setAttribute("lastPatientId", patientId);

        updatedAnalysisList.set(new ArrayList<>(analysisIds));
    }

    private void addExternalResultsToDeleteList(Analysis analysis, Patient patient, Sample updatedSample,
            ResultsUpdateDataSet actionDataSet) {
        List<ResultSet> deletedResults = new ArrayList<>();
        if (!GenericValidator.isBlankOrNull(analysis.getSampleItem().getSample().getReferringId())) {
            List<Result> results = resultService.getResultsByAnalysis(analysis);
            if (results.size() == 0) {
                Result result = createCancelResult(analysis);
                results.add(result);
            }
            for (Result result : results) {
                result.setResultEvent(Event.TESTING_NOT_DONE);

                deletedResults.add(new ResultSet(result, null, null, patient, updatedSample, null, false));
            }
        }
        actionDataSet.setModifiedResults(deletedResults);
    }

    private Result createCancelResult(Analysis analysis) {
        Result result = new Result();
        result.setAnalysis(analysis);
        result.setMinNormal((double) 0);
        result.setMaxNormal((double) 0);
        result.setValue("cancel");
        return result;
    }

    /**
     * Saves an item changed in place against the copy taken before its first
     * change, once: an item both edited and removed is saved twice, and the second
     * save diffs against the item as already saved.
     */
    private void updateAgainstStoredState(SampleItem sampleItem, Map<String, SampleItem> storedSampleItems) {
        SampleItem storedState = storedSampleItems.remove(sampleItem.getId());
        sampleItemService.updateAgainst(sampleItem,
                storedState != null ? storedState : sampleItemService.getStoredCopy(sampleItem.getId()));
    }

    private List<SampleItem> createSampleItemUpdateList(List<SampleEditItem> existingTests,
            Map<String, SampleItem> storedSampleItems, String sysUserId) {
        List<SampleItem> modifyList = new ArrayList<>();

        for (SampleEditItem editItem : existingTests) {
            if (editItem.isSampleItemChanged()) {
                SampleItem sampleItem = sampleItemService.get(editItem.getSampleItemId());
                if (sampleItem != null) {
                    storedSampleItems.putIfAbsent(sampleItem.getId(),
                            sampleItemService.getStoredCopy(sampleItem.getId()));
                    String collectionTime = editItem.getCollectionDate();
                    if (GenericValidator.isBlankOrNull(collectionTime)) {
                        sampleItem.setCollectionDate(null);
                    } else {
                        collectionTime += " " + (GenericValidator.isBlankOrNull(editItem.getCollectionTime()) ? "00:00"
                                : editItem.getCollectionTime());
                        sampleItem.setCollectionDate(DateUtil.convertStringDateToTimestamp(collectionTime));
                    }
                    sampleItem.setSysUserId(sysUserId);
                    modifyList.add(sampleItem);
                }
            }
        }

        return modifyList;
    }

    private Analysis populateAnalysis(SampleTestCollection sampleTestCollection, Test test,
            String userSelectedTestSection, SampleAddService sampleAddService) {
        java.sql.Date collectionDateTime = DateUtil.convertStringDateTimeToSqlDate(sampleTestCollection.collectionDate);
        TestSection testSection = test.getTestSection();
        if (!GenericValidator.isBlankOrNull(userSelectedTestSection)) {
            testSection = testSectionService.get(userSelectedTestSection); // change
        }

        Panel panel = sampleAddService.getPanelForTest(sampleTestCollection, test);

        Analysis analysis = new Analysis();
        analysis.setTest(test);
        analysis.setIsReportable(test.getIsReportable());
        analysis.setAnalysisType(DEFAULT_ANALYSIS_TYPE);
        analysis.setSampleItem(sampleTestCollection.item);
        analysis.setSysUserId(sampleTestCollection.item.getSysUserId());
        analysis.setRevision("0");
        analysis.setStartedDate(collectionDateTime == null ? DateUtil.getNowAsTimestamp()
                : new java.sql.Timestamp(collectionDateTime.getTime()));
        if (sampleTestCollection.item.isRejected()) {
            analysis.setStatusId(
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.SampleRejected));
        } else {
            analysis.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted));
        }
        analysis.setTestSection(testSection);
        analysis.setPanel(panel);
        return analysis;
    }

    private List<SampleTestCollection> createAddSampleList(SampleEditForm form, SampleAddService sampleAddService) {

        String maxAccessionNumber = form.getMaxAccessionNumber();
        if (!GenericValidator.isBlankOrNull(maxAccessionNumber)) {
            // <accession>-<sample item number>; the accession may contain a dash itself
            sampleAddService.setInitialSampleItemOrderValue(
                    Integer.parseInt(maxAccessionNumber.substring(maxAccessionNumber.lastIndexOf('-') + 1)));
        }

        return sampleAddService.createSampleTestCollection();
    }

    /**
     * Cancels every sample item flagged for removal and every analysis the form
     * lists on those items. Rows are grouped by sample item id: the accession
     * number only decorates the first row of each group and the front end sends it
     * as an empty string on the others, so it cannot mark a group boundary.
     */
    private List<SampleItem> createCancelSampleList(List<SampleEditItem> list, List<Analysis> cancelAnalysisList,
            Map<String, SampleItem> storedSampleItems, String sysUserId) {
        List<SampleItem> cancelList = new ArrayList<>();
        Set<String> removedSampleItemIds = new HashSet<>();

        for (SampleEditItem editItem : list) {
            if (editItem.isRemoveSample() && removedSampleItemIds.add(editItem.getSampleItemId())) {
                SampleItem sampleItem = getCancelableSampleItem(editItem, storedSampleItems, sysUserId);
                if (sampleItem != null) {
                    cancelList.add(sampleItem);
                }
            }
        }

        for (SampleEditItem editItem : list) {
            if (removedSampleItemIds.contains(editItem.getSampleItemId())
                    && !cancelAnalysisListContainsId(editItem.getAnalysisId(), cancelAnalysisList)) {
                cancelAnalysisList.add(getCancelableAnalysis(editItem, sysUserId));
            }
        }

        return cancelList;
    }

    private List<Analysis> createAddAanlysisList(List<SampleEditItem> tests, String sysUserId,
            List<Analysis> cancelAnalysisList) {
        List<Analysis> addAnalysisList = new ArrayList<>();

        for (SampleEditItem sampleEditItem : tests) {
            if (sampleEditItem.isAdd()) {
                SampleItem sampleItem = sampleItemService.get(sampleEditItem.getSampleItemId());
                if (isLiveOnItem(sampleItem, sampleEditItem.getTestId(), addAnalysisList, cancelAnalysisList)) {
                    continue;
                }

                Analysis analysis = newOrExistingCanceledAnalysis(sampleEditItem);

                if (analysis.getId() == null) {
                    analysis.setSampleItem(sampleItem);

                    Test test = testService.get(sampleEditItem.getTestId());

                    analysis.setTest(test);
                    analysis.setRevision("0");
                    analysis.setTestSection(test.getTestSection());
                    analysis.setEnteredDate(DateUtil.getNowAsTimestamp());
                    analysis.setIsReportable(test.getIsReportable());
                    analysis.setAnalysisType("MANUAL");
                    analysis.setStartedDate(DateUtil.getNowAsTimestamp());
                }

                analysis.setStatusId(
                        SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted));
                analysis.setSysUserId(sysUserId);

                addAnalysisList.add(analysis);
            }
        }

        return addAnalysisList;
    }

    /**
     * Whether the sample item already carries a live analysis of the test, stored
     * or queued by this same save, so adding it again would order the test twice on
     * the same specimen. Every add is checked, including one that would revive a
     * cancelled analysis next to a live one. An analysis this save cancels does not
     * count: the test may be cancelled and ordered afresh in one edit. Cancelled
     * analyses are told apart by status name, not by the status id cached when this
     * class loaded.
     */
    private boolean isLiveOnItem(SampleItem sampleItem, String testId, List<Analysis> queued,
            List<Analysis> cancelling) {
        for (Analysis analysis : queued) {
            if (analysis.getSampleItem() != null && Objects.equals(analysis.getSampleItem().getId(), sampleItem.getId())
                    && analysis.getTest() != null && Objects.equals(analysis.getTest().getId(), testId)) {
                return true;
            }
        }
        Set<String> cancellingIds = new HashSet<>();
        for (Analysis analysis : cancelling) {
            cancellingIds.add(analysis.getId());
        }
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        for (Analysis analysis : analysisService.getAnalysesBySampleItem(sampleItem)) {
            if (cancellingIds.contains(analysis.getId())
                    || statusService.matches(analysis.getStatusId(), AnalysisStatus.Canceled)) {
                continue;
            }
            if (analysis.getTest() != null && Objects.equals(analysis.getTest().getId(), testId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The cancelled analysis of the test on the item, to revive instead of ordering
     * a new row, or a fresh analysis when there is none. The cancelled status is
     * read from the status service at call time, not from the id cached when this
     * class loaded.
     */
    private Analysis newOrExistingCanceledAnalysis(SampleEditItem sampleEditItem) {
        List<Analysis> canceledAnalysis = analysisService.getAnalysesBySampleItemIdAndStatusId(
                sampleEditItem.getSampleItemId(),
                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled));

        for (Analysis analysis : canceledAnalysis) {
            if (sampleEditItem.getTestId().equals(analysis.getTest().getId())) {
                // A cancelled case result keeps its analysis identity, even if the
                // catalog switch has since changed. Reordering creates new work.
                if (analysis.getTest().isOpensMicrobiologyCase() || microCaseAnalyses.hasOwnership(analysis.getId()))
                    return new Analysis();
                return analysis;
            }
        }

        return new Analysis();
    }

    private List<Analysis> createRemoveList(List<SampleEditItem> tests, String sysUserId) {
        List<Analysis> removeAnalysisList = new ArrayList<>();

        for (SampleEditItem sampleEditItem : tests) {
            if (sampleEditItem.isCanceled()) {
                Analysis analysis = getCancelableAnalysis(sampleEditItem, sysUserId);
                removeAnalysisList.add(analysis);
            }
        }

        return removeAnalysisList;
    }

    private Analysis getCancelableAnalysis(SampleEditItem sampleEditItem, String sysUserId) {
        Analysis analysis = analysisService.get(sampleEditItem.getAnalysisId());
        // Detach from Hibernate session so AuditableBaseObjectServiceImpl.update()
        // can load a clean "old" copy for audit trail comparison
        entityManager.detach(analysis);
        analysis.setSysUserId(sysUserId);
        analysis.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled));
        return analysis;
    }

    private SampleItem getCancelableSampleItem(SampleEditItem editItem, Map<String, SampleItem> storedSampleItems,
            String sysUserId) {
        String sampleItemId = editItem.getSampleItemId();
        SampleItem item = sampleItemService.get(sampleItemId);

        if (item.getId() != null) {
            storedSampleItems.putIfAbsent(item.getId(), sampleItemService.getStoredCopy(item.getId()));
            item.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(SampleStatus.Canceled));
            item.setSysUserId(sysUserId);
            return item;
        }

        return null;
    }

    private boolean cancelAnalysisListContainsId(String analysisId, List<Analysis> cancelAnalysisList) {

        for (Analysis analysis : cancelAnalysisList) {
            if (analysisId.equals(analysis.getId())) {
                return true;
            }
        }

        return false;
    }

    private void persistProviderData(SampleOrderService.SampleOrderPersistenceArtifacts orderArtifacts) {
        if (orderArtifacts.getProviderPerson() != null && orderArtifacts.getProvider() != null) {

            personService.save(orderArtifacts.getProviderPerson());
            orderArtifacts.getProvider().setPerson(orderArtifacts.getProviderPerson());

            providerService.save(orderArtifacts.getProvider());
        }
    }

    private void persistSampleStorageLocation(List<SampleTestCollection> addedSamples) {
        for (SampleTestCollection sampleTestCollection : addedSamples) {
            // Check if storage location was specified for this sample item
            String storageLocationId = sampleTestCollection.storageLocationId;
            String storageLocationType = sampleTestCollection.storageLocationType;
            String storagePositionCoordinate = sampleTestCollection.storagePositionCoordinate;

            // Skip if no storage location specified
            if (storageLocationId == null || storageLocationId.trim().isEmpty() || storageLocationType == null
                    || storageLocationType.trim().isEmpty()) {
                logger.warn("Cannot assign storage location - SampleItem not persisted yet");
                continue;
            }

            SampleItem sampleItem = sampleTestCollection.item;
            if (sampleItem == null || sampleItem.getId() == null) {
                continue;
            }

            String sampleItemId = sampleItem.getId();
            java.util.Map<String, Object> existing = sampleStorageService.getSampleItemLocation(sampleItemId);
            boolean alreadyAssigned = existing != null && !existing.isEmpty();
            if (alreadyAssigned) {
                sampleStorageService.moveSampleItemWithLocation(sampleItemId, storageLocationId, storageLocationType,
                        storagePositionCoordinate, "Reassignment on order save", "");
            } else {
                sampleStorageService.assignSampleItemWithLocation(sampleItemId, storageLocationId, storageLocationType,
                        storagePositionCoordinate, "Auto-assigned on order creation");
            }
        }
    }

    @Override
    public List<String> getUpdatedAnalysisList() {
        List<String> ids = updatedAnalysisList.get();
        return ids == null ? new ArrayList<>() : new ArrayList<>(ids);
    }

    @Override
    public void clearUpdatedAnalysisList() {
        updatedAnalysisList.remove();
    }
}
