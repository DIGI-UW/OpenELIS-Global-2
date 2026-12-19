package org.openelisglobal.microbiology.service;

import java.util.List;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseAmendment;
import org.openelisglobal.microbiology.valueholder.MicroReportVersion;
import org.openelisglobal.microbiology.valueholder.MicroReportVersionSource;
import org.openelisglobal.microbiology.valueholder.MicroReportVersionType;

public interface MicroReportVersionService {

    MicroReportVersion ensureFinalBaseline(MicroCase microCase);

    MicroReportVersion recordPreliminary(String caseId, MicroReportProjectionResult projection, String performedBy);

    MicroReportVersion recordInitialFinal(String caseId, MicroReportProjectionResult projection, String performedBy);

    MicroReportVersion recordAmendedFinal(MicroCaseAmendment amendment, MicroReportProjectionResult projection,
            String performedBy);

    List<MicroReportVersion> getVersions(String caseId);

    List<org.openelisglobal.microbiology.form.MicroReportVersionForm> getVersionForms(String caseId);

    List<MicroReportVersionSource> getSourcesForCase(String caseId);

    java.sql.Timestamp lastAmendedReleaseForOrder(String sampleId);

    static java.sql.Timestamp lastAmendedRelease(List<MicroReportVersion> versions) {
        return versions.stream()
                .filter(version -> MicroReportVersionType.AMENDED.name().equals(version.getReleaseType()))
                .map(MicroReportVersion::getReleasedAt).filter(java.util.Objects::nonNull)
                .max(java.util.Comparator.naturalOrder()).orElse(null);
    }
}
