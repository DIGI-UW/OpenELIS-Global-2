package org.openelisglobal.shipment.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.shipment.dao.ShipmentDAO;
import org.openelisglobal.shipment.valueholder.Shipment;

/**
 * The shipment's sys_user_id is a NOT NULL audit column. A new shipment takes
 * its actor from the request's user id and is refused before any insert when
 * that id is missing or not a number; an update that carries no actor keeps the
 * stored one, and an update of a shipment that does not exist is refused before
 * any write.
 */
@RunWith(MockitoJUnitRunner.class)
public class ShipmentServiceActorTest {

    @Mock
    private ShipmentDAO shipmentDAO;

    @InjectMocks
    private ShipmentServiceImpl shipmentService;

    @Test
    public void createShipment_withoutAUserId_isRefusedBeforeInsert() {
        assertCreateRefused(null, "System user ID is required");
    }

    @Test
    public void createShipment_withABlankUserId_isRefusedBeforeInsert() {
        assertCreateRefused("  ", "System user ID is required");
    }

    @Test
    public void createShipment_withAMalformedUserId_isRefusedBeforeInsert() {
        LIMSRuntimeException refused = assertCreateRefused("admin", "Malformed system user ID provided: admin");
        assertTrue(refused.getCause() instanceof NumberFormatException);
    }

    @Test
    public void createShipment_withANumericUserId_recordsItAsTheActor() {
        Shipment shipment = new Shipment();
        shipment.setSysUserId("7");
        when(shipmentDAO.insert(any(Shipment.class))).thenReturn(41);
        when(shipmentDAO.get(41)).thenReturn(Optional.of(shipment));

        shipmentService.createShipment(shipment);

        ArgumentCaptor<Shipment> inserted = ArgumentCaptor.forClass(Shipment.class);
        verify(shipmentDAO).insert(inserted.capture());
        assertEquals(Integer.valueOf(7), inserted.getValue().getSystemUserId());
    }

    @Test
    public void createShipment_withAnActorAlreadySet_keepsIt() {
        Shipment shipment = new Shipment();
        shipment.setSystemUserId(3);
        shipment.setSysUserId("7");
        when(shipmentDAO.insert(any(Shipment.class))).thenReturn(42);
        when(shipmentDAO.get(42)).thenReturn(Optional.of(shipment));

        shipmentService.createShipment(shipment);

        ArgumentCaptor<Shipment> inserted = ArgumentCaptor.forClass(Shipment.class);
        verify(shipmentDAO).insert(inserted.capture());
        assertEquals(Integer.valueOf(3), inserted.getValue().getSystemUserId());
    }

    @Test
    public void updateShipment_withoutAnActor_keepsTheStoredOne() {
        Shipment shipment = new Shipment();
        shipment.setId(5);
        when(shipmentDAO.findSystemUserIdById(5)).thenReturn(9);
        when(shipmentDAO.update(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        shipmentService.updateShipment(shipment);

        ArgumentCaptor<Shipment> updated = ArgumentCaptor.forClass(Shipment.class);
        verify(shipmentDAO).update(updated.capture());
        assertEquals(Integer.valueOf(9), updated.getValue().getSystemUserId());
    }

    @Test
    public void updateShipment_withAnActor_doesNotLookTheStoredOneUp() {
        Shipment shipment = new Shipment();
        shipment.setId(5);
        shipment.setSystemUserId(4);
        when(shipmentDAO.update(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        shipmentService.updateShipment(shipment);

        verify(shipmentDAO, never()).findSystemUserIdById(any());
        ArgumentCaptor<Shipment> updated = ArgumentCaptor.forClass(Shipment.class);
        verify(shipmentDAO).update(updated.capture());
        assertEquals(Integer.valueOf(4), updated.getValue().getSystemUserId());
    }

    @Test
    public void updateShipment_ofAMissingShipment_isRefusedBeforeUpdate() {
        Shipment shipment = new Shipment();
        shipment.setId(404);
        when(shipmentDAO.findSystemUserIdById(404)).thenReturn(null);

        try {
            shipmentService.updateShipment(shipment);
            fail("an update of a missing shipment must be refused");
        } catch (LIMSRuntimeException e) {
            assertEquals("Shipment not found with ID: 404", e.getMessage());
        }
        verify(shipmentDAO, never()).update(any(Shipment.class));
    }

    private LIMSRuntimeException assertCreateRefused(String sysUserId, String message) {
        Shipment shipment = new Shipment();
        shipment.setSysUserId(sysUserId);
        try {
            shipmentService.createShipment(shipment);
        } catch (LIMSRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith(message));
            verify(shipmentDAO, never()).insert(any(Shipment.class));
            return e;
        }
        fail("a shipment without a usable user id must be refused");
        return null;
    }
}
