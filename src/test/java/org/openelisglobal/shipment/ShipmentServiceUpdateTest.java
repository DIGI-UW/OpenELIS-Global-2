package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.sql.Timestamp;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.shipment.service.ShipmentService;
import org.openelisglobal.shipment.valueholder.Shipment;
import org.openelisglobal.shipment.valueholder.ShipmentStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Saving a shipment read earlier, and moving one to a new status, both reach
 * the row. The version column is the last-updated time, so neither save may set
 * it by hand before the update.
 */
public class ShipmentServiceUpdateTest extends BaseWebContextSensitiveTest {

    private static final int SHIPMENT = 9960;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ShipmentService shipmentService;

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
        jdbc.update("DELETE FROM clinlims.shipment WHERE id = ?", SHIPMENT);
        jdbc.update("DELETE FROM clinlims.shipping_box WHERE id = ?", SHIPMENT);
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
}
