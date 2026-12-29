package org.openelisglobal.microbiology.form;

import java.math.BigDecimal;
import java.sql.Timestamp;
import org.openelisglobal.referral.action.beanitems.ReferralItem;

public class MicroIsolateWorkspaceRequestForm {
    public String cultureId, sampleItemId, sampleTypeId, purpose;
    public String gramStain, colonyMorphology, significance;
    public String organismId, identificationStatus, identificationMethod, reason, version;
    public BigDecimal confidence;
    public Timestamp identifiedAt;
    public String originalSpecimenTypeId, sendingOrganizationId, reportedOrganismId, reportedOrganismText;
    public String reportedIdentificationMethod, reportedPerformer;
    public String testId, performingLabId, referenceLabNumber;
    public ReferralItem referral;
    public java.util.List<ReferringAst> referringAst;

    public record ReferringAst(String antibioticId, String method, BigDecimal rawValue, String interpretation,
            String standard) {
    }
}
