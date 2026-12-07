package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import java.sql.Timestamp;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.shipment.service.ShipmentService;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.Shipment;
import org.openelisglobal.shipment.valueholder.ShipmentStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Saving a shipment read earlier, and moving one to a new status, both reach
 * the row. The version column is the last-updated time, so neither save may set
 * it by hand before the update. The NOT NULL sys_user_id audit column is filled
 * from the request's user id on create and kept from the row on an update that
 * carries none.
 */
public class ShipmentServiceUpdateTest extends BaseWebContextSensitiveTest {

    private static final int SHIPMENT = 9960;
    private static final int NEW_SHIPMENT_BOX = 9961;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ShipmentService shipmentService;

    @Autowired
    private ShippingBoxService shippingBoxService;

    private JdbcTemplate jdbc;

    @Before
    public void seed() {
        jdbc = new JdbcTemplate(dataSource);
        cleanRows();
        jdbc.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                + " VALUES ('9960', 'Shipment Update Lab', 'N', 'Y', now()) ON CONFLICT (id) DO NOTHING");
        jdbc.update(
                "INSERT INTO clinlims.shipping_box (id, box_id, fhir_uuid, destination_facility_id, state,"
                        + " created_date, archived, sys_user_id, lastupdated)"
                        + " VALUES (?, 'BOX-' || ?, gen_random_uuid(), 9960, 'IN_TRANSIT', now(), false, 1, now())",
                SHIPMENT, SHIPMENT);
        jdbc.update(
                "INSERT INTO clinlims.shipping_box (id, box_id, fhir_uuid, destination_facility_id, state,"
                        + " created_date, archived, sys_user_id, lastupdated)"
                        + " VALUES (?, 'BOX-' || ?, gen_random_uuid(), 9960, 'DRAFT', now(), false, 1, now())",
                NEW_SHIPMENT_BOX, NEW_SHIPMENT_BOX);
        jdbc.update(
                "INSERT INTO clinlims.shipment (id, shipping_box_id, courier, tracking_number, status,"
                        + " sys_user_id, lastupdated)"
                        + " VALUES (?, ?, 'DHL', 'TRK-' || ?, 'PENDING', 1, now() - interval '1 hour')",
                SHIPMENT, SHIPMENT, SHIPMENT);
    }

    @After
    public void cleanRows() {
        if (jdbc == null) {
            return;
        }
        jdbc.update("DELETE FROM clinlims.shipment WHERE id = ? OR shipping_box_id = ?", SHIPMENT, NEW_SHIPMENT_BOX);
        jdbc.update("DELETE FROM clinlims.shipping_box WHERE id IN (?, ?)", SHIPMENT, NEW_SHIPMENT_BOX);
        jdbc.update("DELETE FROM clinlims.organization WHERE id = '9960'");
    }

    @Test
    public void updateShipment_savesAShipmentEditedAfterItWasRead() {
        Shipment shipment = shipmentService.getShipmentById(SHIPMENT);
        shipment.setCourier("FedEx");

        shipmentService.updateShipment(shipment);

        assertEquals("FedEx",
                jdbc.queryForObject("SELECT courier FROM clinlims.shipment WHERE id = ?", String.class, SHIPMENT));
    }

    @Test
    public void updateShipmentStatus_recordsEachStatusAndItsDate() {
        shipmentService.updateShipmentStatus(SHIPMENT, ShipmentStatus.IN_TRANSIT);

        assertEquals("IN_TRANSIT",
                jdbc.queryForObject("SELECT status FROM clinlims.shipment WHERE id = ?", String.class, SHIPMENT));
        assertNotNull(jdbc.queryForObject("SELECT shipped_date FROM clinlims.shipment WHERE id = ?", Timestamp.class,
                SHIPMENT));

        shipmentService.updateShipmentStatus(SHIPMENT, ShipmentStatus.DELIVERED);

        assertEquals("DELIVERED",
                jdbc.queryForObject("SELECT status FROM clinlims.shipment WHERE id = ?", String.class, SHIPMENT));
        assertNotNull(jdbc.queryForObject("SELECT actual_delivery_date FROM clinlims.shipment WHERE id = ?",
                Timestamp.class, SHIPMENT));
    }

    @Test
    public void createShipment_recordsTheRequestUserAsTheActor() {
        Shipment shipment = new Shipment();
        shipment.setShippingBox(shippingBoxService.getBoxById(NEW_SHIPMENT_BOX));
        shipment.setCourier("UPS");
        shipment.setSysUserId("1");

        Shipment created = shipmentService.createShipment(shipment);

        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT sys_user_id FROM clinlims.shipment WHERE id = ?",
                Integer.class, created.getId()));
    }

    @Test
    public void updateShipment_withoutAnActor_keepsTheStoredActor() {
        Shipment shipment = shipmentService.getShipmentById(SHIPMENT);
        shipment.setSystemUserId(null);
        shipment.setCourier("FedEx");

        shipmentService.updateShipment(shipment);

        assertEquals("FedEx",
                jdbc.queryForObject("SELECT courier FROM clinlims.shipment WHERE id = ?", String.class, SHIPMENT));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT sys_user_id FROM clinlims.shipment WHERE id = ?", Integer.class, SHIPMENT));
    }

    @Test
    public void updateShipment_ofAMissingShipment_isRefusedAndWritesNothing() {
        Shipment shipment = new Shipment();
        shipment.setId(99960);
        shipment.setShippingBox(shippingBoxService.getBoxById(NEW_SHIPMENT_BOX));
        shipment.setCourier("DHL");

        try {
            shipmentService.updateShipment(shipment);
            fail("an update of a missing shipment must be refused");
        } catch (LIMSRuntimeException e) {
            assertEquals("Shipment not found with ID: 99960", e.getMessage());
        }
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.shipment WHERE id = 99960 OR shipping_box_id = ?",
                        Integer.class, NEW_SHIPMENT_BOX));
    }
}
