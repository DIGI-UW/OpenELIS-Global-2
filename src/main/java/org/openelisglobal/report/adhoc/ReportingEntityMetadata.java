package org.openelisglobal.report.adhoc;

import java.util.List;

public record ReportingEntityMetadata(String entityName, Class<?> javaType, List<ReportingFieldMetadata> fields,
        String primaryKey, ReportingEntityType entityType, boolean reportingEligible) {
}
