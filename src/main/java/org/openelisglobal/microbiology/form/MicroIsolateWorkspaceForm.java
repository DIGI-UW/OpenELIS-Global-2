package org.openelisglobal.microbiology.form;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService;

public class MicroIsolateWorkspaceForm {
    public List<Isolate> isolates;
    public List<Referral> referrals;
    public boolean referred;
    public String referringOrganizationId;
    public java.util.Map<String, MicroReferringResultForm> referringResults = new java.util.LinkedHashMap<>();

    public record Isolate(String id, String label, String cultureId, String cultureLabel, String sourceSampleItemId,
            String sampleItemId, String sampleItemLabel, String gramStain, String colonyMorphology, String significance,
            String organismId, String organismName, String status, String method, BigDecimal confidence,
            Timestamp identifiedAt, String createdBy, Timestamp createdAt, boolean received,
            String sendingOrganizationId, String sendingOrganizationName, String originalSpecimenTypeId,
            String reportedOrganismId, String reportedOrganismText, String reportedOrganismName, boolean mismatch,
            String organismDiscrepancy, List<MicroReferralDiscrepancyService.Comparison> referralAgents,
            String mismatchAcknowledgedBy, Timestamp mismatchAcknowledgedAt, boolean canIdentify, boolean canReidentify,
            boolean canAcknowledge, String version, List<Identification> history,
            org.openelisglobal.microbiology.service.MicroPerformingLab performingLab, String performingLabName,
            String mismatchAcknowledgedByDisplay) {
    }

    public record Identification(String id, String organismId, String organismName, String status, String method,
            BigDecimal confidence, Timestamp identifiedAt, String by, Timestamp at, String reason, String amendmentId,
            String byDisplay) {
    }

    public record Referral(String id, String sampleItemId, String testName, String organizationName, String status,
            Timestamp sentAt, String transportDetails) {
    }

    public static class Options {
        public List<IdValuePair> sampleTypes, originalSpecimenTypes, organizations, referralOrganizations, reasons,
                methods, antibiotics;
        public List<Test> tests;
        public List<Source> sources;
    }

    public record Source(String id, String value, String sampleTypeId) {
    }

    public record Test(String id, String name, List<String> sampleTypeIds) {
    }
}
