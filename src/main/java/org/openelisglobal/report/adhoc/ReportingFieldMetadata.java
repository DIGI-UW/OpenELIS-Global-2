package org.openelisglobal.report.adhoc;

public record ReportingFieldMetadata(String name, Class<?> javaType, ReportingAttributeType attributeType, boolean id,
        boolean association, boolean reportable) {
}
