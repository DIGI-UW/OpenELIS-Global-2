package org.openelisglobal.shipment.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.SupplyDelivery;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.fhir.ShipmentImportReport.Failure;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.springframework.beans.factory.annotation.Autowired;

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

    @Before
    public void aReceivingLab() {
        jdbcTemplate
                .update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                        + " VALUES (nextval('clinlims.organization_seq'), ?, 'N', 'Y', now())", RECEIVING_LAB);
    }

    @After
    public void removeTheBoxesAndTheLab() {
        jdbcTemplate.update("DELETE FROM clinlims.shipping_box WHERE box_id LIKE 'BOX-1370-%'");
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE name = ?", RECEIVING_LAB);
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

    private static Organization named(String name) {
        Organization organization = new Organization();
        organization.setOrganizationName(name);
        return organization;
    }
}
