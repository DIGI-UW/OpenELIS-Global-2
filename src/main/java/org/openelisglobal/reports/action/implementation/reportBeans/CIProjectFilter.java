package org.openelisglobal.reports.action.implementation.reportBeans;

final class CIProjectFilter {

    private CIProjectFilter() {
    }

    static String build(String projectStr) {
        if (projectStr == null || projectStr.isBlank()) {
            return "";
        }
        String trimmed = projectStr.trim();
        if (!trimmed.matches("\\d+")) {
            throw new IllegalArgumentException("Invalid project ID: must be numeric");
        }
        return " AND sp.proj_id = " + trimmed;
    }
}