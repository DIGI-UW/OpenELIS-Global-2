package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.shipment.dao.BoxSampleItemDAO;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.service.BoxSampleItemService;
import org.openelisglobal.shipment.service.ShipmentRefusal;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class ShipmentIntegrityIntegrationTest extends BaseWebContextSensitiveTest {

    private static final Integer ACTOR = 1;
    private static final String ITEM_REFERRED_TO_AFRICAN_HEALTH = "1";
    private static final String ITEM_REFERRED_TO_HEALTH_CORPORATIONS = "2";

    @Autowired
    private BoxSampleItemService boxSampleItems;
    @Autowired
    private BoxSampleItemDAO boxSampleItemDAO;
    @Autowired
    private ShippingBoxService boxes;
    @Autowired
    private ShippingBoxDAO shippingBoxDAO;
    @Autowired
    private OrganizationService organizations;
    @Autowired
    private ReferralService referrals;

    @Before
    public void referralsToTwoLabs() throws Exception {
        executeDataSetWithStateManagement("testdata/referral.xml");
    }

    private ShippingBox box(BoxState state, boolean inbound) {
        ShippingBox box = new ShippingBox();
        box.setBoxId("BOX-INTEGRITY-" + UUID.randomUUID().toString().substring(0, 8));
        box.setFhirUuid(UUID.randomUUID());
        box.setDestinationFacility(organizations.get("1"));
        box.setState(state);
        box.setInbound(inbound);
        box.setCapacity(25);
        box.setSystemUserId(ACTOR);
        box.setArchived(false);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        box.setCreatedDate(now);
        box.setLastupdated(now);
        shippingBoxDAO.insert(box);
        return box;
    }

    private void setStatus(String referralId, ReferralStatus status) {
        Referral referral = referrals.getReferralById(referralId);
        referral.setStatus(status);
        referral.setSysUserId("1");
        referrals.update(referral);
    }

    @Test
    public void aBoxRefusesASampleReferredToAnotherLab() {
        ShippingBox box = box(BoxState.DRAFT, false);

        ShipmentRefusal refusal = assertThrows(ShipmentRefusal.class,
                () -> boxSampleItems.addSampleItemToBox(box.getId(), ITEM_REFERRED_TO_HEALTH_CORPORATIONS, ACTOR));

        assertEquals("shipment.error.referralDestinationMismatch", refusal.messageKey());
        assertEquals(Map.of("accessionNumber", "13333", "boxLab", "African Health Org", "referralLab",
                "Health Corporations Ltd"), refusal.messageArgs());
        assertEquals(0, boxSampleItemDAO.findByShippingBoxId(box.getId()).size());
        assertNull(referrals.getReferralById("2").getAssignedBox());
    }

    @Test
    public void aBoxRefusesASampleWhoseReferralWasRejected() {
        setStatus("1", ReferralStatus.REJECTED);
        ShippingBox box = box(BoxState.DRAFT, false);

        ShipmentRefusal refusal = assertThrows(ShipmentRefusal.class,
                () -> boxSampleItems.addSampleItemToBox(box.getId(), ITEM_REFERRED_TO_AFRICAN_HEALTH, ACTOR));

        assertEquals("shipment.error.referralNotShippable", refusal.messageKey());
        assertEquals(Map.of("accessionNumber", "12345"), refusal.messageArgs());
        assertEquals(0, boxSampleItemDAO.findByShippingBoxId(box.getId()).size());
    }

    @Test
    public void sendingABoxRefusesAReferralRejectedAfterItWasPacked() {
        ShippingBox box = box(BoxState.DRAFT, false);
        boxSampleItems.addSampleItemToBox(box.getId(), ITEM_REFERRED_TO_AFRICAN_HEALTH, ACTOR);
        boxes.changeBoxState(box.getId(), BoxState.READY_TO_SEND, ACTOR);
        setStatus("1", ReferralStatus.REJECTED);

        ShipmentRefusal refusal = assertThrows(ShipmentRefusal.class,
                () -> boxes.changeBoxState(box.getId(), BoxState.SENT, ACTOR));

        assertEquals("shipment.error.boxHoldsUnshippableReferral", refusal.messageKey());
        assertEquals(Map.of("accessionNumbers", "12345"), refusal.messageArgs());
        assertEquals(BoxState.READY_TO_SEND, shippingBoxDAO.get(box.getId()).orElseThrow().getState());
    }

    @Test
    public void receivingABoxThisLabSentIsRefused() throws Exception {
        ShippingBox box = box(BoxState.SENT, false);
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(ACTOR);

        mockMvc.perform(put("/rest/shipping-box/" + box.getId() + "/state").param("newState", "RECEIVED")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, user)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value("shipment.error.receiveOwnBox"))
                .andExpect(jsonPath("$.messageArgs.boxId").value(box.getBoxId()));

        assertEquals(BoxState.SENT, shippingBoxDAO.get(box.getId()).orElseThrow().getState());
    }

    @Test
    public void anInboundBoxIsStillReceived() throws Exception {
        ShippingBox box = box(BoxState.SENT, true);
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(ACTOR);

        mockMvc.perform(put("/rest/shipping-box/" + box.getId() + "/state").param("newState", "RECEIVED")
                .sessionAttr(IActionConstants.USER_SESSION_DATA, user)).andExpect(status().isOk());

        assertEquals(BoxState.RECEIVED, shippingBoxDAO.get(box.getId()).orElseThrow().getState());
    }
}
