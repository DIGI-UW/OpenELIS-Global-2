package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.service.MicroCultureConfigurationHandler;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.testreagentlink.valueholder.TestReagentLink;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroCultureMediaConfigurationIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String HEADER = "mediumName,category,units,trackLots,testCode,sampleTypeAbbrev,usageType,"
            + "cultureDuration,cultureDurationUnit,cultureCheckIntervalHours,cultureLoopVolume,cultureAtmosphere,"
            + "cultureTemperature\n";

    @Autowired
    private List<DomainConfigurationHandler> handlers;
    @Autowired
    private MicroCultureConfigurationHandler cultures;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private TestService tests;
    @Autowired
    private TypeOfSampleTestService sampleTypeTests;
    @Autowired
    private InventoryItemService items;
    @Autowired
    private TestReagentLinkService links;
    @Autowired
    private DictionaryService dictionary;
    @PersistenceContext
    private EntityManager entityManager;

    private String testId;
    private String testCode;
    private String sampleTypeId;
    private String sampleTypeAbbrev;
    private String medium;

    @Before
    public void aCultureTestOnItsSpecimen() throws Exception {
        try (InputStream csv = getClass().getResourceAsStream("/configuration/microbiology-cultures/default.csv")) {
            cultures.processConfiguration(csv, "default.csv");
        }
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        testCode = "MC" + suffix;
        var test = fixtures.createCatalogTest();
        test.setLocalCode(testCode);
        test.setSysUserId("1");
        tests.update(test);
        testId = test.getId();

        TypeOfSample specimen = fixtures.createTypeOfSample();
        sampleTypeId = specimen.getId();
        sampleTypeAbbrev = specimen.getLocalAbbreviation();
        TypeOfSampleTest offered = new TypeOfSampleTest();
        offered.setTestId(testId);
        offered.setTypeOfSampleId(sampleTypeId);
        offered.setSysUserId("1");
        sampleTypeTests.insert(offered);

        medium = "Blood agar " + suffix;
    }

    @Test
    public void aRowCreatesTheMediumAndItsCultureDefaultsForTheTest() throws Exception {
        load(bloodAgar());

        reread();
        InventoryItem item = items.getByExactName(medium);
        assertEquals(medium, item.getName());
        assertEquals("Plates", item.getCategory());
        assertEquals("plate", item.getUnits());
        assertEquals("Y", item.getTrackLots());
        assertTrue(item.isMicrobiologyMedium());
        assertEquals("Y", item.getIsActive());

        TestReagentLink link = links.getByTestIdAndReagentId(testId, item.getId());
        assertEquals("PRIMARY", link.getUsageType());
        assertEquals(sampleTypeId, link.getSampleTypeId());
        assertNumber("48", link.getCultureDuration());
        assertEquals("HOURS", link.getCultureDurationUnit());
        assertNumber("8", link.getCultureCheckIntervalHours());
        assertNumber("10", link.getCultureLoopVolume());
        assertEquals(atmosphere("Aerobic"), link.getCultureAtmosphereId());
        assertNumber("35", link.getCultureTemperature());
    }

    @Test
    public void loadingTheSameFileAgainChangesNothing() throws Exception {
        load(bloodAgar());
        reread();
        InventoryItem item = items.getByExactName(medium);
        Timestamp itemVersion = item.getLastupdated();
        TestReagentLink link = links.getByTestIdAndReagentId(testId, item.getId());
        Timestamp linkVersion = link.getLastupdated();

        load(bloodAgar());

        reread();
        assertEquals(1, mediaNamed(medium).size());
        InventoryItem itemAgain = items.getByExactName(medium);
        assertEquals(item.getId(), itemAgain.getId());
        assertEquals(itemVersion, itemAgain.getLastupdated());
        List<TestReagentLink> testLinks = links.getByTestId(testId);
        assertEquals(1, testLinks.size());
        assertEquals(link.getId(), testLinks.get(0).getId());
        assertEquals(linkVersion, testLinks.get(0).getLastupdated());
    }

    @Test
    public void aChangedRowUpdatesTheMediumAndItsLink() throws Exception {
        load(bloodAgar());

        load(row(medium, "Media", "tube", "N", testCode, sampleTypeAbbrev, "SECONDARY", "2", "DAYS", "12", "1",
                "Anaerobic", "37"));

        reread();
        assertEquals(1, mediaNamed(medium).size());
        InventoryItem item = items.getByExactName(medium);
        assertEquals("Media", item.getCategory());
        assertEquals("tube", item.getUnits());
        assertEquals("N", item.getTrackLots());
        assertTrue(item.isMicrobiologyMedium());
        List<TestReagentLink> testLinks = links.getByTestId(testId);
        assertEquals(1, testLinks.size());
        TestReagentLink link = testLinks.get(0);
        assertEquals(item.getId(), link.getReagentId());
        assertEquals("SECONDARY", link.getUsageType());
        assertNumber("2", link.getCultureDuration());
        assertEquals("DAYS", link.getCultureDurationUnit());
        assertNumber("12", link.getCultureCheckIntervalHours());
        assertNumber("1", link.getCultureLoopVolume());
        assertEquals(atmosphere("Anaerobic"), link.getCultureAtmosphereId());
        assertNumber("37", link.getCultureTemperature());
    }

    @Test
    public void trackLotsTakesYOrN() throws Exception {
        String untracked = "MacConkey agar " + testCode;

        load(bloodAgar() + row(untracked, "Plates", "plate", "N", testCode, "", "SECONDARY", "", "", "", "", "", ""));

        reread();
        assertEquals("Y", items.getByExactName(medium).getTrackLots());
        InventoryItem item = items.getByExactName(untracked);
        assertEquals("N", item.getTrackLots());
        assertTrue(item.isMicrobiologyMedium());
        TestReagentLink link = links.getByTestIdAndReagentId(testId, item.getId());
        assertEquals("SECONDARY", link.getUsageType());
        assertNull(link.getSampleTypeId());
        assertNull(link.getCultureDuration());
        assertNull(link.getCultureAtmosphereId());

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> load(row("Chocolate agar " + testCode, "Plates", "plate", "maybe", testCode, "", "PRIMARY", "",
                        "", "", "", "", "")));
        assertEquals("Line 2: trackLots must be Y or N, was 'maybe'", refused.getMessage());
    }

    @Test
    public void aRowNamingAnInactiveMediumIsRefusedBeforeAnythingIsWritten() throws Exception {
        InventoryItem inactive = new InventoryItem();
        inactive.setFhirUuid(UUID.randomUUID());
        inactive.setName(medium);
        inactive.setUnits("plate");
        inactive.setTrackLots("Y");
        inactive.setIsActive("N");
        inactive.setSysUserId("1");
        items.insert(inactive);
        reread();

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(bloodAgar()));

        assertEquals("Line 2: medium " + medium + " is inactive", refused.getMessage());
        reread();
        InventoryItem stored = items.getByExactName(medium);
        assertEquals("N", stored.getIsActive());
        assertFalse(stored.isMicrobiologyMedium());
        assertEquals(0, links.getByTestId(testId).size());
    }

    @Test
    public void aRowNamingAnUnknownTestIsRefusedBeforeAnythingIsWritten() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(
                row(medium, "Plates", "plate", "Y", "NOSUCHTEST", "", "PRIMARY", "48", "HOURS", "", "", "", "")));

        assertEquals("Line 2: unknown test NOSUCHTEST", refused.getMessage());
        assertNull(items.getByExactName(medium));
    }

    @Test
    public void aRowNamingASampleTypeTheTestDoesNotTakeIsRefusedBeforeAnythingIsWritten() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(
                row(medium, "Plates", "plate", "Y", testCode, "NOSUCHTYPE", "PRIMARY", "48", "HOURS", "", "", "", "")));

        assertEquals("Line 2: test " + testCode + " has no sample type NOSUCHTYPE", refused.getMessage());
        assertNull(items.getByExactName(medium));
    }

    @Test
    public void aRowNamingAnUnknownAtmosphereIsRefusedBeforeAnythingIsWritten() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(
                row(medium, "Plates", "plate", "Y", testCode, "", "PRIMARY", "48", "HOURS", "", "", "Underwater", "")));

        assertEquals("Line 2: unknown or inactive culture atmosphere Underwater", refused.getMessage());
        assertNull(items.getByExactName(medium));
    }

    @Test
    public void aRowWithAnUnknownUsageTypeIsRefused() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(
                row(medium, "Plates", "plate", "Y", testCode, "", "TERTIARY", "48", "HOURS", "", "", "", "")));

        assertEquals("Line 2: usageType must be PRIMARY or SECONDARY, was 'TERTIARY'", refused.getMessage());
        assertNull(items.getByExactName(medium));
    }

    @Test
    public void anInvalidCultureDefaultIsRefusedByTheLinkValidation() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> load(
                row(medium, "Plates", "plate", "Y", testCode, "", "PRIMARY", "48", "MONTHS", "", "", "", "")));

        assertEquals("Line 2: MICROBIOLOGY_CULTURE_INVALID_UNIT", refused.getMessage());
        assertEquals(0, links.getByTestId(testId).size());
    }

    private DomainConfigurationHandler handler() {
        return handlers.stream().filter(candidate -> "microbiology-media".equals(candidate.getDomainName())).findFirst()
                .orElseThrow(() -> new AssertionError("no configuration handler for the microbiology-media domain"));
    }

    private void load(String rows) throws Exception {
        handler().processConfiguration(new ByteArrayInputStream((HEADER + rows).getBytes(StandardCharsets.UTF_8)),
                "media.csv");
    }

    private String bloodAgar() {
        return row(medium, "Plates", "plate", "Y", testCode, sampleTypeAbbrev, "PRIMARY", "48", "HOURS", "8", "10",
                "Aerobic", "35");
    }

    private static String row(String... cells) {
        return String.join(",", cells) + "\n";
    }

    private String atmosphere(String name) {
        return dictionary.getDictionaryEntryByNameAndCategoryName(name, "Culture atmosphere").getId();
    }

    private List<InventoryItem> mediaNamed(String name) {
        return items.searchByName(name).stream().filter(item -> name.equals(item.getName())).toList();
    }

    private void reread() {
        entityManager.flush();
        entityManager.clear();
    }

    private static void assertNumber(String expected, BigDecimal actual) {
        assertEquals(expected, actual == null ? null : actual.stripTrailingZeros().toPlainString());
    }
}
