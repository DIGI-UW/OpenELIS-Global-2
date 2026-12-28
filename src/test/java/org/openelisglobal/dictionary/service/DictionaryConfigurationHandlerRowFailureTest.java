package org.openelisglobal.dictionary.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A dictionaries file keeps its good rows when one row is refused. The whole
 * file used to run in one transaction: a row the service or the database
 * refused marked it rollback-only, the loader logged the file as loaded, and
 * the commit then dropped every row of it (OGC-1751).
 */
public class DictionaryConfigurationHandlerRowFailureTest extends BaseWebContextSensitiveTest {

    private static final String CATEGORY = "Category Name 1";

    @Autowired
    @Qualifier("dictionaryConfigurationHandler")
    private DomainConfigurationHandler handler;

    @Autowired
    private DictionaryService dictionaryService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/dictionary.xml");
    }

    @Test
    public void aRowRepeatingAnAbbreviationIsSkippedAndTheOtherRowsLoad() throws Exception {
        load("category,dictEntry,localAbbreviation,isActive,sortOrder\n" //
                + CATEGORY + ",Alpha1751,A1751,Y,1\n" //
                + CATEGORY + ",Beta1751,B1751,Y,2\n" //
                + CATEGORY + ",Gamma1751,A1751,Y,3\n" //
                + CATEGORY + ",Delta1751,D1751,Y,4\n");

        assertNotNull(entry("Alpha1751"));
        assertNotNull(entry("Beta1751"));
        assertNull(entry("Gamma1751"));
        assertNotNull(entry("Delta1751"));

        CsvLoadSummary summary = handler.getLastSummary();
        assertEquals(3, summary.getCreated());
        assertEquals(1, summary.getSkipped());
        String reason = skippedReason(summary, 4);
        assertTrue(reason, reason.contains("A1751") && reason.contains("Alpha1751"));
    }

    @Test
    public void aRowRepeatingAnExistingEntryNamesItAndTheOtherRowsLoad() throws Exception {
        load("category,dictEntry,localAbbreviation\n" //
                + CATEGORY + ",Alpha1751,A1751\n" //
                + CATEGORY + ",DICTIONARY ENTRY 1,\n" //
                + CATEGORY + ",Delta1751,D1751\n");

        assertNotNull(entry("Alpha1751"));
        assertNotNull(entry("Delta1751"));
        assertNull(entry("DICTIONARY ENTRY 1"));

        String reason = skippedReason(handler.getLastSummary(), 3);
        assertTrue(reason, reason.contains("Dictionary Entry 1"));
    }

    @Test
    public void aRowTheDatabaseRefusesIsSkippedWithItsReasonAndTheOtherRowsLoad() throws Exception {
        load("category,dictEntry,localAbbreviation\n" //
                + CATEGORY + ",Alpha1751,A1751\n" //
                + CATEGORY + ",Epsilon1751," + "E".repeat(61) + "\n" //
                + CATEGORY + ",Delta1751,D1751\n");

        assertNotNull(entry("Alpha1751"));
        assertNull(entry("Epsilon1751"));
        assertNotNull(entry("Delta1751"));

        String reason = skippedReason(handler.getLastSummary(), 3);
        assertTrue(reason, reason.contains("too long"));
    }

    @Test
    public void theSummaryCountsCreatedAndUpdatedRows() throws Exception {
        load("category,dictEntry,localAbbreviation\n" //
                + CATEGORY + ",Alpha1751,A1751\n" //
                + CATEGORY + ",Dictionary Entry 1,\n");

        CsvLoadSummary summary = handler.getLastSummary();
        assertEquals("SUMMARY file=row-failure.csv domain=dictionaries created=1 updated=1 skipped=0",
                summary.toLine());
    }

    private void load(String csv) throws Exception {
        handler.processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "row-failure.csv");
    }

    private Dictionary entry(String name) {
        return dictionaryService.getDictionaryEntryByNameAndCategoryName(name, CATEGORY);
    }

    private static String skippedReason(CsvLoadSummary summary, int lineNumber) {
        List<CsvLoadSummary.RowOutcome> skipped = summary.getRows().stream()
                .filter(row -> row.lineNumber() == lineNumber && row.outcome() == CsvLoadSummary.Outcome.SKIPPED)
                .toList();
        assertEquals("line " + lineNumber + " skipped once: " + summary.getRows(), 1, skipped.size());
        return skipped.get(0).reason();
    }
}
