package org.openelisglobal.report.adhoc;

import jakarta.persistence.criteria.JoinType;

public record ReportingJoinPlan(String joinId, String parentPath, String sourceEntity, String relationshipAttribute,
        String targetEntity, JoinType joinType, boolean optional, String resolvedPath) {

    public ReportingJoinPlan(String sourceEntity, String targetEntity, String property) {
        this(property, "", sourceEntity, property, targetEntity, JoinType.INNER, false, property);
    }

    public String property() {
        return relationshipAttribute;
    }
}
