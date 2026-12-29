package org.openelisglobal.report.adhoc;

public record ReportingSelectionPlan(String fieldPath, String alias, ReportingAggregation aggregation,
        Class<?> javaType) {
}
