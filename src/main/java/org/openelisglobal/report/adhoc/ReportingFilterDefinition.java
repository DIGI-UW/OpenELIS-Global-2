package org.openelisglobal.report.adhoc;

public record ReportingFilterDefinition(String fieldPath, ReportingFilterOperator operator, Object value) {
}
