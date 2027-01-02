package org.openelisglobal.report.adhoc;

public record ReportingGraphNode(String entityKey, Class<?> javaType, String displayName, boolean reportingEligible) {
}
