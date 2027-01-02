package org.openelisglobal.report.adhoc;

import java.util.List;

public record ReportingQueryDefinition(String rootEntity, List<ReportingSelectionDefinition> selections,
        List<ReportingFilterDefinition> filters, List<String> grouping, List<ReportingOrderDefinition> ordering,
        int offset, int limit) {

    public ReportingQueryDefinition {
        selections = List.copyOf(selections);
        filters = filters == null ? List.of() : List.copyOf(filters);
        grouping = grouping == null ? List.of() : List.copyOf(grouping);
        ordering = ordering == null ? List.of() : List.copyOf(ordering);
    }
}
