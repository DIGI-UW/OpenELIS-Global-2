package org.openelisglobal.vector.service;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A vector species or trap types file keeps its good rows when the database
 * refuses one row. Each file used to run in one transaction, so the refused row
 * marked it rollback-only and the commit dropped every row of the file
 * (OGC-1751).
 */
public class VectorConfigurationHandlerRowFailureTest extends BaseWebContextSensitiveTest {

    private static final String SAMPLE_TYPE_ID = "800";

    @Autowired
    @Qualifier("vectorSpeciesConfigurationHandler")
    private DomainConfigurationHandler speciesHandler;

    @Autowired
    @Qualifier("vectorTrapTypeConfigurationHandler")
    private DomainConfigurationHandler trapTypeHandler;

    @Autowired
    private VectorSpeciesService vectorSpeciesService;

    @Autowired
    private VectorTrapTypeService vectorTrapTypeService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/vector-specimen-identification.xml");
    }

    @Test
    public void aSpeciesRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        speciesHandler.processConfiguration(csv("genus,species,sampleTypeAbbrev\n" //
                + "Aedes,aegypti,mosq\n" //
                + "G" + "x".repeat(100) + ",refused,mosq\n" //
                + "Culex,pipiens,mosq\n"), "vector-species.csv");

        assertTrue(speciesExists("Aedes"));
        assertFalse(speciesExists("refused"));
        assertTrue(speciesExists("Culex"));
        assertOneRefusedRow(speciesHandler.getLastSummary());
    }

    @Test
    public void aTrapTypeRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        trapTypeHandler.processConfiguration(csv("name,description,isActive,sampleTypeAbbrevs\n" //
                + "Row Failure Trap A,Light trap,Y,mosq\n" //
                + "Row Failure Trap B," + "x".repeat(256) + ",Y,mosq\n" //
                + "Row Failure Trap C,Gravid trap,Y,mosq\n"), "vector-trap-types.csv");

        assertTrue(trapTypeExists("Row Failure Trap A"));
        assertFalse(trapTypeExists("Row Failure Trap B"));
        assertTrue(trapTypeExists("Row Failure Trap C"));
        assertOneRefusedRow(trapTypeHandler.getLastSummary());
    }

    private boolean speciesExists(String genusOrSpecies) {
        return vectorSpeciesService.getBySampleTypeId(SAMPLE_TYPE_ID).stream()
                .anyMatch(s -> genusOrSpecies.equals(s.getGenus()) || genusOrSpecies.equals(s.getSpecies()));
    }

    private boolean trapTypeExists(String name) {
        return vectorTrapTypeService.getAll().stream().anyMatch(t -> name.equals(t.getName()));
    }

    private static void assertOneRefusedRow(CsvLoadSummary summary) {
        assertEquals(summary.toLine(), 2, summary.getCreated() + summary.getUpdated());
        assertEquals(summary.toLine(), 1, summary.getSkipped());
        CsvLoadSummary.RowOutcome refused = summary.getRows().stream()
                .filter(row -> row.outcome() == CsvLoadSummary.Outcome.SKIPPED).findFirst().orElseThrow();
        assertEquals(3, refused.lineNumber());
        assertTrue(refused.reason(), refused.reason().contains("too long"));
    }

    private static ByteArrayInputStream csv(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
