package org.openelisglobal.microbiology.service;

import org.openelisglobal.organization.service.OrganizationService;

public record MicroPerformingLab(String performingLabId, String referenceLabNumber) {

    public static MicroPerformingLab of(OrganizationService organizations, String labId, String number) {
        String lab = labId == null || labId.isBlank() ? null : labId.trim();
        String labNumber = number == null || number.isBlank() ? null : number.trim();
        if (lab == null && labNumber != null)
            throw new IllegalArgumentException("MICROBIOLOGY_PERFORMING_LAB_REQUIRED");
        if (labNumber != null && labNumber.length() > 80)
            throw new IllegalArgumentException("MICROBIOLOGY_REFERENCE_LAB_NUMBER");
        if (lab != null) {
            var organization = organizations.getOrganizationById(lab);
            if (organization == null || !"Y".equals(organization.getIsActive()))
                throw new IllegalArgumentException("MICROBIOLOGY_PERFORMING_LAB");
        }
        return new MicroPerformingLab(lab, labNumber);
    }
}
