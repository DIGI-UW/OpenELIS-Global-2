package org.openelisglobal.microbiology.form;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MicroReportReleaseRequestForm {
    public java.util.List<String> confirmedIncomingIds = java.util.List.of();
    public java.util.List<String> confirmedNewerReadingIds = java.util.List.of();
    public Long signatureId;
    public java.util.List<AstNotPerformed> astNotPerformed = java.util.List.of();

    public record AstNotPerformed(String isolateId, String reason, String organizationId, String note) {
    }
}
