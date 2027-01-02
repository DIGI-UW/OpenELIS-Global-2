package org.openelisglobal.barcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.Test;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;

/**
 * OGC-1200 FR-I3: a lab duplicate's aliquot, numbered {@code {labNo}-{n}.{m}},
 * prints its own specimen label, {@code labNo.n.m}, and printing
 * {@code labNo.n} prints the item it was taken from alone.
 */
public class SpecimenAddressTest {

    private static final Predicate<String> SAMPLES = Set.of("DEV0126000001", "ACC-1")::contains;

    private static SampleItem item(String externalId, String sortOrder, SampleItem parent) {
        SampleItem item = new SampleItem();
        item.setExternalId(externalId);
        item.setSortOrder(sortOrder);
        item.setParentSampleItem(parent);
        return item;
    }

    private static final SampleItem TUBE_1 = item("DEV0126000001-1", "1", null);
    private static final SampleItem TUBE_2 = item("DEV0126000001-2", "2", null);
    private static final SampleItem ALIQUOT_1_1 = item("DEV0126000001-1.1", "1", TUBE_1);
    private static final SampleItem ALIQUOT_1_2 = item("DEV0126000001-1.2", "1", TUBE_1);

    @Test
    public void aLabNumberAloneOrWithASortOrderSplitsAtItsLastDot() {
        assertEquals(Optional.of(new SpecimenAddress.Parts("DEV0126000001", null)),
                SpecimenAddress.split("DEV0126000001", SAMPLES));
        assertEquals(Optional.of(new SpecimenAddress.Parts("DEV0126000001", "2")),
                SpecimenAddress.split("DEV0126000001.2", SAMPLES));
        assertEquals("an accession with a dash keeps it", Optional.of(new SpecimenAddress.Parts("ACC-1", "1")),
                SpecimenAddress.split("ACC-1.1", SAMPLES));
    }

    @Test
    public void anAliquotsAddressSplitsAtTheDotThatEndsTheAccession() {
        SpecimenAddress.Parts parts = SpecimenAddress.split("DEV0126000001.1.2", SAMPLES).orElseThrow();

        assertEquals(new SpecimenAddress.Parts("DEV0126000001", "1.2"), parts);
        assertTrue(parts.namesAnAliquot());
        assertEquals(Optional.of(new SpecimenAddress.Parts("ACC-1", "1.1")),
                SpecimenAddress.split("ACC-1.1.1", SAMPLES));
    }

    @Test
    public void anAddressOfNoSampleIsEmpty() {
        assertEquals(Optional.empty(), SpecimenAddress.split("NOPE.1.1", SAMPLES));
        assertEquals(Optional.empty(), SpecimenAddress.split("NOPE", SAMPLES));
        assertEquals(Optional.empty(), SpecimenAddress.split(" ", SAMPLES));
        assertEquals(Optional.empty(), SpecimenAddress.split(null, SAMPLES));
    }

    @Test
    public void aSortOrderNamesTheItemAndNotTheAliquotsSharingIt() {
        SpecimenAddress.Parts first = new SpecimenAddress.Parts("DEV0126000001", "1");

        assertTrue(SpecimenAddress.addresses(TUBE_1, first));
        assertFalse(SpecimenAddress.addresses(ALIQUOT_1_1, first));
        assertFalse(SpecimenAddress.addresses(TUBE_2, first));
    }

    @Test
    public void anAliquotsPathNamesThatAliquotAlone() {
        SpecimenAddress.Parts second = new SpecimenAddress.Parts("DEV0126000001", "1.2");

        assertTrue(SpecimenAddress.addresses(ALIQUOT_1_2, second));
        assertFalse(SpecimenAddress.addresses(ALIQUOT_1_1, second));
        assertFalse(SpecimenAddress.addresses(TUBE_1, second));
    }

    @Test
    public void noPathNamesEveryItem() {
        SpecimenAddress.Parts all = new SpecimenAddress.Parts("DEV0126000001", null);

        assertTrue(SpecimenAddress.addresses(TUBE_1, all));
        assertTrue(SpecimenAddress.addresses(ALIQUOT_1_1, all));
    }

    @Test
    public void anAliquotPrintsItsOwnCodeAndAnItemItsSortOrder() {
        assertEquals("DEV0126000001.1", SpecimenAddress.codeOf(TUBE_1, "DEV0126000001"));
        assertEquals("DEV0126000001.1.2", SpecimenAddress.codeOf(ALIQUOT_1_2, "DEV0126000001"));
        assertEquals("an aliquot numbered some other way falls back to its sort order", "DEV0126000001.1",
                SpecimenAddress.codeOf(item("OLD-7", "1", TUBE_1), "DEV0126000001"));
    }

    @Test
    public void everyCodePrintedAddressesTheItemItWasPrintedFor() {
        for (SampleItem each : new SampleItem[] { TUBE_1, TUBE_2, ALIQUOT_1_1, ALIQUOT_1_2 }) {
            String code = SpecimenAddress.codeOf(each, "DEV0126000001");
            SpecimenAddress.Parts parts = SpecimenAddress.split(code, SAMPLES).orElseThrow();
            for (SampleItem other : new SampleItem[] { TUBE_1, TUBE_2, ALIQUOT_1_1, ALIQUOT_1_2 }) {
                assertEquals(code + " prints " + other.getExternalId(), each == other,
                        SpecimenAddress.addresses(other, parts));
            }
        }
    }

    /**
     * The sample lookup ignores whatever follows a dot, as the real service does:
     * only the exact accession number counts, so an aliquot's address splits at its
     * first dot.
     */
    @Test
    public void accessionOfAcceptsOnlyTheExactAccessionThoughTheLookupIgnoresTheSuffix() {
        Sample sample = new Sample();
        sample.setAccessionNumber("DEV0126000001");
        SampleService sampleService = org.mockito.Mockito.mock(SampleService.class);
        org.mockito.Mockito.when(sampleService.getSampleByAccessionNumber(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(
                        invocation -> ((String) invocation.getArgument(0)).startsWith("DEV0126000001") ? sample : null);

        assertTrue(SpecimenAddress.accessionOf(sampleService).test("DEV0126000001"));
        assertFalse(SpecimenAddress.accessionOf(sampleService).test("DEV0126000001.1"));
        assertEquals(Optional.of(new SpecimenAddress.Parts("DEV0126000001", "1.1")),
                SpecimenAddress.split("DEV0126000001.1.1", SpecimenAddress.accessionOf(sampleService)));
    }

    /**
     * A microbiology isolate has a parent item but its own sort order and number:
     * its sort order addresses it, and it is no aliquot.
     */
    @Test
    public void anIsolateWithAParentIsAddressedByItsOwnSortOrder() {
        SampleItem isolate = item("DEV0126000001-3", "3", TUBE_1);

        assertFalse(SpecimenAddress.isAliquot(isolate));
        assertTrue(SpecimenAddress.isAliquot(ALIQUOT_1_1));
        assertTrue(SpecimenAddress.addresses(isolate, new SpecimenAddress.Parts("DEV0126000001", "3")));
        assertFalse(SpecimenAddress.addresses(ALIQUOT_1_1, new SpecimenAddress.Parts("DEV0126000001", "1")));
        assertEquals("DEV0126000001.3", SpecimenAddress.codeOf(isolate, "DEV0126000001"));
    }
}
