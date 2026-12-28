package org.openelisglobal.report.adhoc;

public record ReportingRelationshipMetadata(String sourceEntity, String targetEntity, String relationshipProperty,
        ReportingCardinality cardinality, ReportingRelationshipDirection direction, boolean optional,
        String joinInformation) {
}
