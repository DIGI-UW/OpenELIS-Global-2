package org.openelisglobal.microbiology.form;

import java.math.BigDecimal;
import java.util.List;

public record MicroReferringResultForm(String isolateId, String sendingOrganizationId, String sendingOrganizationName,
        String originalSpecimenTypeId, String reportedOrganismId, String reportedOrganismName,
        String identificationMethod, String performer, List<Agent> agents) {

    public record Agent(String antibioticId, String antibioticName, String method, BigDecimal rawValue,
            String interpretation, String standard) {
    }
}
