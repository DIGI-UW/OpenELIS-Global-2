package org.openelisglobal.dataexchange.fhir.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.Task;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;

public interface FhirPersistanceService {

    Bundle createFhirResourceInFhirStore(Resource resource) throws FhirLocalPersistingException;

    Bundle updateFhirResourceInFhirStore(Resource resource) throws FhirLocalPersistingException;

    Bundle createUpdateFhirResourcesInFhirStore(FhirOperations fhirOperations) throws FhirLocalPersistingException;

    Bundle createUpdateFhirResourcesInFhirStore(List<FhirOperations> fhirOperationsList)
            throws FhirLocalPersistingException;

    List<ServiceRequest> getAllServiceRequestByAccessionNumber(String accessionNumber);

    /**
     * The first organization the store holds under exactly this name. A store that
     * cannot be reached finds nothing, as {@link #getFhirOrganizationByUuid} does:
     * sending a referral resolves its reference laboratory this way inside the save
     * that records the referral, and a failed lookup must not fail that save
     * (OGC-1750).
     */
    Optional<Organization> getFhirOrganizationByName(String orgName);

    /**
     * The organization as its own uuid identifies it. A peer addresses this
     * installation's organizations by that uuid, so it is the identity to resolve
     * on; the name is only a fallback for rows that predate one. A store that
     * cannot be reached finds nothing.
     */
    Optional<Organization> getFhirOrganizationByUuid(String uuid);

    Optional<Patient> getPatientByUuid(String guid);

    Optional<ServiceRequest> getServiceRequestByAnalysisUuid(String uuid);

    Optional<Specimen> getSpecimenBySampleItemUuid(String uuid);

    Optional<Specimen> getSpecimenByUuid(String uuid);

    Optional<ServiceRequest> getServiceRequestBySpecimenUuid(String specimenUuid);

    Optional<org.hl7.fhir.r4.model.SupplyDelivery> getSupplyDeliveryByUuid(String uuid);

    Optional<DiagnosticReport> getDiagnosticReportByAnalysisUuid(String uuid);

    Optional<Task> getTaskBasedOnServiceRequest(String referringId);

    Optional<ServiceRequest> getServiceRequestByReferingId(String referringId);

    Optional<Task> getTaskBasedOnTask(String taskId);

    Bundle createUpdateFhirResourcesInFhirStore(Map<String, Resource> createResources,
            Map<String, Resource> updateResources) throws FhirLocalPersistingException;

    Bundle updateFhirResourcesInFhirStore(Map<String, Resource> resources) throws FhirLocalPersistingException;

    Bundle makeTransactionBundleForCreate(Map<String, Resource> resources);

    Bundle createFhirResourcesInFhirStore(Map<String, Resource> resources) throws FhirLocalPersistingException;

    /**
     * Whether a local FHIR store is configured (regardless of whether it is
     * currently reachable).
     */
    boolean isFhirStoreConfigured();

    /**
     * Whether the FHIR store answers at all: false when none is configured or it
     * cannot be reached. One cheap call, so that work that would fail the same way
     * against every resource is not attempted resource by resource (OGC-1802).
     */
    boolean storeReachable();

    // Optional<ServiceRequest> getTaskBasedOnServiceRequests(List<ServiceRequest>
    // serviceRequests);

}
