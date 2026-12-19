package org.openelisglobal.compliance.form;

import org.openelisglobal.compliance.valueholder.ComplianceStandard.ComplianceStandardStatus;

/**
 * One page of the Compliance Standards list: the page and its size, the text
 * searched in the name, issuing body, regulation number and region, the status,
 * region and sample type filters, and the column the page is sorted by.
 */
public record ComplianceStandardListQuery(int page, int size, String search, ComplianceStandardStatus status,
        String countryRegion, String sampleType, String sortBy, boolean descending) {

    public static final int MAX_SIZE = 1000;

    public ComplianceStandardListQuery {
        page = Math.max(0, page);
        size = Math.min(Math.max(1, size), MAX_SIZE);
    }

    public int firstResult() {
        long first = (long) page * size;
        return first > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) first;
    }
}
