package org.openelisglobal.report.adhoc;

import java.time.LocalDate;
import java.util.List;

public record ReportingQueryRequest(List<String> fields, LocalDate startDate, LocalDate endDate, String laboratoryId,
        int offset, int limit) {

    public ReportingQueryRequest {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }
}
