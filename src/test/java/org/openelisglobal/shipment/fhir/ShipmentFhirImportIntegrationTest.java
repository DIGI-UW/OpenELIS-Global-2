package org.openelisglobal.shipment.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.SupplyDelivery;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.fhir.ShipmentImportReport.Failure;
import org.openelisglobal.shipment.service.ShipmentReceptionService;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

public class ShipmentFhirImportIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String RECEIVING_LAB = "OGC-1370 receiving lab";

    @Autowired
    private ShipmentFhirImportService imports;
    @Autowired
    private ShippingBoxDAO boxes;
    @Autowired
    private ShippingBoxService boxService;
    @Autowired
    private OrganizationService organizations;
    @Autowired
    private ShipmentReceptionService reception;
    @Autowired
    private FhirContext fhirContext;
    @Autowired
    private FhirConfig fhirConfig;

    @Before
    public void aReceivingLab() {
        ensureSiteInformation("siteOrganizationFhirUuid", "");
        jdbcTemplate
                .update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                        + " VALUES (nextval('clinlims.organization_seq'), ?, 'N', 'Y', now())", RECEIVING_LAB);
    }

    @After
    public void removeTheBoxesAndTheLab() {
        jdbcTemplate.update("DELETE FROM clinlims.shipping_box WHERE box_id LIKE 'BOX-1370-%'");
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE name = ?", RECEIVING_LAB);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = '' WHERE name = 'siteOrganizationFhirUuid'");
    }

    private SupplyDelivery delivery(String fhirId, String boxId) {
        SupplyDelivery delivery = new SupplyDelivery();
        delivery.setId(fhirId);
        if (boxId != null) {
            delivery.addIdentifier().setSystem("http://openelis.org/shipment/box-id").setValue(boxId);
        }
        delivery.setOccurrence(new DateTimeType(new Date()));
        delivery.setDestination(new Reference().setDisplay(RECEIVING_LAB));
        return delivery;
    }

    @Test
    public void aDeliveryThatDoesNotFitIsReportedAndTheOthersStillImport() {
        SupplyDelivery tooWarm = delivery(UUID.randomUUID().toString(), "BOX-1370-BAD");
        tooWarm.addExtension(new Extension("http://openelis.org/fhir/extension/shipment-temperature",
                new StringType("x".repeat(300))));

        ShipmentImportReport report = imports
                .importDeliveries(List.of(tooWarm, delivery(UUID.randomUUID().toString(), "BOX-1370-GOOD")));

        assertEquals(1, report.imported());
        assertEquals(List.of(new Failure("BOX-1370-BAD", "shipment.import.error.temperatureTooLong",
                Map.of("boxId", "BOX-1370-BAD", "max", "50"))), report.failures());
        assertNull(boxes.findByBoxId("BOX-1370-BAD"));
        assertEquals("BOX-1370-GOOD", boxes.findByBoxId("BOX-1370-GOOD").getBoxId());
    }

    @Test
    public void aBoxIdThisLabAlreadyUsesIsReportedAsAConflict() {
        ShippingBox ours = new ShippingBox();
        ours.setBoxId("BOX-1370-DUP");
        ours.setDestinationFacility(organizations.getOrganizationByName(named(RECEIVING_LAB), true));
        ours.setSystemUserId(1);
        boxService.createBox(ours);

        ShipmentImportReport report = imports
                .importDeliveries(List.of(delivery(UUID.randomUUID().toString(), "BOX-1370-DUP")));

        assertEquals(0, report.imported());
        assertEquals(List
                .of(new Failure("BOX-1370-DUP", "shipment.import.error.boxIdTaken", Map.of("boxId", "BOX-1370-DUP"))),
                report.failures());
        assertFalse(boxes.findByBoxId("BOX-1370-DUP").getInbound());
    }

    @Test
    public void aDeliveryWithANonUuidIdKeepsItAndIsImportedOnce() {
        SupplyDelivery nonUuid = delivery("qa-ext-nonuuid-10", "BOX-1370-NONUUID");

        assertEquals(1, imports.importDeliveries(List.of(nonUuid)).imported());
        ShipmentImportReport again = imports.importDeliveries(List.of(nonUuid));

        assertEquals("qa-ext-nonuuid-10", boxes.findByBoxId("BOX-1370-NONUUID").getFhirResourceId());
        assertEquals(0, again.imported());
        assertEquals(List.of(), again.failures());
    }

    @Test
    public void aDeliveryWithoutABoxIdIsReported() {
        ShipmentImportReport report = imports.importDeliveries(List.of(delivery("sd-without-box-id", null)));

        assertEquals(
                List.of(new Failure(null, "shipment.import.error.noBoxId", Map.of("deliveryId", "sd-without-box-id"))),
                report.failures());
    }

    @Test
    public void anImportSaysWhenNoSiteOrganizationIsSet() {
        assertTrue(imports.importShipments().siteOrganizationMissing());
    }

    @Test
    public void anImportDoesNotWarnOnceTheSiteOrganizationIsSet() {
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = 'siteOrganizationFhirUuid'",
                UUID.randomUUID().toString());
        try {
            assertFalse(imports.importShipments().siteOrganizationMissing());
        } finally {
            jdbcTemplate
                    .update("UPDATE clinlims.site_information SET value = '' WHERE name = 'siteOrganizationFhirUuid'");
        }
    }

    @Test
    public void aBoxAddressedToAnotherLabIsSkippedEvenWhenItsBoxIdIsTakenHere() {
        thisSiteIs(UUID.randomUUID().toString());
        ShippingBox ours = new ShippingBox();
        ours.setBoxId("BOX-1370-ELSEWHERE");
        ours.setDestinationFacility(organizations.getOrganizationByName(named(RECEIVING_LAB), true));
        ours.setSystemUserId(1);
        boxService.createBox(ours);
        SupplyDelivery forAnotherLab = delivery(UUID.randomUUID().toString(), "BOX-1370-ELSEWHERE");
        forAnotherLab.addExtension(new Extension("http://openelis.org/fhir/extension/shipment-destination-org",
                new StringType(UUID.randomUUID().toString())));

        ShipmentImportReport report = imports.importDeliveries(List.of(forAnotherLab));

        assertEquals(0, report.imported());
        assertEquals(List.of(), report.failures());
    }

    @Test
    public void aStaleDeliveryIsSkippedEvenWhenAValueDoesNotFit() {
        SupplyDelivery stale = delivery(UUID.randomUUID().toString(), "BOX-1370-STALE");
        stale.setOccurrence(new DateTimeType(Date.from(Instant.now().minus(400, ChronoUnit.DAYS))));
        stale.addExtension(new Extension("http://openelis.org/fhir/extension/shipment-temperature",
                new StringType("x".repeat(300))));

        ShipmentImportReport report = imports.importDeliveries(List.of(stale));

        assertEquals(0, report.imported());
        assertEquals(List.of(), report.failures());
    }

    @Test
    public void withNoSiteOrganizationABoxAddressedElsewhereIsStillSkippedByTheRemoteSourceIdentifier() {
        Object identifiers = ReflectionTestUtils.getField(fhirConfig, "remoteStoreIdentifier");
        ReflectionTestUtils.setField(fhirConfig, "remoteStoreIdentifier", List.of("Organization/" + UUID.randomUUID()));
        try {
            SupplyDelivery forAnotherLab = delivery(UUID.randomUUID().toString(), "BOX-1370-FALLBACK");
            forAnotherLab.addExtension(new Extension("http://openelis.org/fhir/extension/shipment-destination-org",
                    new StringType(UUID.randomUUID().toString())));

            assertEquals(0, imports.importDeliveries(List.of(forAnotherLab)).imported());
        } finally {
            ReflectionTestUtils.setField(fhirConfig, "remoteStoreIdentifier", identifiers);
        }
    }

    @Test
    public void twoServersUsingTheSameIdForDifferentBoxesBothImport() {
        SupplyDelivery fromA = searchResult("http://lab-a.example/fhir", "7", "BOX-1370-FROM-A");
        SupplyDelivery fromB = searchResult("http://lab-b.example/fhir", "7", "BOX-1370-FROM-B");

        ShipmentImportReport report = imports.importDeliveries(List.of(fromA, fromB));

        assertEquals(List.of(), report.failures());
        assertEquals(2, report.imported());
    }

    @Test
    public void aDeliveryWithAnAllDigitIdIsStoredHereSoReceptionFindsItsSpecimens() {
        SupplyDelivery numeric = searchResult("http://lab-a.example/fhir", "424242", "BOX-1370-NUMERIC");
        numeric.addExtension(new Extension("http://openelis.org/fhir/extension/shipment-specimen",
                new Reference("Specimen/" + UUID.randomUUID()).setDisplay("Serum")));
        Object importsTarget = AopTestUtils.getTargetObject(imports);
        Object receptionTarget = AopTestUtils.getTargetObject(reception);
        Object realStore = ReflectionTestUtils.getField(importsTarget, "fhirPersistanceService");
        FhirPersistanceService store = new HapiLikeStore();
        ReflectionTestUtils.setField(importsTarget, "fhirPersistanceService", store);
        ReflectionTestUtils.setField(receptionTarget, "fhirPersistanceService", store);
        try {
            assertEquals(1, imports.importDeliveries(List.of(numeric)).imported());
            ShippingBox box = boxes.findByBoxId("BOX-1370-NUMERIC");

            assertEquals(1, reception.reconcileAndGetExpectedSpecimens(box.getId(), 1).size());
        } finally {
            ReflectionTestUtils.setField(importsTarget, "fhirPersistanceService", realStore);
            ReflectionTestUtils.setField(receptionTarget, "fhirPersistanceService", realStore);
        }
    }

    private void thisSiteIs(String organizationUuid) {
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = 'siteOrganizationFhirUuid'",
                organizationUuid);
    }

    private SupplyDelivery searchResult(String serverBase, String id, String boxId) {
        SupplyDelivery sent = delivery(null, boxId);
        Bundle bundle = new Bundle().setType(Bundle.BundleType.SEARCHSET);
        bundle.addEntry().setFullUrl(serverBase + "/SupplyDelivery/" + id).setResource(sent.setId(id));
        String json = fhirContext.newJsonParser().encodeResourceToString(bundle);
        return (SupplyDelivery) fhirContext.newJsonParser().parseResource(Bundle.class, json).getEntryFirstRep()
                .getResource();
    }

    private static class HapiLikeStore extends FhirPersistanceServiceImpl {
        private final Map<String, Resource> stored = new HashMap<>();

        @Override
        public Bundle updateFhirResourcesInFhirStore(Map<String, Resource> resources)
                throws FhirLocalPersistingException {
            for (Resource resource : resources.values()) {
                String id = resource.getIdElement().getIdPart();
                if (id.matches("\\d+")) {
                    throw new FhirLocalPersistingException("HAPI-0960: Can not create resource with ID[" + id
                            + "], clients may only assign IDs which contain at least one non-numeric character");
                }
                stored.put(id, resource);
            }
            return new Bundle();
        }

        @Override
        public Optional<SupplyDelivery> getSupplyDeliveryByUuid(String uuid) {
            return Optional.ofNullable((SupplyDelivery) stored.get(uuid));
        }
    }

    private static Organization named(String name) {
        Organization organization = new Organization();
        organization.setOrganizationName(name);
        return organization;
    }
}
