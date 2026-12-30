package org.openelisglobal.fhir.service;

import org.openelisglobal.organization.valueholder.Organization;

/**
 * OpenELIS Organization to and from FHIR Organization.
 */
public interface OrganizationTransformService {

    /**
     * OGC-1753: the facility an organization reports through (an aid post's health
     * centre), as a reference to that facility's Organization. FHIR R4 gives
     * {@code Organization.partOf} to the geographic parent and
     * {@code Location.partOf} to physical containment, so the supervising facility
     * travels in this extension on both.
     */
    String SUPERVISING_FACILITY_EXTENSION = "http://openelis-global.org/fhir/StructureDefinition/supervising-facility";

    org.hl7.fhir.r4.model.Organization transformToFhirOrganization(Organization organization);

    /**
     * The Location that stands for an organization's site: same id as the
     * Organization, managed by it. ServiceRequest.locationReference and the subject
     * of a patientless order point at it. Null for an organization without a FHIR
     * id.
     */
    org.hl7.fhir.r4.model.Location transformToFhirLocation(Organization organization);

    Organization transformToOrganization(org.hl7.fhir.r4.model.Organization fhirOrganization);
}
