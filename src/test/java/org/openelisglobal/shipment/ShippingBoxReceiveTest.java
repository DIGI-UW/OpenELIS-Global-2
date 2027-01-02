package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.shipment.dao.BoxSampleItemDAO;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.fhir.ShipmentFhirImportService;
import org.openelisglobal.shipment.fhir.ShippingBoxFhirTransform;
import org.openelisglobal.shipment.service.ShippingBoxServiceImpl;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;

@RunWith(MockitoJUnitRunner.class)
public class ShippingBoxReceiveTest {

    @Mock
    private ShippingBoxDAO shippingBoxDAO;

    @Mock
    private BoxSampleItemDAO boxSampleItemDAO;

    @Mock
    private ShippingBoxFhirTransform shippingBoxFhirTransform;

    @Mock
    private ShipmentFhirImportService shipmentFhirImportService;

    @Mock
    private ReferralService referralService;

    @Mock
    private SystemUserService systemUserService;

    @InjectMocks
    private ShippingBoxServiceImpl shippingBoxService;

    @Test
    public void receiveBox_recordsAndPersistsReceivingUser() {
        ShippingBox box = sentBox();
        SystemUser receivingUser = new SystemUser();
        receivingUser.setId("7");
        receivingUser.setFirstName("Receiving");
        receivingUser.setLastName("User");
        when(shippingBoxDAO.get(1)).thenReturn(Optional.of(box));
        when(systemUserService.getUserById("7")).thenReturn(receivingUser);

        ShippingBox receivedBox = shippingBoxService.receiveBox(1, 7);

        assertEquals(BoxState.RECEIVED, receivedBox.getState());
        assertSame(receivingUser, receivedBox.getReceivedBy());
        verify(shippingBoxDAO, times(2)).update(box);
        verify(systemUserService).getUserById("7");
    }

    @Test
    public void receiveBox_withoutUserLeavesReceivingUserUnset() {
        ShippingBox box = sentBox();
        when(shippingBoxDAO.get(1)).thenReturn(Optional.of(box));

        ShippingBox receivedBox = shippingBoxService.receiveBox(1, null);

        assertEquals(BoxState.RECEIVED, receivedBox.getState());
        assertNull(receivedBox.getReceivedBy());
        verify(shippingBoxDAO).update(box);
        verify(systemUserService, never()).getUserById("null");
    }

    private ShippingBox sentBox() {
        ShippingBox box = new ShippingBox();
        box.setId(1);
        box.setState(BoxState.SENT);
        return box;
    }
}
