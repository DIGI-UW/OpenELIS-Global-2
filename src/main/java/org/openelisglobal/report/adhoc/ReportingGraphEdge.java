package org.openelisglobal.report.adhoc;

public record ReportingGraphEdge(String sourceEntity, String targetEntity, String relationshipProperty,
        ReportingCardinality cardinality, ReportingRelationshipDirection direction, boolean optional,
        String joinInformation) {

    public ReportingGraphEdge(ReportingRelationshipMetadata relationship) {
        this(relationship.sourceEntity(), relationship.targetEntity(), relationship.relationshipProperty(),
                relationship.cardinality(), relationship.direction(), relationship.optional(),
                relationship.joinInformation());
    }
}
