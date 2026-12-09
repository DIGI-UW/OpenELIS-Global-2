package org.openelisglobal.configuration.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * OGC-1753: a value one column could not use is skipped on its own while its
 * row still loads. The line warns, and the file's SUMMARY line counts the
 * skipped values per column after the usual counts, so the startup log tells
 * how many were left out without failing any row.
 */
public class CsvLoadSummaryValueSkippedTest {

    @Test
    public void aSkippedValueWarnsOnItsLine_andIsCountedPerColumnInTheSummaryLine() {
        CsvLoadSummary summary = new CsvLoadSummary("organizations", "organizations_1_facilities.csv");
        summary.record(LoadedRow.created("Butibam Aid Post"), "Test", 2);
        summary.valueSkipped("supervisingFacility", "Test", 2, "supervising facility 'Nowhere' not found");
        summary.valueSkipped("supervisingFacility", "Test", 3, "supervising facility 'Elsewhere' not found");

        assertEquals("SUMMARY file=organizations_1_facilities.csv domain=organizations created=1 updated=0"
                + " skipped=0 supervisingFacilitySkipped=2", summary.toLine());
        assertEquals(2, summary.getSkippedValues().get("supervisingFacility").intValue());
        assertTrue(summary.getRows().stream().anyMatch(row -> row.lineNumber() == 3
                && row.outcome() == CsvLoadSummary.Outcome.WARNING && row.reason().contains("Elsewhere")));
    }

    @Test
    public void withoutSkippedValues_theSummaryLineIsUnchanged() {
        CsvLoadSummary summary = new CsvLoadSummary("organizations", "organizations.csv");
        assertEquals("SUMMARY file=organizations.csv domain=organizations created=0 updated=0 skipped=0",
                summary.toLine());
    }
}
