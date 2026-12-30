package org.openelisglobal.dataexchange.fhir.service;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.rest.server.exceptions.PreconditionFailedException;
import ca.uhn.fhir.rest.server.exceptions.ResourceVersionConflictException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IDomainResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.ServiceRequest.ServiceRequestStatus;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.DBOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.fhir.providers.FhirProviderUtils;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.ThisLaboratoryService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class FhirApiWorkFlowServiceImpl implements FhirApiWorkflowService {

    private static final int REMOTE_STATUS_ATTEMPTS = 3;

    @Autowired
    private FhirContext fhirContext;
    @Autowired
    private FhirConfig fhirConfig;
    @Autowired
    private FhirUtil fhirUtil;
    @Autowired
    private FhirPersistanceService fhirPersistanceService;
    @Autowired
    private ReferralService referralService;
    @Autowired
    private FhirTransformService fhirTransformService;
    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private ThisLaboratoryService thisLaboratoryService;
    @Autowired
    private ProviderService providerService;
    @Autowired
    @Lazy
    private FhirFacilityOrganizationService facilityOrganizationService;
    @Autowired(required = false)
    private QuestionnaireStorageService questionnaireStorageService;

    @Value("${org.openelisglobal.fhirstore.uri}")
    private String localFhirStorePath;

    @Value("${org.openelisglobal.remote.source.updateStatus}")
    private Optional<Boolean> remoteStoreUpdateStatus;

    @Override
    @Scheduled(initialDelay = 10 * 1000, fixedRateString = "${org.openelisglobal.remote.poll.frequency:120000}")
    public void pollForRemoteTasks() {
        processWorkflow(ResourceType.Task);
    }

    @Override
    @Async
    public void processWorkflow(ResourceType resourceType) {
        for (String remoteStorePath : fhirConfig.getRemoteStorePaths()) {
            switch (resourceType) {
            case Task:
                try {
                    beginTaskImportOrderPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task import workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
                try {
                    beginTaskCheckIfAcceptedPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task accepted workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                } catch (FhirLocalPersistingException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task result import workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
                try {
                    beginTaskImportResultsPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
            default:
            }
        }
    }

    private void beginTaskCheckIfAcceptedPath(String remoteStorePath) throws FhirLocalPersistingException {
        Map<String, Resource> updateResources = new HashMap<>();

        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        for (org.openelisglobal.referral.valueholder.Referral sentReferral : referralService.getSentReferrals()) {
            UUID referralTaskUuid = sentReferral.getFhirUuid();
            if (referralTaskUuid == null) {
                continue;
            }
            String referralId = sentReferral.getId();
            try {
                IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                        .forResource(Task.class) //
                        .returnBundle(Bundle.class) //
                        .include(Task.INCLUDE_BASED_ON) // serviceRequest
                        // Include ACCEPTED so sender-direction polls observe the receiver's
                        // acknowledgment
                        // (the sender has no local based-on copy to watch — we must look at the remote
                        // Task itself). Receiver-direction handling further down is unaffected.
                        .where(Task.STATUS.exactly().codes(TaskStatus.REQUESTED.toCode(), TaskStatus.RECEIVED.toCode(),
                                TaskStatus.ACCEPTED.toCode())) //
                        .where(Task.RES_ID.exactly().identifier(referralTaskUuid.toString()));
                Bundle originalTasksBundle = searchQuery.execute();
                if (originalTasksBundle.hasEntry()) {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskCheckIfAcceptedPath",
                            "received bundle with " + originalTasksBundle.getEntry().size() + " entries");
                } else {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskCheckIfAcceptedPath",
                            "received bundle with 0 entries");
                }
                Map<String, Task> originalTasksById = new HashMap<>();
                for (BundleEntryComponent bundleEntry : originalTasksBundle.getEntry()) {
                    if (bundleEntry.hasResource()
                            && bundleEntry.getResource().getResourceType().equals(ResourceType.Task)) {
                        Task originalTask = (Task) bundleEntry.getResource();
                        originalTasksById.put(originalTask.getIdElement().getIdPart(), originalTask);
                    }
                }
                if (originalTasksById.size() <= 0) {
                    // continue (not return) — an empty remote bundle for one referral must not
                    // abort the loop for the others, nor skip the downstream HAPI update batch.
                    continue;
                }

                List<Task> receivedTasks = new ArrayList<>();
                List<Task> acceptedTasks = new ArrayList<>();
                List<Task> rejectedTasks = new ArrayList<>();
                for (Entry<String, Task> taskEntry : originalTasksById.entrySet()) {
                    Task remoteTask = taskEntry.getValue();
                    Optional<Task> task = fhirPersistanceService.getTaskBasedOnTask(taskEntry.getKey());

                    if (task.isEmpty()) {
                        // SENDER-direction: we originated this Task, so there's no local "based-on"
                        // copy to look at. The remote Task's own status is the signal. When the
                        // receiver acknowledges (Task.status=accepted), mirror that by advancing
                        // our referral REQUESTED -> RECEIVED. Guard on current referral state to
                        // avoid log-spamming the transition guard on every subsequent poll.
                        if (TaskStatus.ACCEPTED.equals(remoteTask.getStatus())
                                && ReferralStatus.REQUESTED.equals(sentReferral.getStatus())) {
                            try {
                                referralService.markReferralReceived(referralId, "1",
                                        "FHIR auto: receiver accepted Task " + referralTaskUuid);
                            } catch (IllegalStateException e) {
                                LogEvent.logWarn(this.getClass().getSimpleName(), "beginTaskCheckIfAcceptedPath",
                                        "referral auto-transition to RECEIVED skipped for referral " + referralId + ": "
                                                + e.getMessage());
                            }
                        }
                        continue;
                    }

                    // RECEIVER-direction: we have a local Task based on the remote one. Mirror the
                    // remote status into our local Task copy via the updateResources batch.
                    LogEvent.logTrace(FhirApiWorkFlowServiceImpl.class.getName(), "beginTaskCheckIfAcceptedPath",
                            "task " + task.get().getIdElement().getIdPart() + " has been detected as "
                                    + task.get().getStatus());
                    LogEvent.logTrace(FhirApiWorkFlowServiceImpl.class.getName(), "beginTaskCheckIfAcceptedPath",
                            "changing task " + taskEntry.getKey() + " to " + task.get().getStatus());
                    if (TaskStatus.RECEIVED.equals(task.get().getStatus())) {
                        Task taskBasedOnOrginalTask = task.get();
                        Task originalTask = taskEntry.getValue();
                        originalTask.setStatus(TaskStatus.RECEIVED);
                        updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                        receivedTasks.add(originalTasksById
                                .get(taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                    }
                    if (TaskStatus.ACCEPTED.equals(task.get().getStatus())) {
                        Task taskBasedOnOrginalTask = task.get();
                        Task originalTask = taskEntry.getValue();
                        originalTask.setStatus(TaskStatus.ACCEPTED);
                        updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                        acceptedTasks.add(originalTasksById
                                .get(taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                    }
                    if (TaskStatus.REJECTED.equals(task.get().getStatus())) {
                        Task taskBasedOnOrginalTask = task.get();
                        Task originalTask = taskEntry.getValue();
                        originalTask.setStatus(TaskStatus.REJECTED);
                        updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                        rejectedTasks.add(originalTasksById
                                .get(taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                    }
                }
            } catch (RuntimeException e) {
                LogEvent.logError("could not check/update state of referral with UUID: " + referralTaskUuid, e);
            }
        }

        fhirPersistanceService.updateFhirResourcesInFhirStore(updateResources);
    }

    private void beginTaskImportResultsPath(String remoteStorePath) {
        // OGC-803 reception model: the poll DETECTS returned results (remote Task
        // COMPLETED) and advances the local referral to COMPLETED so it surfaces in
        // "Returned — needs action". It no longer posts to the Analysis — that
        // happens on the user's Accept action (see fetchReturnedResults +
        // acceptReferral).
        for (org.openelisglobal.referral.valueholder.Referral sentReferral : referralService.getSentReferrals()) {
            UUID referralTaskUuid = sentReferral.getFhirUuid();
            if (referralTaskUuid == null || sentReferral.getStatus() == ReferralStatus.COMPLETED) {
                continue;
            }
            try {
                if (!fetchReturnedResultsFromStore(remoteStorePath, referralTaskUuid).isEmpty()) {
                    referralService.markReferralCompleted(sentReferral.getId(), "1",
                            "Results returned by reference lab");
                }
            } catch (IllegalStateException e) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "beginTaskImportResultsPath",
                        "completion transition refused for referral " + sentReferral.getId() + ": " + e.getMessage());
            } catch (RuntimeException e) {
                LogEvent.logError(this.getClass().getSimpleName(), "beginTaskImportResultsPath",
                        "could not check returned results for referral " + sentReferral.getId());
                LogEvent.logError(e);
            }
        }
    }

    @Override
    public List<ReferralResultsImportObjects> fetchReturnedResults(UUID referralTaskUuid) {
        List<ReferralResultsImportObjects> all = new ArrayList<>();
        for (String remoteStorePath : fhirConfig.getRemoteStorePaths()) {
            all.addAll(fetchReturnedResultsFromStore(remoteStorePath, referralTaskUuid));
        }
        return all;
    }

    private List<ReferralResultsImportObjects> fetchReturnedResultsFromStore(String remoteStorePath,
            UUID referralTaskUuid) {
        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                .forResource(Task.class) //
                .returnBundle(Bundle.class) //
                .include(Task.INCLUDE_BASED_ON) //
                .include(ServiceRequest.INCLUDE_REQUESTER.asRecursive()) //
                .where(Task.STATUS.exactly().code(TaskStatus.COMPLETED.toCode())) //
                .where(Task.RES_ID.exactly().identifier(referralTaskUuid.toString()));
        Bundle originalTasksBundle = searchQuery.execute();

        Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest = new HashMap<>();
        for (BundleEntryComponent bundleEntry : originalTasksBundle.getEntry()) {
            if (bundleEntry.hasResource()) {
                addOriginalReferralObject(bundleEntry, originalReferralObjectsByServiceRequest);
            }
        }
        if (originalReferralObjectsByServiceRequest.isEmpty()) {
            return Collections.emptyList();
        }

        searchQuery = sourceFhirClient.search() //
                .forResource(ServiceRequest.class) //
                .returnBundle(Bundle.class) //
                .revInclude(Observation.INCLUDE_BASED_ON.asRecursive()) //
                .revInclude(DiagnosticReport.INCLUDE_BASED_ON.asRecursive()) //
                .where(ServiceRequest.STATUS.exactly().code(ServiceRequestStatus.COMPLETED.toCode()))
                .where(ServiceRequest.BASED_ON.hasAnyOfIds(originalReferralObjectsByServiceRequest.keySet()));
        Bundle resultsBundle = searchQuery.execute();

        Map<String, ReferralResultsImportObjects> resultImportByServiceRequest = new HashMap<>();
        for (BundleEntryComponent bundleEntry : resultsBundle.getEntry()) {
            if (bundleEntry.hasResource()) {
                addResultImportObject(bundleEntry, resultImportByServiceRequest,
                        originalReferralObjectsByServiceRequest);
            }
        }
        return new ArrayList<>(resultImportByServiceRequest.values());
    }

    private void addOriginalReferralObject(BundleEntryComponent bundleEntry,
            Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest) {
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.ServiceRequest)) {
            ServiceRequest originalServiceRequest = (ServiceRequest) bundleEntry.getResource();
            String serviceRequestId = originalServiceRequest.getIdElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.serviceRequests = Arrays.asList(originalServiceRequest);
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.QuestionnaireResponse)) {
            QuestionnaireResponse originalQResponse = (QuestionnaireResponse) bundleEntry.getResource();
            String serviceRequestId = originalQResponse.getBasedOnFirstRep().getReferenceElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.questionnaireResponses = Arrays.asList(originalQResponse);
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
        // used wrong id to match so commented out
        // if
        // (bundleEntry.getResource().getResourceType().equals(ResourceType.Practitioner))
        // {
        // Practitioner originalPractitioner = (Practitioner) bundleEntry.getResource();
        // String practitionerId = originalPractitioner.getIdElement().getIdPart();
        // OriginalReferralObjects referralObjects =
        // originalReferralObjectsByServiceRequest
        // .getOrDefault(practitionerId, new OriginalReferralObjects());
        // referralObjects.requestors = Arrays.asList(originalPractitioner);
        // originalReferralObjectsByServiceRequest.put(practitionerId, referralObjects);
        // }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.Task)) {
            Task referralTask = (Task) bundleEntry.getResource();
            String serviceRequestId = referralTask.getBasedOnFirstRep().getReferenceElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.task = referralTask;
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
    }

    private void addResultImportObject(BundleEntryComponent bundleEntry,
            Map<String, ReferralResultsImportObjects> resultImportByServiceRequest,
            Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest) {
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.ServiceRequest)) {
            ServiceRequest srBasedOnOriginalSR = (ServiceRequest) bundleEntry.getResource();
            String srId = srBasedOnOriginalSR.getIdElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.serviceRequest = srBasedOnOriginalSR;
            importObjects.originalReferralObjects = originalReferralObjectsByServiceRequest
                    .get(srBasedOnOriginalSR.getBasedOnFirstRep().getReferenceElement().getIdPart());

            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.Observation)) {
            Observation observation = (Observation) bundleEntry.getResource();

            String srId = observation.getBasedOnFirstRep().getReferenceElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.observations.add(observation);
            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.DiagnosticReport)) {
            DiagnosticReport diagnosticReport = (DiagnosticReport) bundleEntry.getResource();

            String srId = diagnosticReport.getBasedOnFirstRep().getReferenceElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.diagnosticReport = diagnosticReport;
            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
    }

    /**
     * The Task owners this lab imports orders for: the configured
     * {@code org.openelisglobal.remote.source.identifier} values and this lab's own
     * facility Organization, so a referral addressed to this lab is picked up
     * without extra configuration.
     */
    List<String> taskOwnersToImport() {
        Set<String> owners = new LinkedHashSet<>(fhirConfig.getRemoteStoreIdentifier());
        try {
            String facilityUuid = facilityOrganizationService.getFacilityUuid();
            if (!GenericValidator.isBlankOrNull(facilityUuid)) {
                owners.add(ResourceType.Organization + "/" + facilityUuid);
            }
        } catch (RuntimeException e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "taskOwnersToImport",
                    "this facility's Organization id is not available: " + e.getMessage());
        }
        return new ArrayList<>(owners);
    }

    /**
     * Whether this lab takes electronic orders ("external orders" in Order Entry
     * Configuration). While it is off the poll imports nothing and answers no
     * sender: their Tasks stay requested and are imported once it is turned on.
     */
    boolean acceptsExternalOrders() {
        return ConfigurationProperties.getInstance()
                .isCaseInsensitivePropertyValueEqual(ConfigurationProperties.Property.ACCEPT_EXTERNAL_ORDERS, "true");
    }

    void beginTaskImportOrderPath(String remoteStorePath) {
        if (!acceptsExternalOrders()) {
            LogEvent.logDebug(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                    "external orders are off; no Task is imported from " + remoteStorePath);
            return;
        }
        List<String> owners = taskOwnersToImport();
        if (owners.isEmpty()) {
            return;
        }

        List<Bundle> importBundles = new ArrayList<>();
        LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath", "searching for Tasks");
        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                .forResource(Task.class) //
                .returnBundle(Bundle.class) //
                // TODO use include
                // .include(Task.INCLUDE_PATIENT)//
                // .include(Task.INCLUDE_BASED_ON)//
                .where(Task.STATUS.exactly().code(TaskStatus.REQUESTED.toCode())) //
                .where(Task.OWNER.hasAnyOfIds(owners));
        Bundle importBundle = searchQuery.execute();
        importBundles.add(importBundle);
        if (importBundle.hasEntry()) {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                    "received bundle with " + importBundle.getEntry().size() + " entries");
        } else {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                    "received bundle with 0 entries");
        }

        while (importBundle.getLink(IBaseBundle.LINK_NEXT) != null) {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath", "following next link");
            importBundle = sourceFhirClient.loadPage().next(importBundle).execute();
            importBundles.add(importBundle);
            if (importBundle.hasEntry()) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                        "received bundle with " + importBundle.getEntry().size() + " entries");
            } else {
                LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                        "received bundle with 0 entries");
            }
        }

        for (Bundle bundle : importBundles) {
            for (BundleEntryComponent bundleComponent : bundle.getEntry()) {
                if (bundleComponent.hasResource()
                        && ResourceType.Task.equals(bundleComponent.getResource().getResourceType())) {

                    Task remoteTask = (Task) bundleComponent.getResource();
                    try {
                        processTaskImportOrder(remoteTask, remoteStorePath, sourceFhirClient, bundle);
                    } catch (RuntimeException | FhirLocalPersistingException e) {
                        LogEvent.logError(e);
                        LogEvent.logError(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                                "could not process Task with identifier : " + remoteTask.getId());
                        if (FhirProviderUtils.isDataError(e)) {
                            rejectRemoteTaskOnDataError(remoteTask, sourceFhirClient, e);
                        }
                    } catch (Exception e) {
                        // General catch block for any other unexpected exceptions
                        LogEvent.logError(e);
                        LogEvent.logError(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                                "Unexpected error while processing Task with identifier : " + remoteTask.getId());
                    }
                }
            }
        }
    }

    void processTaskImportOrder(Task remoteTask, String remoteStorePath, IGenericClient sourceFhirClient, Bundle bundle)
            throws FhirLocalPersistingException {
        // TODO use fhirPersistenceService
        // should contain the Patient, the ServiceRequest, and the Task
        OriginalReferralObjects localObjects = saveRemoteTaskAsLocalTask(sourceFhirClient, remoteTask, bundle,
                remoteStorePath);

        List<ServiceRequest> serviceRequestList = localObjects.serviceRequests;
        Patient patient = localObjects.patient;

        if (patient == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "processTaskImportOrder",
                    "no local patients found for Task " + localObjects.task.getId());
        }
        if (serviceRequestList.size() == 0) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "processTaskImportOrder",
                    "no local serviceRequests found for Task " + localObjects.task.getId());
        }

        TaskResult taskResult = null;
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        if (localObjects.task.getStatus() == null || localObjects.task.getStatus().equals(TaskStatus.REQUESTED)) {
            Boolean taskOrderAcceptedFlag = false;
            List<String> refusals = new ArrayList<>();
            for (ServiceRequest serviceRequest : serviceRequestList) {
                TaskWorker worker = createTaskWorker(remoteTask, serviceRequest, patient);
                try {
                    taskResult = worker.handleOrderRequest();
                    if (taskResult == TaskResult.OK) {
                        taskOrderAcceptedFlag = true; // at least one order was accepted per Piotr 5/14/2020
                    } else if (worker.getRejectionReason() != null) {
                        refusals.add(worker.getRejectionReason());
                    }
                } catch (RuntimeException e) {
                    if (!FhirProviderUtils.isDataError(e)) {
                        throw e;
                    }
                    LogEvent.logError(e);
                    String rejectionReason = "Order data validation failed: " + FhirProviderUtils.describeDataError(e);
                    LogEvent.logError(this.getClass().getSimpleName(), "processTaskImportOrder",
                            "rejecting Task " + remoteTask.getId() + ": " + rejectionReason);
                    refusals.add(rejectionReason);
                    taskOrderAcceptedFlag = false;
                    break;
                }
            }

            decideTask(localObjects.task, taskOrderAcceptedFlag, refusals);
            localFhirClient.update().resource(localObjects.task).execute();
        }
        TaskStatus decided = localObjects.task.getStatus();
        if (remoteStoreUpdateStatus.isPresent() && remoteStoreUpdateStatus.get()
                && (TaskStatus.ACCEPTED.equals(decided) || TaskStatus.REJECTED.equals(decided))) {
            try {
                updateRemoteTaskStatus(sourceFhirClient, remoteTask, decided,
                        localObjects.task.hasStatusReason() ? localObjects.task.getStatusReason().getText() : null);
            } catch (BaseServerResponseException e) {
                LogEvent.logError(this.getClass().getSimpleName(), "processTaskImportOrder",
                        "the sender's Task " + remoteTask.getIdElement().getIdPart() + " could not be set to " + decided
                                + " (" + e.getStatusCode() + " " + e.getMessage() + "); the next poll tries again");
            }
        }
    }

    /**
     * The lab's decision on a Task: accepted when at least one of its orders was
     * taken in, otherwise rejected. A Task rejected because its orders were refused
     * for their content (a patient name outside the site's name rule) carries the
     * reason, so the sender knows what to correct; it is decided once rather than
     * retried on every poll (OGC-1239).
     */
    static void decideTask(Task task, boolean anyOrderAccepted, List<String> refusals) {
        task.setStatus(anyOrderAccepted ? TaskStatus.ACCEPTED : TaskStatus.REJECTED);
        if (!anyOrderAccepted && !refusals.isEmpty()) {
            task.setStatusReason(new CodeableConcept().setText(String.join("; ", refusals)));
        }
    }

    /**
     * Tells the sender the lab's decision on its Task. The Task is read again
     * first: the sender, or this lab's own subscription push of the imported copy,
     * may have written it since the poll, and a write on the polled version is
     * refused as a version conflict (HTTP 409), which used to leave the Task
     * requested so the next poll rejected the order this lab had just imported. A
     * status the sender set in the meantime (a cancellation) is never overwritten.
     * The reason for a rejection, when the lab has one, is written with it.
     */
    void updateRemoteTaskStatus(IGenericClient sourceFhirClient, Task polledTask, TaskStatus status, String reason) {
        String taskId = polledTask.getIdElement().getIdPart();
        for (int attempt = 1; attempt <= REMOTE_STATUS_ATTEMPTS; attempt++) {
            Task current = sourceFhirClient.read().resource(Task.class).withId(taskId).execute();
            if (status.equals(current.getStatus())) {
                return;
            }
            if (current.getStatus() != null && !TaskStatus.REQUESTED.equals(current.getStatus())) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "updateRemoteTaskStatus",
                        "the sender's Task " + taskId + " is " + current.getStatus().toCode() + "; it is left as is"
                                + " rather than set to " + status.toCode());
                return;
            }
            for (Identifier identifier : polledTask.getIdentifier()) {
                boolean known = current.getIdentifier().stream()
                        .anyMatch(existing -> Objects.equals(existing.getSystem(), identifier.getSystem())
                                && Objects.equals(existing.getValue(), identifier.getValue()));
                if (!known) {
                    current.addIdentifier(identifier.copy());
                }
            }
            current.setStatus(status);
            if (!GenericValidator.isBlankOrNull(reason)) {
                current.setStatusReason(new CodeableConcept().setText(reason));
            }
            try {
                sourceFhirClient.update().resource(current).execute();
                return;
            } catch (ResourceVersionConflictException | PreconditionFailedException e) {
                if (attempt == REMOTE_STATUS_ATTEMPTS) {
                    throw e;
                }
                LogEvent.logDebug(this.getClass().getSimpleName(), "updateRemoteTaskStatus",
                        "Task " + taskId + " changed while it was being updated; reading it again");
            }
        }
    }

    TaskWorker createTaskWorker(Task remoteTask, ServiceRequest serviceRequest, Patient patient) {
        TaskWorker worker = new TaskWorker(remoteTask, fhirContext.newJsonParser().encodeResourceToString(remoteTask),
                serviceRequest, patient);
        worker.setInterpreter(SpringContext.getBean(TaskInterpreter.class));
        worker.setExistanceChecker(SpringContext.getBean(DBOrderExistanceChecker.class));
        worker.setPersister(SpringContext.getBean(IOrderPersister.class));
        return worker;
    }

    /**
     * Rejects the sender's Task when its data could not be stored before a local
     * Task existed. The write goes through {@link #updateRemoteTaskStatus}, which
     * reads the Task again first, so a Task the sender changed since the poll is
     * not refused as a version conflict and a cancellation is left as it is.
     */
    private void rejectRemoteTaskOnDataError(Task remoteTask, IGenericClient sourceFhirClient, Throwable e) {
        String rejectionReason = "Order data validation failed: " + FhirProviderUtils.describeDataError(e);
        if (remoteStoreUpdateStatus != null && remoteStoreUpdateStatus.isPresent() && remoteStoreUpdateStatus.get()) {
            try {
                updateRemoteTaskStatus(sourceFhirClient, remoteTask, TaskStatus.REJECTED, rejectionReason);
            } catch (RuntimeException updateEx) {
                LogEvent.logError(updateEx);
            }
        }
    }

    OriginalReferralObjects saveRemoteTaskAsLocalTask(IGenericClient sourceFhirClient, Task remoteTask, Bundle bundle,
            String remoteStorePath) throws FhirLocalPersistingException {
        FhirOperations fhirOperations = new FhirOperations();
        OriginalReferralObjects objects = new OriginalReferralObjects();

        List<ServiceRequest> remoteServiceRequests = getBasedOnServiceRequestsFromServer(sourceFhirClient, remoteTask);
        List<QuestionnaireResponse> remoteQResponses = getQuestionnaireResponsesForServiceRequestsFromServer(
                sourceFhirClient, remoteServiceRequests);
        List<Specimen> remoteSpecimens = getSpecimenForServiceRequestsFromServer(sourceFhirClient,
                remoteServiceRequests);
        List<Practitioner> remoteRequesters = getRequestorsForServiceRequestsFromServer(sourceFhirClient,
                remoteServiceRequests);
        Patient remotePatientForTask = getForPatientFromServer(sourceFhirClient, remoteTask);
        Location remoteTaskLocation = getTaskLocationFromServer(sourceFhirClient, remoteTask);
        if (remoteTaskLocation != null) {
            Organization localOrganization = organizationService
                    .getOrganizationByFhirId(remoteTaskLocation.getIdElement().getIdPart());
            if (localOrganization == null) {
                Organization newOrg = new Organization();
                if (remoteTaskLocation.hasName()) {
                    newOrg.setOrganizationName(remoteTaskLocation.getName());
                }
                newOrg.setFhirUuid(UUID.fromString(remoteTaskLocation.getIdElement().getIdPart()));
                newOrg.setIsActive(IActionConstants.YES);
                newOrg.setMlsLabFlag(IActionConstants.NO);
                newOrg.setMlsSentinelLabFlag(IActionConstants.NO);
                organizationService.save(newOrg);
                organizationService.linkOrganizationAndType(newOrg, TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
            }
        }
        importReferringOrganization(sourceFhirClient, remoteTask, fhirOperations);
        if (remotePatientForTask == null) {
            remotePatientForTask = getForPatientFromServer(sourceFhirClient, remoteServiceRequests);
        }
        Practitioner remotePractitionerForTask = getPractitionerFromServer(sourceFhirClient, remoteTask);
        if (remotePractitionerForTask != null) {
            Provider provider = providerService
                    .getProviderByFhirId(UUID.fromString(remotePractitionerForTask.getIdElement().getIdPart()));
            if (provider == null || !providerService.getProviderByFhirId(provider.getFhirUuid()).isDesynchronized()) {
                provider = fhirTransformService.transformToProvider(remotePractitionerForTask);
                providerService.insertOrUpdateProviderByFhirUuid(provider.getFhirUuid(), provider);
            }
        }
        String originalRemoteTaskId = remoteTask.getIdElement().getIdPart();
        Optional<Task> existingLocalTask = getTaskWithSameIdentifier(remoteTask, remoteStorePath);
        if (existingLocalTask.isEmpty()) {
            objects.task = remoteTask.addIdentifier(createIdentifierToRemoteResource(remoteTask, remoteStorePath));
            // localTask.setStatus(TaskStatus.ACCEPTED);
            // localTask.setId(UUID.randomUUID().toString());
            fhirOperations.updateResources.put(objects.task.getIdElement().getIdPart(), objects.task);
        } else {
            objects.task = existingLocalTask.get();
        }

        // if (localTask.hasEncounter()) {
        // replaceLocalReferenceWithAbsoluteReference(remoteStorePath,
        // localTask.getEncounter());
        // }
        // if (localTask.hasOwner()) {
        // replaceLocalReferenceWithAbsoluteReference(remoteStorePath,
        // localTask.getOwner());
        // }

        // ServiceRequests
        objects.serviceRequests = new ArrayList<>();
        for (ServiceRequest remoteBasedOn : remoteServiceRequests) {
            ServiceRequest localServiceRequest;
            Optional<ServiceRequest> existingLocalBasedOn = getServiceRequestWithSameIdentifier(remoteBasedOn,
                    remoteStorePath);
            if (existingLocalBasedOn.isEmpty()) {
                localServiceRequest = remoteBasedOn
                        .addIdentifier(createIdentifierToRemoteResource(remoteBasedOn, remoteStorePath));
                // fhirOperations.createResources.add(localServiceRequest);
                fhirOperations.updateResources.put(localServiceRequest.getIdElement().getIdPart(), localServiceRequest);
            } else {
                localServiceRequest = existingLocalBasedOn.get();
            }

            //
            // localTask.addBasedOn(fhirTransformService.createReferenceFor(localServiceRequest));
            objects.serviceRequests.add(localServiceRequest);
        }

        // Patient
        // Patient forPatient = getForPatientFromBundle(bundle, remoteTask);
        // env/vector samples have no patient reference
        if (remotePatientForTask != null) {
            Optional<Patient> existingLocalPatient = getPatientWithSameServiceIdentifier(remotePatientForTask,
                    remoteStorePath);
            if (existingLocalPatient.isEmpty()) {
                objects.patient = remotePatientForTask
                        .addIdentifier(createIdentifierToRemoteResource(remotePatientForTask, remoteStorePath));
                fhirOperations.updateResources.put(objects.patient.getIdElement().getIdPart(), objects.patient);
            } else {
                objects.patient = existingLocalPatient.get();
            }
            objects.task.setFor(fhirTransformService.createReferenceFor(objects.patient));
            for (ServiceRequest serviceRequest : objects.serviceRequests) {
                serviceRequest.setSubject(fhirTransformService.createReferenceFor(objects.patient));
            }
        } else {
            // reject only when domain is explicitly clinical
            String sampleDomain = getSampleDomainFromServiceRequests(remoteServiceRequests);
            if ("H".equals(sampleDomain)) {
                throw new FhirLocalPersistingException(
                        "remote Task has no patient reference but sample domain is clinical (H)."
                                + " Cannot import clinical referral without a patient.");
            }
            LogEvent.logInfo(this.getClass().getSimpleName(), "saveRemoteTaskAsLocalTask",
                    "remote Task has no patient reference; sample domain is " + sampleDomain);
            objects.patient = null;
        }

        // QuestionnaireResponse
        objects.questionnaireResponses = new ArrayList<>();
        for (QuestionnaireResponse qResponse : remoteQResponses) {
            QuestionnaireResponse localQResponse = qResponse;
            if (objects.patient != null) {
                localQResponse.setSubject(fhirTransformService.createReferenceFor(objects.patient));
            }
            fhirOperations.updateResources.put(localQResponse.getIdElement().getIdPart(), localQResponse);
            if (questionnaireStorageService != null) {
                try {
                    questionnaireStorageService.storeQuestionnaireResponseLocally(localQResponse);
                } catch (Exception e) {
                    LogEvent.logWarn(getClass().getSimpleName(), "saveRemoteTaskAsLocalTask",
                            "Could not store imported QuestionnaireResponse locally: " + e.getMessage());
                }
            }
            // questionnaireResponse only has one identifier so we can't add identifiers to
            // the
            // list like other objects
            // Optional<QuestionnaireResponse> existingLocalBasedOn =
            // getQuestionnaireResponseWithSameIdentifier(qResponse,
            // remoteStorePath);
            // if (existingLocalBasedOn.isEmpty()) {
            // localQResponse = qResponse
            // .addIdentifier(createIdentifierToRemoteResource(qResponse,
            // remoteStorePath));
            //// fhirOperations.createResources.add(localServiceRequest);
            //
            // fhirOperations.updateResources.put(localQResponse.getIdElement().getIdPart(),
            // localQResponse);
            // } else {
            // localQResponse = existingLocalBasedOn.get();
            // }

            //
            // localTask.addBasedOn(fhirTransformService.createReferenceFor(localServiceRequest));
            objects.questionnaireResponses.add(localQResponse);
        }

        // Specimen
        objects.specimens = new ArrayList<>();
        for (Specimen remoteSpecimen : remoteSpecimens) {
            Specimen localSpecimen;
            Optional<Specimen> existingLocalSpecimen = getSpecimenWithSameIdentifier(remoteSpecimen, remoteStorePath);
            if (existingLocalSpecimen.isEmpty()) {
                localSpecimen = remoteSpecimen
                        .addIdentifier(createIdentifierToRemoteResource(remoteSpecimen, remoteStorePath));
                // fhirOperations.createResources.add(localSpecimen);
                fhirOperations.updateResources.put(localSpecimen.getIdElement().getIdPart(), localSpecimen);
            } else {
                localSpecimen = existingLocalSpecimen.get();
            }
            objects.specimens.add(localSpecimen);
        }

        // Task Practitioner
        // Patient forPatient = getForPatientFromBundle(bundle, remoteTask);
        if (remotePractitionerForTask != null) {
            Optional<Practitioner> existingLocalPractitioner = getPractitionerWithSameServiceIdentifier(
                    remotePractitionerForTask, remoteStorePath);
            if (existingLocalPractitioner.isEmpty()) {
                objects.practitioner = remotePractitionerForTask
                        .addIdentifier(createIdentifierToRemoteResource(remotePractitionerForTask, remoteStorePath));
                // fhirOperations.createResources.add(localPractitioner);
                fhirOperations.updateResources.put(objects.practitioner.getIdElement().getIdPart(),
                        objects.practitioner);
            } else {
                objects.practitioner = existingLocalPractitioner.get();
                // Practitioner already exists so we should update the reference to ours
            }
            objects.task.setRequester(fhirTransformService.createReferenceFor(objects.practitioner));
        }

        // ServiceRequest Requester
        objects.requestors = new ArrayList<>();
        for (Practitioner remotePractitioner : remoteRequesters) {
            Practitioner localPractitioner;
            Optional<Practitioner> existingLocalRequester = getProviderWithSameIdentifier(remotePractitioner,
                    remoteStorePath);
            if (existingLocalRequester.isEmpty()) {
                localPractitioner = remotePractitioner
                        .addIdentifier(createIdentifierToRemoteResource(remotePractitioner, remoteStorePath));
                // fhirOperations.createResources.add(localSpecimen);
                fhirOperations.updateResources.put(localPractitioner.getIdElement().getIdPart(), localPractitioner);
            } else {
                localPractitioner = existingLocalRequester.get();
            }
            objects.requestors.add(localPractitioner);
        }

        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "creating local copies of the remote fhir objects relating to Task: " + originalRemoteTaskId);
        // Run the transaction
        fhirPersistanceService.createUpdateFhirResourcesInFhirStore(fhirOperations);
        return objects;
    }

    private Optional<Specimen> getSpecimenWithSameIdentifier(Specimen specimen, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Specimen.class) //
                .where(Specimen.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        specimen.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Specimen.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found specimen with same identifier as " + specimen.getIdElement().getIdPart());
                return Optional.of((Specimen) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no specimen with same identifier " + specimen.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Practitioner> getProviderWithSameIdentifier(Practitioner provider, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Practitioner.class) //
                .where(Practitioner.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        provider.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Practitioner.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found provider with same identifier as " + provider.getIdElement().getIdPart());
                return Optional.of((Practitioner) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no provider with same identifier " + provider.getIdElement().getIdPart());
        return Optional.empty();
    }

    private List<QuestionnaireResponse> getQuestionnaireResponsesForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<QuestionnaireResponse> questionnaireResponses = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            Bundle searchBundle = fhirClient.search() //
                    .forResource(QuestionnaireResponse.class) //
                    .where(QuestionnaireResponse.BASED_ON
                            .hasId(ResourceType.ServiceRequest + "/" + serviceRequest.getIdElement().getIdPart()))
                    .returnBundle(Bundle.class).execute();
            for (BundleEntryComponent entry : searchBundle.getEntry()) {
                if (entry.hasResource()
                        && ResourceType.QuestionnaireResponse.equals(entry.getResource().getResourceType())) {
                    questionnaireResponses.add((QuestionnaireResponse) entry.getResource());
                }
            }
        }
        return questionnaireResponses;
    }

    private List<Specimen> getSpecimenForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<Specimen> specimens = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            for (Reference specimenReference : serviceRequest.getSpecimen()) {
                specimens.add(fhirClient.read().resource(Specimen.class)
                        .withId(specimenReference.getReferenceElement().getIdPart()).execute());
            }
        }
        return specimens;
    }

    private List<Practitioner> getRequestorsForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<Practitioner> specimens = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            if (!GenericValidator.isBlankOrNull(serviceRequest.getRequester().getReferenceElement().getIdPart())
                    && serviceRequest.getRequester().getReference().contains(ResourceType.Practitioner.toString())) {
                Reference requesterReference = serviceRequest.getRequester();
                specimens.add(fhirClient.read().resource(Practitioner.class)
                        .withId(requesterReference.getReferenceElement().getIdPart()).execute());
            }
        }
        return specimens;
    }

    private Patient getForPatientFromServer(IGenericClient fhirClient, List<ServiceRequest> serviceRequests) {
        for (ServiceRequest serviceRequest : serviceRequests) {
            if (FhirUtil.refersToPatient(serviceRequest.getSubject())) {
                return fhirClient.read().resource(Patient.class)
                        .withId(serviceRequest.getSubject().getReferenceElement().getIdPart()).execute();
            }
        }
        return null;
    }

    private Identifier createIdentifierToRemoteResource(IDomainResource remoteResource, String remoteStorePath) {
        Identifier identifier = new Identifier();
        identifier.setSystem(remoteStorePath);
        identifier.setType(new CodeableConcept()
                .addCoding(new Coding().setCode("externalId").setSystem(fhirConfig.getOeFhirSystem() + "/genIdType")));
        identifier.setValue(remoteResource.getIdElement().getIdPart());
        return identifier;
    }

    private Optional<Task> getTaskWithSameIdentifier(Task remoteTask, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Task.class) //
                .where(Task.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remoteTask.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Task.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found task with same identifier as " + remoteTask.getIdElement().getIdPart());
                return Optional.of((Task) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no task with same identifier " + remoteTask.getIdElement().getIdPart());

        return Optional.empty();
    }

    private Optional<ServiceRequest> getServiceRequestWithSameIdentifier(ServiceRequest basedOn,
            String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(ServiceRequest.class) //
                .where(ServiceRequest.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        basedOn.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.ServiceRequest.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found serviceRequest with same identifier as " + basedOn.getIdElement().getIdPart());
                return Optional.of((ServiceRequest) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no serviceRequest with same identifier " + basedOn.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Patient> getPatientWithSameServiceIdentifier(Patient remotePatient, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        Bundle localBundle = localFhirClient.search() //
                .forResource(Patient.class) //
                .where(Patient.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remotePatient.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Patient.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found patient with same identifier as " + remotePatient.getIdElement().getIdPart());
                return Optional.of((Patient) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no patient with same identifier " + remotePatient.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Practitioner> getPractitionerWithSameServiceIdentifier(Practitioner remotePractitioner,
            String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        Bundle localBundle = localFhirClient.search() //
                .forResource(Practitioner.class) //
                .where(Practitioner.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remotePractitioner.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Practitioner.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found Practitioner with same identifier as " + remotePractitioner.getIdElement().getIdPart());
                return Optional.of((Practitioner) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no Practitioner with same identifier " + remotePractitioner.getIdElement().getIdPart());
        return Optional.empty();
    }

    private String getSampleDomainFromServiceRequests(List<ServiceRequest> serviceRequests) {
        for (ServiceRequest sr : serviceRequests) {
            String domain = fhirUtil.getSampleDomain(sr);
            if (domain != null) {
                return domain;
            }
        }
        return null;
    }

    private List<ServiceRequest> getBasedOnServiceRequestsFromServer(IGenericClient fhirClient, Task remoteTask) {
        List<ServiceRequest> basedOn = new ArrayList<>();
        for (Reference basedOnElement : remoteTask.getBasedOn()) {
            basedOn.add(fhirClient.read().resource(ServiceRequest.class)
                    .withId(basedOnElement.getReferenceElement().getIdPart()).execute());
        }
        return basedOn;
    }

    private Patient getForPatientFromServer(IGenericClient fhirClient, Task remoteTask) {
        Patient forPatient = null;
        if (!(remoteTask.getFor() == null || remoteTask.getFor().getReference() == null)) {
            forPatient = fhirClient.read().resource(Patient.class)
                    .withId(remoteTask.getFor().getReferenceElement().getIdPart()).execute();
        }

        if (forPatient == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getForPatientFromServer",
                    "remoteTask doesn't reference a patient, or referenced patient returned null");
        }
        return forPatient;
    }

    private Location getTaskLocationFromServer(IGenericClient fhirClient, Task remoteTask) {
        Location taskLocation = null;
        if (!(remoteTask.getLocation() == null || remoteTask.getLocation().getReference() == null)) {
            taskLocation = fhirClient.read().resource(Location.class)
                    .withId(remoteTask.getLocation().getReferenceElement().getIdPart()).execute();
        }

        if (taskLocation == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getTaskLoctionFromServer",
                    "remoteTask doesn't reference a Location");
        }
        return taskLocation;
    }

    /**
     * A referral Task names the referring laboratory in
     * {@code restriction.recipient}. Keep a copy of that Organization in the local
     * FHIR store and a referring organization with the same FHIR id, so the order
     * shows who sent it and the results can be addressed back.
     */
    void importReferringOrganization(IGenericClient sourceFhirClient, Task remoteTask, FhirOperations fhirOperations) {
        Reference recipient = remoteTask.getRestriction().getRecipientFirstRep();
        if (recipient == null || GenericValidator.isBlankOrNull(recipient.getReference())
                || !ResourceType.Organization.toString().equals(recipient.getReferenceElement().getResourceType())) {
            return;
        }
        String fhirId = recipient.getReferenceElement().getIdPart();
        org.hl7.fhir.r4.model.Organization remoteOrganization;
        try {
            remoteOrganization = sourceFhirClient.read().resource(org.hl7.fhir.r4.model.Organization.class)
                    .withId(fhirId).execute();
        } catch (RuntimeException e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "importReferringOrganization",
                    "could not read the referring Organization " + fhirId + ": " + e.getMessage());
            return;
        }
        fhirOperations.updateResources.put(fhirId, remoteOrganization);
        Organization known = organizationService.getOrganizationByFhirId(fhirId);
        if (known != null) {
            if (!thisLaboratoryService.isThisLaboratory(known)) {
                ensureReferringClinicType(known);
            }
            return;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(fhirId);
        } catch (IllegalArgumentException e) {
            return;
        }
        String name = remoteOrganization.hasName() ? remoteOrganization.getName() : fhirId;
        Organization sameName = sameNamedOrganization(name);
        if (sameName != null) {
            sameName.setFhirUuid(uuid);
            organizationService.update(sameName);
            ensureReferringClinicType(sameName);
            return;
        }
        Organization newOrg = new Organization();
        newOrg.setOrganizationName(name);
        newOrg.setFhirUuid(uuid);
        newOrg.setIsActive(IActionConstants.YES);
        newOrg.setMlsLabFlag(IActionConstants.NO);
        newOrg.setMlsSentinelLabFlag(IActionConstants.NO);
        organizationService.save(newOrg);
        organizationService.linkOrganizationAndType(newOrg, TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
    }

    /**
     * The referring lab is offered as the order's site only when it is a referring
     * clinic; a lab first recorded as a reference lab gets that type too.
     */
    private void ensureReferringClinicType(Organization organization) {
        String referringType = TableIdService.getInstance().REFERRING_ORG_TYPE_ID;
        if (!organizationService.getTypeIdsForOrganizationId(organization.getId()).contains(referringType)) {
            organizationService.linkOrganizationAndType(organization, referringType);
        }
    }

    /**
     * An active organization already named like the referring lab, other than this
     * lab's own facility: the record an administrator created for that lab before
     * it sent its first referral.
     */
    private Organization sameNamedOrganization(String name) {
        Organization probe = new Organization();
        probe.setOrganizationName(name);
        Organization found = organizationService.getOrganizationByName(probe, true);
        if (found == null || !IActionConstants.YES.equals(found.getIsActive())
                || thisLaboratoryService.isThisLaboratory(found)) {
            return null;
        }
        return found;
    }

    private Practitioner getPractitionerFromServer(IGenericClient fhirClient, Task remoteTask) {
        Practitioner practitioner = null;
        if (!GenericValidator.isBlankOrNull(remoteTask.getRequester().getReferenceElement().getIdPart())
                && remoteTask.getRequester().getReference().contains(ResourceType.Practitioner.toString())) {
            practitioner = fhirClient.read().resource(Practitioner.class)
                    .withId(remoteTask.getRequester().getReferenceElement().getIdPart()).execute();
        }
        if (practitioner == null) {
            if (!GenericValidator.isBlankOrNull(remoteTask.getOwner().getReferenceElement().getIdPart())
                    && remoteTask.getOwner().getReference().contains(ResourceType.Practitioner.toString())) {
                practitioner = fhirClient.read().resource(Practitioner.class)
                        .withId(remoteTask.getOwner().getReferenceElement().getIdPart()).execute();
            }
        }

        if (practitioner == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getForPractitionerFromServer",
                    "remoteTask doesn't reference a Practitioner, or referenced Practitioner returned null");
        }
        return practitioner;
    }

    // may be incomplete
    public class OriginalReferralObjects {
        public List<QuestionnaireResponse> questionnaireResponses;
        public Practitioner practitioner;
        public Task task;
        public List<ServiceRequest> serviceRequests;
        public List<Practitioner> requestors;
        public List<Specimen> specimens;
        public Patient patient;
        public Location location;
    }

    public class ReferralResultsImportObjects {
        public OriginalReferralObjects originalReferralObjects = new OriginalReferralObjects();
        public ServiceRequest serviceRequest;
        public DiagnosticReport diagnosticReport;
        public List<Observation> observations = new ArrayList<>();
    }
}
