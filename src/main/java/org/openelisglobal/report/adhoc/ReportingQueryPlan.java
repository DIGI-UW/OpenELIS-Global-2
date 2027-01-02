package org.openelisglobal.report.adhoc;

import java.sql.Timestamp;
import java.util.List;
import java.util.Set;

public record ReportingQueryPlan(Class<?> rootType, String rootEntity, List<ReportingSelectionPlan> selections,
        List<ReportingJoinPlan> joins, List<ReportingFilterPlan> filters, List<String> grouping,
        List<ReportingOrderPlan> ordering, String tieBreakerField, int offset, int limit) {

    public ReportingQueryPlan {
        selections = List.copyOf(selections);
        joins = List.copyOf(joins);
        filters = List.copyOf(filters);
        grouping = List.copyOf(grouping);
        ordering = List.copyOf(ordering);
    }

    public ReportingQueryPlan(Class<?> rootType, List<String> fields, String dateProperty, Timestamp startDate,
            Timestamp endDate, List<ReportingJoinPlan> joins, Set<String> authorizedLaboratoryIds,
            boolean unrestrictedScope) {
        this(rootType, "Analysis", legacySelections(fields), joins,
                legacyFilters(dateProperty, startDate, endDate, authorizedLaboratoryIds, unrestrictedScope),
                legacyGrouping(fields), legacyOrdering(fields), "id", 0, 100);
    }

    private static List<ReportingSelectionPlan> legacySelections(List<String> fields) {
        return fields.stream().map(field -> switch (field) {
        case "laboratory" -> new ReportingSelectionPlan("testSection.testSectionName", "laboratory",
                ReportingAggregation.NONE, String.class);
        case "test" -> new ReportingSelectionPlan("test.name", "test", ReportingAggregation.NONE, String.class);
        case "numberOfTests" ->
            new ReportingSelectionPlan("id", "numberOfTests", ReportingAggregation.COUNT_DISTINCT, Long.class);
        default -> throw new IllegalArgumentException("Unsupported legacy field: " + field);
        }).toList();
    }

    private static List<ReportingFilterPlan> legacyFilters(String dateProperty, Timestamp startDate, Timestamp endDate,
            Set<String> authorizedLaboratoryIds, boolean unrestrictedScope) {
        List<ReportingFilterPlan> filters = new java.util.ArrayList<>();
        filters.add(new ReportingFilterPlan(dateProperty, ReportingFilterOperator.GREATER_THAN_OR_EQUAL, startDate));
        filters.add(new ReportingFilterPlan(dateProperty, ReportingFilterOperator.LESS_THAN, endDate));
        if (!unrestrictedScope) {
            filters.add(new ReportingFilterPlan("testSection.id", ReportingFilterOperator.IN,
                    authorizedLaboratoryIds == null ? Set.of() : authorizedLaboratoryIds));
        }
        return List.copyOf(filters);
    }

    private static List<String> legacyGrouping(List<String> fields) {
        return fields.stream().filter(field -> !"numberOfTests".equals(field))
                .map(field -> "laboratory".equals(field) ? "testSection.testSectionName" : "test.name").toList();
    }

    private static List<ReportingOrderPlan> legacyOrdering(List<String> fields) {
        return fields.stream().filter(field -> !"numberOfTests".equals(field))
                .map(field -> new ReportingOrderPlan(
                        "laboratory".equals(field) ? "testSection.testSectionName" : "test.name",
                        ReportingSortDirection.ASC))
                .toList();
    }
}
