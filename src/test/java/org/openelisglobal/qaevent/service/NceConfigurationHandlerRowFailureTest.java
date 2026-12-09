package org.openelisglobal.qaevent.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.qaevent.valueholder.NceCategory;
import org.openelisglobal.qaevent.valueholder.NceType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * An NCE categories or types file keeps its good rows when the database refuses
 * one row. Each file used to run in one transaction, so the refused row marked
 * it rollback-only and the commit dropped every row of the file (OGC-1751).
 */
public class NceConfigurationHandlerRowFailureTest extends BaseWebContextSensitiveTest {

    private static final String DISPLAY_KEY_TOO_LONG = "nce." + "x".repeat(100);

    @Autowired
    @Qualifier("nceCategoryConfigurationHandler")
    private DomainConfigurationHandler categoryHandler;

    @Autowired
    @Qualifier("nceTypeConfigurationHandler")
    private DomainConfigurationHandler typeHandler;

    @Autowired
    private NceCategoryService nceCategoryService;

    @Autowired
    private NceTypeService nceTypeService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/nce-type.xml");
    }

    @Test
    public void aCategoryRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        categoryHandler.processConfiguration(csv("name,displayKey,active\n" //
                + "Row Failure Category A,nce.rowfailure.a,Y\n" //
                + "Row Failure Category B," + DISPLAY_KEY_TOO_LONG + ",Y\n" //
                + "Row Failure Category C,nce.rowfailure.c,Y\n"), "nce-categories.csv");

        assertTrue(categoryExists("Row Failure Category A"));
        assertFalse(categoryExists("Row Failure Category B"));
        assertTrue(categoryExists("Row Failure Category C"));
        assertOneRefusedRow(categoryHandler.getLastSummary(), 3);
    }

    @Test
    public void aTypeRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        typeHandler.processConfiguration(csv("name,displayKey,categoryName,active\n" //
                + "Row Failure Type A,nce.rowfailure.type.a,,Y\n" //
                + "Row Failure Type B," + DISPLAY_KEY_TOO_LONG + ",,Y\n" //
                + "Row Failure Type C,nce.rowfailure.type.c,,Y\n"), "nce-types.csv");

        assertTrue(typeExists("Row Failure Type A"));
        assertFalse(typeExists("Row Failure Type B"));
        assertTrue(typeExists("Row Failure Type C"));
        assertOneRefusedRow(typeHandler.getLastSummary(), 3);
    }

    @Test
    public void aCategoryNamedTwiceIsUpdatedByBothRows() throws Exception {
        categoryHandler.processConfiguration(csv("name,displayKey,active\n" //
                + "Improper Storage Conditions,nce.rowfailure.first,Y\n" //
                + "Improper Storage Conditions,nce.rowfailure.second,N\n"), "nce-categories.csv");

        assertEquals("SUMMARY file=nce-categories.csv domain=nce-categories created=0 updated=2 skipped=0",
                categoryHandler.getLastSummary().toLine());
        NceCategory stored = nceCategoryService.getAllNceCategories().stream()
                .filter(c -> "Improper Storage Conditions".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("nce.rowfailure.second", stored.getDisplayKey());
        assertFalse(stored.getActive());
    }

    @Test
    public void aTypeNamedTwiceIsUpdatedByBothRows() throws Exception {
        typeHandler.processConfiguration(csv("name,displayKey,categoryName,active\n" //
                + "missing label,nce.rowfailure.type.first,,Y\n" //
                + "missing label,nce.rowfailure.type.second,,N\n"), "nce-types.csv");

        assertEquals("SUMMARY file=nce-types.csv domain=nce-types created=0 updated=2 skipped=0",
                typeHandler.getLastSummary().toLine());
        NceType stored = nceTypeService.getAllNceTypes().stream().filter(t -> "missing label".equals(t.getName()))
                .findFirst().orElseThrow();
        assertEquals("nce.rowfailure.type.second", stored.getDisplayKey());
        assertFalse(stored.getActive());
    }

    @Test
    public void aCategoryCreatedEarlierInTheFileIsUpdatedByALaterRow() throws Exception {
        categoryHandler.processConfiguration(csv("name,displayKey,active\n" //
                + "Row Failure Category D,nce.rowfailure.d,Y\n" //
                + "Row Failure Category D,nce.rowfailure.d2,Y\n"), "nce-categories.csv");

        assertEquals("SUMMARY file=nce-categories.csv domain=nce-categories created=1 updated=1 skipped=0",
                categoryHandler.getLastSummary().toLine());
    }

    private boolean categoryExists(String name) {
        return nceCategoryService.getAllNceCategories().stream().anyMatch(c -> name.equals(c.getName()));
    }

    private boolean typeExists(String name) {
        return nceTypeService.getAllNceTypes().stream().anyMatch(t -> name.equals(t.getName()));
    }

    static void assertOneRefusedRow(CsvLoadSummary summary, int lineNumber) {
        assertEquals(summary.toLine(), 2, summary.getCreated() + summary.getUpdated());
        assertEquals(summary.toLine(), 1, summary.getSkipped());
        CsvLoadSummary.RowOutcome refused = summary.getRows().stream()
                .filter(row -> row.outcome() == CsvLoadSummary.Outcome.SKIPPED).findFirst().orElseThrow();
        assertEquals(lineNumber, refused.lineNumber());
        assertTrue(refused.reason(), refused.reason().contains("too long"));
    }

    static ByteArrayInputStream csv(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
