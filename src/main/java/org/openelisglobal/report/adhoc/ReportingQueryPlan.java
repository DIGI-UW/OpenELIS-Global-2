package org.openelisglobal.report.adhoc;

import java.sql.Timestamp;
import java.util.List;
import java.util.Set;

public record ReportingQueryPlan(Class<?> rootType, List<String> fields, String dateProperty, Timestamp startDate,
        Timestamp endDate, List<ReportingJoinPlan> joins, Set<String> authorizedLaboratoryIds,
        boolean unrestrictedScope) {

    public ReportingQueryPlan {
        fields = List.copyOf(fields);
        joins = List.copyOf(joins);
        authorizedLaboratoryIds = authorizedLaboratoryIds == null ? Set.of() : Set.copyOf(authorizedLaboratoryIds);
    }
}
