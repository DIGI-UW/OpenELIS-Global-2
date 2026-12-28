package org.openelisglobal.report.adhoc;

import java.sql.Timestamp;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class ReportingQueryPlanner {

    private static final Set<String> SUPPORTED_FIELDS = Set.of("laboratory", "test", "numberOfTests");

    private final ReportingMetadataService metadataService;
    private final ReportingGraphService graphService;

    public ReportingQueryPlanner(ReportingMetadataService metadataService, ReportingGraphService graphService) {
        this.metadataService = metadataService;
        this.graphService = graphService;
    }

    public ReportingQueryPlan plan(ReportingQueryRequest request, Set<String> authorizedLaboratoryIds) {
        if (request == null || request.startDate() == null || request.endDate() == null) {
            throw new IllegalArgumentException("Start and end dates are required");
        }
        if (request.startDate().isAfter(request.endDate())) {
            throw new IllegalArgumentException("Start date must not be after end date");
        }

        List<String> fields = request.fields();
        if (fields.isEmpty()) {
            fields = List.of("laboratory", "test", "numberOfTests");
        }
        if (fields.size() > 3 || !SUPPORTED_FIELDS.containsAll(fields)
                || fields.stream().distinct().count() != fields.size()
                || !fields.containsAll(List.of("laboratory", "test", "numberOfTests"))) {
            throw new IllegalArgumentException("Unsupported or duplicate report field");
        }

        ReportingEntityMetadata analysis = resolveEntity("Analysis");
        resolveEntity("Test");
        resolveEntity("TestSection");

        if (!metadataHasField(analysis, "enteredDate")) {
            throw new IllegalArgumentException("Analysis.enteredDate is not available");
        }

        List<ReportingJoinPlan> joins = new ArrayList<>();
        joins.add(resolveJoin("Analysis", "TestSection", "testSection"));
        joins.add(resolveJoin("Analysis", "Test", "test"));

        Timestamp start = Timestamp.valueOf(request.startDate().atStartOfDay());
        Timestamp end = Timestamp.valueOf(request.endDate().atTime(LocalTime.MAX));
        return new ReportingQueryPlan(analysis.javaType(), fields, "enteredDate", start, end, joins,
                authorizedLaboratoryIds, authorizedLaboratoryIds == null);
    }

    private ReportingEntityMetadata resolveEntity(String name) {
        ReportingEntityMetadata metadata = metadataService.getEntity(name).orElse(null);
        if (metadata == null) {
            throw new IllegalArgumentException("Unknown reporting entity: " + name);
        }
        return metadata;
    }

    private boolean metadataHasField(ReportingEntityMetadata entity, String field) {
        return entity.fields().stream().anyMatch(candidate -> candidate.name().equals(field));
    }

    private ReportingJoinPlan resolveJoin(String source, String target, String property) {
        List<ReportingRelationshipMetadata> relationships = graphService.findRelationships(source, target);
        List<ReportingRelationshipMetadata> matches = relationships.stream()
                .filter(relationship -> source.equals(relationship.sourceEntity())
                        && property.equals(relationship.relationshipProperty()))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Ambiguous or unsupported relationship " + source + "." + property);
        }
        ReportingRelationshipMetadata relationship = matches.get(0);
        return new ReportingJoinPlan(source, relationship.targetEntity(), relationship.relationshipProperty());
    }
}
