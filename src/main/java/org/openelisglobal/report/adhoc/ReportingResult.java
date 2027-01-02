package org.openelisglobal.report.adhoc;

import java.util.List;
import java.util.Map;

public record ReportingResult(List<ReportingColumnDefinition> columns, List<Map<String, Object>> rows,
        long executionDurationMillis, int totalReturnedRows) {
}
