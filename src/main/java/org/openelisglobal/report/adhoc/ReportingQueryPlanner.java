package org.openelisglobal.report.adhoc;

import jakarta.persistence.criteria.JoinType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ReportingQueryPlanner {

    private final ReportingMetadataService metadataService;
    private final ReportingGraphService graphService;

    public ReportingQueryPlanner(ReportingMetadataService metadataService, ReportingGraphService graphService) {
        this.metadataService = metadataService;
        this.graphService = graphService;
    }

    public ReportingQueryPlan plan(ReportingQueryDefinition definition) {
        if (definition == null || definition.rootEntity() == null || definition.rootEntity().isBlank()) {
            throw new IllegalArgumentException("Root reporting entity is required");
        }
        ReportingEntityMetadata root = resolveEntity(definition.rootEntity());
        if (!root.reportingEligible()) {
            throw new IllegalArgumentException("Reporting is not enabled for entity: " + root.entityName());
        }
        if (definition.selections().isEmpty()) {
            throw new IllegalArgumentException("At least one report selection is required");
        }

        Map<String, ReportingJoinPlan> joinsByPath = new LinkedHashMap<>();
        List<ReportingSelectionPlan> selections = new ArrayList<>();
        for (ReportingSelectionDefinition selection : definition.selections()) {
            validateSelection(selection);
            ReportingFieldMetadata field = resolveField(root, selection.fieldPath(), joinsByPath);
            selections.add(new ReportingSelectionPlan(selection.fieldPath(), selection.alias(), selection.aggregation(),
                    field.javaType()));
        }
        List<ReportingFilterPlan> filters = new ArrayList<>();
        for (ReportingFilterDefinition filter : definition.filters()) {
            validateFilter(filter);
            resolveField(root, filter.fieldPath(), joinsByPath);
            filters.add(new ReportingFilterPlan(filter.fieldPath(), filter.operator(), filter.value()));
        }
        List<String> grouping = new ArrayList<>();
        for (String fieldPath : definition.grouping()) {
            resolveField(root, fieldPath, joinsByPath);
            grouping.add(fieldPath);
        }
        List<ReportingOrderPlan> ordering = new ArrayList<>();
        for (ReportingOrderDefinition order : definition.ordering()) {
            resolveField(root, order.fieldPath(), joinsByPath);
            ordering.add(new ReportingOrderPlan(order.fieldPath(), order.direction()));
        }
        if (root.primaryKey() == null || root.primaryKey().isBlank()) {
            throw new IllegalArgumentException("Root entity has no primary key: " + root.entityName());
        }
        return new ReportingQueryPlan(root.javaType(), root.entityName(), List.copyOf(selections),
                List.copyOf(joinsByPath.values()), List.copyOf(filters), List.copyOf(grouping), List.copyOf(ordering),
                root.primaryKey(), definition.offset(), definition.limit());
    }

    private ReportingFieldMetadata resolveField(ReportingEntityMetadata root, String fieldPath,
            Map<String, ReportingJoinPlan> joinsByPath) {
        if (fieldPath == null || fieldPath.isBlank()) {
            throw new IllegalArgumentException("Report field path is required");
        }
        String[] segments = fieldPath.split("\\.");
        ReportingEntityMetadata current = root;
        String parentPath = "";
        String resolvedPath = "";
        for (int index = 0; index < segments.length - 1; index++) {
            String relationship = segments[index];
            ReportingRelationshipMetadata match = resolveRelationship(current, relationship);
            resolvedPath = resolvedPath.isEmpty() ? relationship : resolvedPath + "." + relationship;
            ReportingJoinPlan join = joinsByPath.get(resolvedPath);
            if (join == null) {
                join = new ReportingJoinPlan(resolvedPath.replace(".", "__"), parentPath, current.entityName(),
                        relationship, match.targetEntity(), match.optional() ? JoinType.LEFT : JoinType.INNER,
                        match.optional(), resolvedPath);
                joinsByPath.put(resolvedPath, join);
            }
            parentPath = resolvedPath;
            current = resolveEntity(match.targetEntity());
        }
        String fieldName = segments[segments.length - 1];
        ReportingFieldMetadata field = current.fields().stream()
                .filter(candidate -> candidate.name().equals(fieldName) && candidate.reportable()).findFirst()
                .orElse(null);
        if (field == null || field.association()) {
            throw new IllegalArgumentException("Unknown or non-reportable field: " + fieldPath);
        }
        return field;
    }

    private ReportingRelationshipMetadata resolveRelationship(ReportingEntityMetadata source, String relationship) {
        List<ReportingGraphEdge> matches = graphService.getReportingGraph().edges().stream()
                .filter(edge -> source.entityName().equals(edge.sourceEntity())
                        && relationship.equals(edge.relationshipProperty()))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException(
                    "Ambiguous or unsupported relationship " + source.entityName() + "." + relationship);
        }
        ReportingGraphEdge edge = matches.get(0);
        return new ReportingRelationshipMetadata(edge.sourceEntity(), edge.targetEntity(), edge.relationshipProperty(),
                edge.cardinality(), edge.direction(), edge.optional(), edge.joinInformation());
    }

    private ReportingEntityMetadata resolveEntity(String name) {
        ReportingEntityMetadata metadata = metadataService.getEntity(name).orElse(null);
        if (metadata == null) {
            throw new IllegalArgumentException("Unknown reporting entity: " + name);
        }
        return metadata;
    }

    private void validateSelection(ReportingSelectionDefinition selection) {
        if (selection == null || selection.fieldPath() == null || selection.alias() == null
                || selection.alias().isBlank() || selection.aggregation() == null) {
            throw new IllegalArgumentException("Selection field, alias, and aggregation are required");
        }
    }

    private void validateFilter(ReportingFilterDefinition filter) {
        if (filter == null || filter.fieldPath() == null || filter.operator() == null) {
            throw new IllegalArgumentException("Filter field and operator are required");
        }
    }
}
