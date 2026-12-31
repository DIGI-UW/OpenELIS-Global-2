package org.openelisglobal.microbiology.service;

import org.openelisglobal.microbiology.form.MicroReportReleaseRequestForm;
import org.openelisglobal.microbiology.valueholder.MicroCase;

public interface MicroReportReleaseService {

    MicroCase releasePreliminary(String caseId, String performedBy);

    MicroCase releaseFinal(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed);

    MicroCase releaseFinal(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed, Long signatureId);

    MicroCase releaseFinal(String caseId, String performedBy);

    MicroCase releaseAmended(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed);

    MicroCase releaseAmended(String caseId, String performedBy, java.util.List<String> confirmedIncomingIds,
            java.util.List<String> confirmedNewerReadingIds,
            java.util.List<MicroReportReleaseRequestForm.AstNotPerformed> astNotPerformed, Long signatureId);

    MicroCase releaseAmended(String caseId, String performedBy);
}
