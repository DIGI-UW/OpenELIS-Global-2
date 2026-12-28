package org.openelisglobal.containertype.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.ConfigurationLoadedEvent;
import org.openelisglobal.containertype.dao.ContainerTypeDAO;
import org.openelisglobal.containertype.form.ContainerTypeForm;
import org.openelisglobal.containertype.form.ContainerTypeView;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1611 P1: the container types an install is seeded with, adding and
 * editing one, and deactivating one that samples still use.
 */
@Transactional
public class ContainerTypeServiceIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ContainerTypeService containerTypeService;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private ContainerTypeDAO containerTypeDAO;
    @Autowired
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    private TypeOfSample sampleType;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        sampleType = fixtures.getOrCreateActiveSampleType();
    }

    @Test
    public void anInstallIsSeededWithTheClinicalContainersAndTheirCapColours() {
        List<ContainerTypeView> clinical = containerTypeService.list(null, "CLINICAL", null, true);

        assertTrue("Appendix A seeds 35 clinical container types", clinical.size() >= 35);
        ContainerTypeView edta = only(containerTypeService.list("K2EDTA tube 4 mL", null, null, true));
        assertEquals("K2EDTA", edta.additive());
        assertEquals("#B57EDC", edta.capColourHex());
        assertEquals("Lavender", edta.capColourName());
        assertEquals(0, new BigDecimal("4").compareTo(edta.nominalVolume()));
        assertEquals(List.of("CLINICAL"), edta.domains());
    }

    @Test
    public void aContainerTypeIsAddedWithItsDomainsAndTheSampleTypesItYields() {
        ContainerTypeView added = containerTypeService.save(null,
                form("qa-vial", "QA vial", List.of("environmental", "vector"), "#1e88e5"), "1");

        assertEquals("QA-VIAL", added.code());
        assertEquals("#1E88E5", added.capColourHex());
        assertEquals(List.of("ENVIRONMENTAL", "VECTOR"), added.domains());
        assertEquals(List.of(sampleType.getId()), added.sampleTypes().stream().map(pair -> pair.getId()).toList());
        assertEquals(1, containerTypeService.list("qa vial", "VECTOR", null, false).size());
        assertTrue(containerTypeService.list("qa vial", "CLINICAL", null, false).isEmpty());

        assertEquals("the column records who added it", Integer.valueOf(1),
                containerTypeDAO.get(added.id()).orElseThrow().getChangedBy());

        ContainerTypeView edited = containerTypeService.save(added.id(),
                form("QA-VIAL", "QA vial 10 mL", List.of("ENVIRONMENTAL"), null), "1");
        assertEquals("QA vial 10 mL", edited.name());
        assertEquals(List.of("ENVIRONMENTAL"), edited.domains());
    }

    @Test
    public void aContainerTypeTheFormCannotDescribeIsRefusedWithTheField() {
        containerTypeService.save(null, form("QA-ONE", "QA one", List.of("CLINICAL"), null), "1");

        assertRefused("name", "nameRequired", form("QA-TWO", " ", List.of("CLINICAL"), null));
        assertRefused("code", "codeTaken", form("qa-one", "QA two", List.of("CLINICAL"), null));
        assertRefused("code", "codeInvalid", form("has space", "QA two", List.of("CLINICAL"), null));
        assertRefused("domains", "domainRequired", form("QA-TWO", "QA two", List.of(), null));
        assertRefused("domains", "domainInvalid", form("QA-TWO", "QA two", List.of("HUMAN"), null));
        assertRefused("capColourHex", "colourInvalid", form("QA-TWO", "QA two", List.of("CLINICAL"), "red"));
    }

    @Test
    public void aDeactivatedContainerTypeIsKeptAndNamesTheSamplesStillUsingIt() {
        ContainerTypeView added = containerTypeService.save(null,
                form("QA-USED", "QA used tube", List.of("CLINICAL"), null), "1");
        SampleItem item = fixtures.createSampleWithSampleItem("CTU");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET container = ? WHERE id = ?::numeric", "QA used tube",
                item.getId());

        assertEquals(1, containerTypeService.usage(added.id()).orElseThrow().samples());
        ContainerTypeView deactivated = containerTypeService.setActive(added.id(), false, "1").orElseThrow();

        assertFalse(deactivated.active());
        assertTrue(containerTypeService.list("QA used", null, null, false).isEmpty());
        assertEquals(1, containerTypeService.list("QA used", null, null, true).size());
        assertTrue(containerTypeService.setActive(added.id(), true, "1").orElseThrow().active());
    }

    /**
     * OGC-1797: order entry records a sample's container by its id, so the list and
     * the deactivation warning count those samples; an older sample that names the
     * container only in words still counts, and one recorded against another
     * container counts there, whatever its words say.
     */
    @Test
    public void theSamplesTakenInAContainerAreCountedByTheContainerTheyRecord() {
        ContainerTypeView tube = containerTypeService.save(null,
                form("QA-BYID", "QA counted tube", List.of("CLINICAL"), null), "1");
        ContainerTypeView other = containerTypeService.save(null,
                form("QA-OTHER", "QA other tube", List.of("CLINICAL"), null), "1");
        SampleItem byId = fixtures.createSampleWithSampleItem("CTI");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET container_type_id = ? WHERE id = ?::numeric", tube.id(),
                byId.getId());
        SampleItem byName = fixtures.createSampleWithSampleItem("CTN");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET container = ? WHERE id = ?::numeric", "QA counted tube",
                byName.getId());
        SampleItem elsewhere = fixtures.createSampleWithSampleItem("CTE");
        jdbcTemplate.update(
                "UPDATE clinlims.sample_item SET container_type_id = ?, container = ? WHERE id = ?::numeric",
                other.id(), "QA counted tube", elsewhere.getId());

        assertEquals(2, containerTypeService.usage(tube.id()).orElseThrow().samples());
        assertEquals(2, only(containerTypeService.list("QA counted", null, null, true)).samplesUsing());
        assertEquals(1, containerTypeService.usage(other.id()).orElseThrow().samples());
        assertEquals(1, only(containerTypeService.list("QA other", null, null, true)).samplesUsing());
    }

    /**
     * OGC-1797: the environmental order form and the culture set record a sample's
     * container in the words of its Sample Container entry, so a container imported
     * from that entry keeps those samples when it is renamed here.
     */
    @Test
    public void anEnvironmentalContainerKeepsItsSamplesWhenItIsRenamed() {
        ContainerTypeView jerryCan = importedEnvironmentalContainer(96121, "QA jerry can 5 L");
        SampleItem item = fixtures.createSampleWithSampleItem("CTV");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET container = ? WHERE id = ?::numeric", "QA jerry can 5 L",
                item.getId());
        assertEquals(1, containerTypeService.usage(jerryCan.id()).orElseThrow().samples());

        ContainerTypeView renamed = containerTypeService.save(jerryCan.id(),
                form(jerryCan.code(), "QA field jerry can", List.of("ENVIRONMENTAL"), null), "1");

        assertEquals("QA field jerry can", renamed.name());
        assertEquals(1, renamed.samplesUsing());
        assertEquals(1, containerTypeService.usage(jerryCan.id()).orElseThrow().samples());
        assertEquals(1, only(containerTypeService.list("QA field jerry can", null, null, true)).samplesUsing());
    }

    /**
     * OGC-1797: an imported environmental container's code links it to its Sample
     * Container entry. Changing it would lose the samples that name the entry, and
     * the next configuration load would import the entry again as a second
     * container, so the code is kept; another container's code can still change.
     */
    @Test
    public void anImportedEnvironmentalContainerKeepsItsCode() {
        ContainerTypeView bottle = importedEnvironmentalContainer(96122, "QA amber bottle");
        assertTrue("the page shows the code read-only", bottle.codeLocked());

        ContainerTypeRefusedException refused = assertThrows(ContainerTypeRefusedException.class,
                () -> containerTypeService.save(bottle.id(),
                        form("QA-AMBER", "QA amber bottle", List.of("ENVIRONMENTAL"), null), "1"));
        assertEquals("code", refused.getField());
        assertEquals("codeLocked", refused.getCode());
        assertEquals("ENV-96122", containerTypeDAO.get(bottle.id()).orElseThrow().getCode());
        assertEquals("a second load adds nothing", 0, containerTypeService.importEnvironmentalContainers());

        ContainerTypeView own = containerTypeService.save(null,
                form("ENV-QA", "QA own bottle", List.of("ENVIRONMENTAL"), null), "1");
        assertEquals("QA-OWN", containerTypeService
                .save(own.id(), form("QA-OWN", "QA own bottle", List.of("ENVIRONMENTAL"), null), "1").code());
    }

    /**
     * OGC-1797: only the code the import gives an entry of the Sample Container
     * list links a container to that entry. A code typed in the same shape links
     * nothing: the container keeps its own domains through an import, does not
     * count the samples that name an entry of another list, and its code can
     * change.
     */
    @Test
    public void aCodeTypedLikeAnImportedOneLinksNothing() {
        jdbcTemplate.update("INSERT INTO clinlims.dictionary_category (id, name, description, lastupdated)"
                + " VALUES (9613, 'QA other list', 'QA other list', now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.dictionary (id, dictionary_category_id, dict_entry, is_active, lastupdated)"
                        + " VALUES (96131, 9613, 'QA other words', 'Y', now())");
        ContainerTypeView typed = containerTypeService.save(null,
                form("ENV-96131", "QA typed tube", List.of("CLINICAL"), null), "1");
        SampleItem item = fixtures.createSampleWithSampleItem("CTW");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET container = ? WHERE id = ?::numeric", "QA other words",
                item.getId());

        containerTypeService.importEnvironmentalContainers();

        assertEquals(List.of("CLINICAL"),
                jdbcTemplate.queryForList(
                        "SELECT domain FROM clinlims.container_type_domain WHERE container_type_id = ?", String.class,
                        typed.id()));
        assertEquals(0, containerTypeService.get(typed.id()).orElseThrow().samplesUsing());
        assertFalse(containerTypeService.get(typed.id()).orElseThrow().codeLocked());
        assertEquals("QA-TYPED", containerTypeService
                .save(typed.id(), form("QA-TYPED", "QA typed tube", List.of("CLINICAL"), null), "1").code());
    }

    private ContainerTypeView importedEnvironmentalContainer(int dictionaryId, String entry) {
        jdbcTemplate.update("INSERT INTO clinlims.dictionary_category (id, name, description, lastupdated)"
                + " VALUES (9612, 'Sample Container', 'Sample Container', now()) ON CONFLICT (id) DO NOTHING");
        jdbcTemplate.update(
                "INSERT INTO clinlims.dictionary (id, dictionary_category_id, dict_entry, is_active, lastupdated)"
                        + " VALUES (?, 9612, ?, 'Y', now())",
                dictionaryId, entry);
        containerTypeService.importEnvironmentalContainers();
        ContainerTypeView imported = only(containerTypeService.list(entry, "ENVIRONMENTAL", null, true));
        assertEquals("ENV-" + dictionaryId, imported.code());
        return imported;
    }

    private ContainerTypeForm form(String code, String name, List<String> domains, String hex) {
        return new ContainerTypeForm(code, name, "Other", "None", "Plastic", new BigDecimal("10"), "mL", hex, null,
                null, domains, List.of(sampleType.getId()));
    }

    private void assertRefused(String field, String code, ContainerTypeForm form) {
        ContainerTypeRefusedException refused = assertThrows(ContainerTypeRefusedException.class,
                () -> containerTypeService.save(null, form, "1"));
        assertEquals(field, refused.getField());
        assertEquals(code, refused.getCode());
    }

    private static ContainerTypeView only(List<ContainerTypeView> views) {
        assertEquals(1, views.size());
        return views.get(0);
    }

    @Test
    public void aValueLongerThanItsColumnIsRefusedOnItsField() {
        assertRefused("name", "tooLong", form("LONG-NAME", "N".repeat(121), List.of("CLINICAL"), null));
        ContainerTypeForm longColour = new ContainerTypeForm("LONG-COLOUR", "Long colour", null, null, null, null, null,
                null, "C".repeat(41), null, List.of("CLINICAL"), null);
        assertRefused("capColourName", "tooLong", longColour);
        ContainerTypeForm hugeVolume = new ContainerTypeForm("HUGE", "Huge", null, null, null,
                new BigDecimal("100000000"), "mL", null, null, null, List.of("CLINICAL"), null);
        assertRefused("nominalVolume", "volumeTooLarge", hugeVolume);
    }

    @Test
    public void theEnvironmentalContainerDictionaryIsImportedAfterConfigurationLoads() {
        jdbcTemplate.update("INSERT INTO clinlims.dictionary_category (id, name, description, lastupdated)"
                + " VALUES (9611, 'Sample Container', 'Sample Container', now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.dictionary (id, dictionary_category_id, dict_entry, is_active, lastupdated)"
                        + " VALUES (96111, 9611, 'Amber glass bottle 1 L', 'Y', now())");

        eventPublisher.publishEvent(new ConfigurationLoadedEvent("startup"));

        ContainerTypeView amber = only(
                containerTypeService.list("Amber glass bottle 1 L", "ENVIRONMENTAL", null, true));
        assertEquals("ENV-96111", amber.code());
        assertEquals("a second load adds nothing", 0, containerTypeService.importEnvironmentalContainers());
    }
}
