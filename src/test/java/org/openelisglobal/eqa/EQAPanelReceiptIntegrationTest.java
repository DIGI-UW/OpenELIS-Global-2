package org.openelisglobal.eqa;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import org.junit.Test;
import org.openelisglobal.eqa.controller.rest.EQAPanelReceiptRestController;
import org.openelisglobal.eqa.service.EQAPanelReceiptService;
import org.openelisglobal.eqa.valueholder.EQACycleStatus;
import org.openelisglobal.eqa.valueholder.EQAPanelReceipt;
import org.openelisglobal.eqa.valueholder.EQAProgram;
import org.openelisglobal.eqa.valueholder.EQASchemeType;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * OGC-609 [EQA V2.1] — receipt intake side-effects are one transaction :
 * receipt row + shipment delivery + cycle transition, and a double receipt is a
 * read, not a write.
 */
public class EQAPanelReceiptIntegrationTest extends EQASpineTestBase {

    private static final long ENROLLMENT = 9901L;

    @Autowired
    private EQAPanelReceiptService receiptService;

    @Autowired
    private ShippingBoxService shippingBoxService;

    @Override
    protected void cleanEqaTables() {
        // Receipts reference shipments, so the EQA tables go first.
        super.cleanEqaTables();
        jdbc.update("DELETE FROM clinlims.shipment WHERE id BETWEEN 9950 AND 9959");
        jdbc.update("DELETE FROM clinlims.shipping_box WHERE id BETWEEN 9950 AND 9959");
        jdbc.update("DELETE FROM clinlims.organization WHERE id = '9950'");
    }

    private Integer seedShipment(int id) {
        jdbc.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                + " VALUES ('9950', 'Receipt Test Lab', 'N', 'Y', now()) ON CONFLICT (id) DO NOTHING");
        jdbc.update(
                "INSERT INTO clinlims.shipping_box (id, box_id, fhir_uuid, destination_facility_id, state,"
                        + " created_date, archived, sys_user_id, lastupdated)"
                        + " VALUES (?, 'BOX-' || ?, gen_random_uuid(), 9950, 'IN_TRANSIT', now(), false, ?, now())",
                id, id, Integer.parseInt(USER));
        jdbc.update(
                "INSERT INTO clinlims.shipment (id, shipping_box_id, courier, tracking_number, status,"
                        + " shipped_date, sys_user_id, lastupdated)"
                        + " VALUES (?, ?, 'DHL', 'TRK-' || ?, 'IN_TRANSIT', now(), ?, now())",
                id, id, id, Integer.parseInt(USER));
        return id;
    }

    /**
     * An imported consignment: a box with no shipment row, as the FHIR import
     * creates it.
     */
    private Integer seedBox(int id, String state) {
        jdbc.update("INSERT INTO clinlims.organization (id, name, mls_sentinel_lab_flag, is_active, lastupdated)"
                + " VALUES ('9950', 'Receipt Test Lab', 'N', 'Y', now()) ON CONFLICT (id) DO NOTHING");
        jdbc.update(
                "INSERT INTO clinlims.shipping_box (id, box_id, fhir_uuid, destination_facility_id, state,"
                        + " created_date, archived, sys_user_id, lastupdated)"
                        + " VALUES (?, 'BOX-' || ?, gen_random_uuid(), 9950, ?, now(), false, ?, now())",
                id, id, state, Integer.parseInt(USER));
        return id;
    }

    @Test
    public void aCycleWithNoReceiptYet_answersAnEmptyReceipt_andTheReceiptOnceRecorded() throws Exception {
        seedEnrollment(ENROLLMENT, "Not yet received program");
        EQAProgram scheme = insertScheme("Not yet received scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);
        MockMvc rest = MockMvcBuilders
                .standaloneSetup(new EQAPanelReceiptRestController(receiptService, shippingBoxService)).build();

        rest.perform(
                get("/rest/eqa/cycles/" + cycleId + "/receipt").param("labEnrollmentId", String.valueOf(ENROLLMENT)))
                .andExpect(status().isOk()).andExpect(content().string("{}"));

        Long receiptId = insertReceipt(readBack(cycleId), ENROLLMENT);
        rest.perform(
                get("/rest/eqa/cycles/" + cycleId + "/receipt").param("labEnrollmentId", String.valueOf(ENROLLMENT)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(receiptId.intValue()));
    }

    @Test
    public void receiptWithAnInboundConsignment_takesDeliveryAndLinksTheBox() {
        seedEnrollment(ENROLLMENT, "Consignment program");
        EQAProgram scheme = insertScheme("Consignment scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);
        Integer boxId = seedBox(9953, "IN_TRANSIT");

        EQAPanelReceipt receipt = receiptService.recordReceipt(cycleId, ENROLLMENT, null, boxId, null, true, null,
                ADMIN_USER_ID, USER);

        assertEquals("the receipt records the consignment it took delivery of", boxId, receipt.getShippingBoxId());
        assertEquals("taking the panel in receives the box", "RECEIVED",
                jdbc.queryForObject("SELECT state FROM clinlims.shipping_box WHERE id = ?", String.class, boxId));
        assertNotNull(jdbc.queryForObject("SELECT received_date FROM clinlims.shipping_box WHERE id = ?",
                Timestamp.class, boxId));
        assertEquals("PANEL_RECEIVED",
                jdbc.queryForObject("SELECT status FROM clinlims.eqa_cycle WHERE id = ?", String.class, cycleId));

        EQAPanelReceipt again = receiptService.recordReceipt(cycleId, ENROLLMENT, null, boxId, null, true, null,
                ADMIN_USER_ID, USER);
        assertEquals("a second save is a read", receipt.getId(), again.getId());
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE cycle_id = ?", Integer.class, cycleId));
    }

    @Test
    public void receiptForAConsignmentAlreadyReceived_linksItWithoutAnotherStateChange() {
        seedEnrollment(ENROLLMENT, "Received-first program");
        EQAProgram scheme = insertScheme("Received-first scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);
        Integer boxId = seedBox(9954, "RECEIVED");

        EQAPanelReceipt receipt = receiptService.recordReceipt(cycleId, ENROLLMENT, null, boxId, null, true, null,
                ADMIN_USER_ID, USER);

        assertEquals(boxId, receipt.getShippingBoxId());
        assertEquals("RECEIVED",
                jdbc.queryForObject("SELECT state FROM clinlims.shipping_box WHERE id = ?", String.class, boxId));
        assertEquals("PANEL_RECEIVED",
                jdbc.queryForObject("SELECT status FROM clinlims.eqa_cycle WHERE id = ?", String.class, cycleId));
    }

    @Test
    public void unknownConsignment_rollsBackTheWholeReceipt() {
        seedEnrollment(ENROLLMENT, "Ghost consignment program");
        EQAProgram scheme = insertScheme("Ghost consignment scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        try {
            receiptService.recordReceipt(cycleId, ENROLLMENT, null, 424243, null, true, null, ADMIN_USER_ID, USER);
            fail("a consignment that does not exist must refuse the receipt");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("424243"));
        }
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE cycle_id = ?", Integer.class, cycleId));
        assertEquals("PLANNED",
                jdbc.queryForObject("SELECT status FROM clinlims.eqa_cycle WHERE id = ?", String.class, cycleId));
    }

    @Test
    public void receipt_flipsShipmentAndCycleAtomically() {
        seedEnrollment(ENROLLMENT, "Receipt program");
        EQAProgram scheme = insertScheme("Receipt scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);
        Integer shipmentId = seedShipment(9951);

        EQAPanelReceipt receipt = receiptService.recordReceipt(cycleId, ENROLLMENT, shipmentId, new BigDecimal("4.50"),
                true, null, ADMIN_USER_ID, USER);

        // All three rows changed: receipt, shipment, cycle (+ its audit row).
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE id = ?", Integer.class, receipt.getId()));
        assertEquals("DELIVERED",
                jdbc.queryForObject("SELECT status FROM clinlims.shipment WHERE id = ?", String.class, shipmentId));
        Timestamp delivered = jdbc.queryForObject("SELECT actual_delivery_date FROM clinlims.shipment WHERE id = ?",
                Timestamp.class, shipmentId);
        assertEquals("actual_delivery_date must be stamped", false, delivered == null);
        assertEquals(EQACycleStatus.PANEL_RECEIVED, readBack(cycleId).getStatus());
        assertEquals("PANEL_RECEIPT",
                jdbc.queryForObject("SELECT trigger_event FROM clinlims.eqa_cycle_state_transition"
                        + " WHERE cycle_id = ? ORDER BY id DESC LIMIT 1", String.class, cycleId));
        assertEquals("AUTO", jdbc.queryForObject("SELECT trigger_type FROM clinlims.eqa_cycle_state_transition"
                + " WHERE cycle_id = ? ORDER BY id DESC LIMIT 1", String.class, cycleId));
    }

    @Test
    public void doubleReceipt_isIdempotentAndReadOnly() {
        seedEnrollment(ENROLLMENT, "Double receipt");
        EQAProgram scheme = insertScheme("Double scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        EQAPanelReceipt first = receiptService.recordReceipt(cycleId, ENROLLMENT, null, null, true, null, ADMIN_USER_ID,
                USER);
        int transitionsAfterFirst = jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_cycle_state_transition WHERE cycle_id = ?", Integer.class, cycleId);

        EQAPanelReceipt second = receiptService.recordReceipt(cycleId, ENROLLMENT, seedShipment(9952),
                new BigDecimal("9.99"), false, "should be ignored", ADMIN_USER_ID, USER);

        assertEquals("second call returns the existing receipt", first.getId(), second.getId());
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE cycle_id = ?", Integer.class, cycleId));
        assertEquals("no second transition fires", Integer.valueOf(transitionsAfterFirst), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_cycle_state_transition WHERE cycle_id = ?", Integer.class, cycleId));
        assertEquals("the ignored shipment stays untouched", "IN_TRANSIT",
                jdbc.queryForObject("SELECT status FROM clinlims.shipment WHERE id = 9952", String.class));
    }

    /**
     * A receipt saying the panel arrived compromised is the one receipt an
     * accreditation record needs prose on, so the note is required exactly there —
     * and nothing about the receipt is written without it.
     */
    @Test
    public void aReceiptMarkedNotIntactWithoutANote_isRefusedAndWritesNothing() {
        seedEnrollment(ENROLLMENT, "Compromised panel");
        EQAProgram scheme = insertScheme("Integrity scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> receiptService.recordReceipt(cycleId, ENROLLMENT, null, null, false, "   ", ADMIN_USER_ID, USER));

        assertTrue(refused.getMessage(), refused.getMessage().contains("written note"));
        assertEquals("no receipt row", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE cycle_id = ?", Integer.class, cycleId));
        assertEquals("the cycle stays where it was", EQACycleStatus.PLANNED, readBack(cycleId).getStatus());
    }

    /** The same receipt with the note behind it is taken, note and all. */
    @Test
    public void aReceiptMarkedNotIntactWithANote_isRecordedWithIt() {
        seedEnrollment(ENROLLMENT, "Compromised panel, explained");
        EQAProgram scheme = insertScheme("Integrity noted scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        EQAPanelReceipt receipt = receiptService.recordReceipt(cycleId, ENROLLMENT, null, null, false,
                "Two vials cracked in transit", ADMIN_USER_ID, USER);

        assertEquals(Boolean.FALSE, receipt.getIntegrityOk());
        assertEquals("Two vials cracked in transit", receipt.getIntegrityNotes());
        assertEquals(EQACycleStatus.PANEL_RECEIVED, readBack(cycleId).getStatus());
    }

    @Test
    public void receiptWithoutShipment_stillAdvancesTheCycle() {
        seedEnrollment(ENROLLMENT, "No shipment");
        EQAProgram scheme = insertScheme("No-shipment scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        EQAPanelReceipt receipt = receiptService.recordReceipt(cycleId, ENROLLMENT, null, null, null, null,
                ADMIN_USER_ID, USER);

        assertNull(receipt.getShipmentId());
        assertEquals(Boolean.TRUE, receipt.getIntegrityOk());
        assertEquals(EQACycleStatus.PANEL_RECEIVED, readBack(cycleId).getStatus());
    }

    @Test
    public void unknownShipment_rollsBackTheWholeReceipt() {
        seedEnrollment(ENROLLMENT, "Rollback");
        EQAProgram scheme = insertScheme("Rollback scheme", EQASchemeType.INTERNATIONAL_PT, "NHLS");
        Long cycleId = insertCycle(scheme, 1);

        try {
            receiptService.recordReceipt(cycleId, ENROLLMENT, 424242, null, true, null, ADMIN_USER_ID, USER);
            fail("a receipt naming a shipment that does not exist must be refused");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("shipment 424242, which does not exist"));
        }

        assertEquals("nothing may persist when a side-effect fails", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.eqa_panel_receipt WHERE cycle_id = ?", Integer.class, cycleId));
        assertEquals(EQACycleStatus.PLANNED, readBack(cycleId).getStatus());
    }
}
