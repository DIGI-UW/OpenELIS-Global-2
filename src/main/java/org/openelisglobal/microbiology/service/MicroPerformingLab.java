package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.openelisglobal.organization.service.OrganizationService;

public record MicroPerformingLab(String performingLabId, String referenceLabNumber) {

    public static MicroPerformingLab of(OrganizationService organizations, String labId, String number) {
        String lab = labId == null || labId.isBlank() ? null : labId.trim();
        String labNumber = number == null || number.isBlank() ? null : number.trim();
        if (lab == null && labNumber != null)
            throw new IllegalArgumentException("MICROBIOLOGY_PERFORMING_LAB_REQUIRED");
        if (labNumber != null && labNumber.length() > 80)
            throw new IllegalArgumentException("MICROBIOLOGY_REFERENCE_LAB_NUMBER");
        if (lab != null && organizations.getOrganizationsByTypeName("organizationName", "referralLab").stream()
                .noneMatch(o -> o.getId().equals(lab) && "Y".equals(o.getIsActive())))
            throw new IllegalArgumentException("MICROBIOLOGY_PERFORMING_LAB");
        return new MicroPerformingLab(lab, labNumber);
    }

    public ObjectNode named(OrganizationService organizations) {
        var lab = performingLabId == null ? null : organizations.getOrganizationById(performingLabId);
        return JsonNodeFactory.instance.objectNode().put("performingLabId", performingLabId)
                .put("performingLabName", lab == null ? performingLabId : lab.getOrganizationName())
                .put("referenceLabNumber", referenceLabNumber);
    }
}
