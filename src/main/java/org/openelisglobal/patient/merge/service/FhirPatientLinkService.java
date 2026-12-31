package org.openelisglobal.patient.merge.service;

import java.util.List;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;

/**
 * Service for managing FHIR Patient link relationships during patient merge
 * operations. Implements FHIR R4 Patient.link functionality to establish
 * bidirectional relationships between merged patients and their primary
 * patient.
 *
 * @see <a href="https://www.hl7.org/fhir/patient.html#link">FHIR
 *      Patient.link</a>
 */
public interface FhirPatientLinkService {

    /**
     * Updates FHIR Patient resources with bidirectional link relationships after a
     * patient merge.
     *
     * <p>
     * This method performs the following operations:
     * <ul>
     * <li>Updates primary patient's FHIR resource with link type "replaces"
     * pointing to merged patient</li>
     * <li>Updates merged patient's FHIR resource with link type "replaced-by"
     * pointing to primary patient</li>
     * <li>Sets merged patient's active status to false</li>
     * </ul>
     *
     * <p>
     * Skips the update as a no-op when no local FHIR store is configured.
     *
     * <p>
     * Requirements:
     * <ul>
     * <li>FR-016: Primary patient MUST have link with type "replaces"</li>
     * <li>FR-017: Merged patient MUST have link with type "replaced-by" and active
     * = false</li>
     * </ul>
     *
     * @param primaryPatientId Internal database ID of the primary (surviving)
     *                         patient
     * @param mergedPatientId  Internal database ID of the merged (deactivated)
     *                         patient
     * @param primaryFhirUuid  FHIR UUID of the primary patient resource
     * @param mergedFhirUuid   FHIR UUID of the merged patient resource
     * @throws FhirLocalPersistingException If FHIR resource update fails or
     *                                      patients not found
     */
    void updatePatientLinks(String primaryPatientId, String mergedPatientId, String primaryFhirUuid,
            String mergedFhirUuid) throws FhirLocalPersistingException;

    /**
     * Validates that both patients' FHIR Patient resources exist in the FHIR store
     * before a merge executes.
     *
     * <p>
     * Skips all checks when no local FHIR store is configured.
     *
     * @param primaryFhirUuid FHIR UUID of the primary (surviving) patient resource
     * @param mergedFhirUuid  FHIR UUID of the merged (deactivated) patient resource
     * @throws FhirLocalPersistingException If a local FHIR store is configured and
     *                                      either it is unreachable or either
     *                                      patient's FHIR resource is not found in
     *                                      the FHIR store
     */
    void validateFhirResourcesExist(String primaryFhirUuid, String mergedFhirUuid) throws FhirLocalPersistingException;

    /**
     * Pre-validates that the local FHIR store is reachable and both patients' FHIR
     * Patient resources exist when a local FHIR store is configured.
     *
     * <p>
     * Skips all checks and returns an empty list when no local FHIR store is
     * configured.
     *
     * @param primaryFhirUuid FHIR UUID of the primary (surviving) patient resource
     * @param mergedFhirUuid  FHIR UUID of the merged (deactivated) patient resource
     * @return list of validation error messages, empty if skipped or valid
     */
    List<String> validateFhirPatientResources(String primaryFhirUuid, String mergedFhirUuid);

    /**
     * Checks if a patient has an associated FHIR resource (non-null fhirUuid).
     *
     * @param patientId Internal database ID of the patient
     * @return true if patient has a FHIR UUID, false otherwise
     */
    boolean hasFhirResource(String patientId);
}
