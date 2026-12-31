package org.openelisglobal.reports.action.implementation.reportBeans;

import java.util.List;

/**
 * One accrediting body's line of the coverage block (FRS OGC-1111 FR-A35): the
 * tests on the order within the body's scope, in report order.
 *
 * @param body  the accrediting body's name
 * @param tests the in-scope tests as the result rows name them
 * @param total how many distinct tests the order prints
 */
public record ReportCoverageLine(String body, List<String> tests, int total) {
}
