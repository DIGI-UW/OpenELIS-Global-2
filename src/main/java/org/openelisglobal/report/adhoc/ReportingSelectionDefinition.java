package org.openelisglobal.report.adhoc;

public record ReportingSelectionDefinition(String fieldPath, String alias, ReportingAggregation aggregation) {
}
