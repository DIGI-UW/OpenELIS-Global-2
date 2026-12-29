package org.openelisglobal.report.adhoc;

public record ReportingFilterPlan(String fieldPath, ReportingFilterOperator operator, Object value) {
}
