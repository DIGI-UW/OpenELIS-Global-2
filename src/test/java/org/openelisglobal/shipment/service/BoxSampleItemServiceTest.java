package org.openelisglobal.shipment.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import javax.sql.DataSource;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.shipment.dto.SampleItemDTO;
import org.openelisglobal.shipment.valueholder.BoxSampleItem;
import org.openelisglobal.shipment.valueholder.ReceptionStatus;
import org.springframework.beans.factory.annotation.Autowired;

public class BoxSampleItemServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private BoxSampleItemService boxSampleItemService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private DataSource dataSource;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/box_sample_item_service.xml");
    }

    @Test
    public void getBoxSampleItemById_shouldReturnExistingItem() {
        BoxSampleItem item = boxSampleItemService.getBoxSampleItemById(100);

        Assert.assertEquals(Integer.valueOf(100), item.getId());
        Assert.assertEquals(Integer.valueOf(1), item.getShippingBox().getId());
        Assert.assertEquals("1", item.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.PENDING, item.getReceptionStatus());
        Assert.assertNull(item.getReceptionNotes());
    }

    @Test
    public void getBoxSampleItemById_shouldReturnNullForUnknownId() {
        BoxSampleItem item = boxSampleItemService.getBoxSampleItemById(9999);

        Assert.assertNull(item);
    }

    @Test
    public void getBoxSampleItemsByShippingBoxId_shouldReturnAllItemsForBox() {
        List<BoxSampleItem> items = boxSampleItemService.getBoxSampleItemsByShippingBoxId(1);

        Assert.assertEquals(2, items.size());

        Assert.assertTrue(items.stream().anyMatch(i -> i.getId().equals(100) && i.getShippingBox().getId().equals(1)
                && i.getSampleItem().getId().equals("1") && i.getReceptionStatus() == ReceptionStatus.PENDING));

        Assert.assertTrue(items.stream().anyMatch(i -> i.getId().equals(101) && i.getShippingBox().getId().equals(1)
                && i.getSampleItem().getId().equals("2") && i.getReceptionStatus() == ReceptionStatus.RECEIVED_GOOD
                && "Arrived in good condition".equals(i.getReceptionNotes())));
    }

    @Test
    public void getBoxSampleItemsByShippingBoxId_shouldReturnEmptyForBoxWithNoItems() {
        List<BoxSampleItem> items = boxSampleItemService.getBoxSampleItemsByShippingBoxId(2);

        Assert.assertEquals(0, items.size());
    }

    @Test
    public void getBoxSampleItemDTOsByShippingBoxId_shouldReturnEmptyForBoxWithNoItems() {
        List<SampleItemDTO> dtos = boxSampleItemService.getBoxSampleItemDTOsByShippingBoxId(2);

        Assert.assertEquals(0, dtos.size());
    }

    /**
     * A sample received in an inbound box was entered here from the sender's order,
     * so it carries analyses, not referrals: its row in the box contents names the
     * tests it is for, leaving out a cancelled one (OGC-1239). An item that does
     * carry referrals keeps naming its referred tests.
     */
    @Test
    public void getBoxSampleItemDTOsByShippingBoxId_namesTheTestsOfAnItemWithoutReferrals() throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement cancel = connection
                        .prepareStatement("UPDATE clinlims.analysis SET status_id = ? WHERE id = 2")) {
            cancel.setInt(1, Integer.parseInt(statusService.getStatusID(AnalysisStatus.Canceled)));
            cancel.executeUpdate();
        }

        List<SampleItemDTO> dtos = boxSampleItemService.getBoxSampleItemDTOsByShippingBoxId(1);

        SampleItemDTO received = dtos.stream().filter(dto -> "1".equals(dto.getSampleItemId())).findFirst()
                .orElseThrow();
        Assert.assertEquals("BSI Haemoglobin", received.getReferralTestsAsString());
        SampleItemDTO referred = dtos.stream().filter(dto -> "2".equals(dto.getSampleItemId())).findFirst()
                .orElseThrow();
        Assert.assertEquals("BSI Glucose", referred.getReferralTestsAsString());
        Assert.assertEquals("Test Facility", referred.getReferralTests().get(0).getOrganizationName());
    }

    @Test
    public void getBoxSampleItemBySampleItemId_shouldReturnCorrectItem() {
        BoxSampleItem item = boxSampleItemService.getBoxSampleItemBySampleItemId("1");

        Assert.assertEquals(Integer.valueOf(100), item.getId());
        Assert.assertEquals(Integer.valueOf(1), item.getShippingBox().getId());
        Assert.assertEquals("1", item.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.PENDING, item.getReceptionStatus());
        Assert.assertNull(item.getReceptionNotes());
    }

    @Test
    public void getBoxSampleItemBySampleItemId_shouldReturnNullForUnassignedSampleItem() {
        BoxSampleItem item = boxSampleItemService.getBoxSampleItemBySampleItemId("3");

        Assert.assertNull(item);
    }

    @Test
    public void getBoxSampleItemsByReceptionStatus_shouldReturnMatchingItems() {
        List<BoxSampleItem> pendingItems = boxSampleItemService.getBoxSampleItemsByReceptionStatus(1,
                ReceptionStatus.PENDING);

        List<BoxSampleItem> receivedItems = boxSampleItemService.getBoxSampleItemsByReceptionStatus(1,
                ReceptionStatus.RECEIVED_GOOD);

        Assert.assertEquals(1, pendingItems.size());
        Assert.assertEquals(1, receivedItems.size());

        BoxSampleItem pending = pendingItems.get(0);
        Assert.assertEquals(Integer.valueOf(100), pending.getId());
        Assert.assertEquals(Integer.valueOf(1), pending.getShippingBox().getId());
        Assert.assertEquals("1", pending.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.PENDING, pending.getReceptionStatus());

        BoxSampleItem received = receivedItems.get(0);
        Assert.assertEquals(Integer.valueOf(101), received.getId());
        Assert.assertEquals(Integer.valueOf(1), received.getShippingBox().getId());
        Assert.assertEquals("2", received.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.RECEIVED_GOOD, received.getReceptionStatus());
        Assert.assertEquals("Arrived in good condition", received.getReceptionNotes());
    }

    /**
     * The whole add path against a real DB — this is the call that used to die on
     * every use, because the referral lookup inside it bound an Integer to
     * SampleItem.id (a String property), which throws before the query runs even
     * when the sample item has no referrals at all.
     */
    @Test
    public void addSampleItemToBox_shouldCreateContentsRowForSampleItemWithoutReferrals() {
        BoxSampleItem added = boxSampleItemService.addSampleItemToBox(2, "3", 1);

        Assert.assertNotNull(added.getId());
        Assert.assertEquals(Integer.valueOf(2), added.getShippingBox().getId());
        Assert.assertEquals("3", added.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.PENDING, added.getReceptionStatus());
        Assert.assertTrue(boxSampleItemService.isSampleItemInBox("3"));

        // removal is the same referral lookup on the way out
        boxSampleItemService.removeSampleItemFromBox(added.getId(), 1);
        Assert.assertFalse(boxSampleItemService.isSampleItemInBox("3"));
    }

    /**
     * An inbound box counts what the sender shipped. Reception links each sample
     * entered here to the box, and that link is not one more specimen shipped:
     * every link used to add one, so a received box of one specimen read 2 under
     * Shipped (OGC-1239). A box packed here still counts what goes in and out.
     */
    @Test
    public void linkingAReceivedSample_leavesTheShippedCountOfAnInboundBox_whilePackingCountsIt() throws Exception {
        setBox(2, true, 3);
        BoxSampleItem linked = boxSampleItemService.addSampleItemToBox(2, "3", 1);
        Assert.assertEquals("linking a received sample", 3, sampleCountOf(2));
        boxSampleItemService.removeSampleItemFromBox(linked.getId(), 1);
        Assert.assertEquals("unlinking it", 3, sampleCountOf(2));

        setBox(2, false, 0);
        BoxSampleItem packed = boxSampleItemService.addSampleItemToBox(2, "3", 1);
        Assert.assertEquals("packing a sample", 1, sampleCountOf(2));
        boxSampleItemService.removeSampleItemFromBox(packed.getId(), 1);
        Assert.assertEquals("taking it out", 0, sampleCountOf(2));
    }

    private void setBox(int id, boolean inbound, int sampleCount) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement update = connection.prepareStatement(
                        "UPDATE clinlims.shipping_box SET inbound = ?, actual_sample_count = ? WHERE id = ?")) {
            update.setBoolean(1, inbound);
            update.setInt(2, sampleCount);
            update.setInt(3, id);
            update.executeUpdate();
        }
    }

    private int sampleCountOf(int id) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement query = connection
                        .prepareStatement("SELECT actual_sample_count FROM clinlims.shipping_box WHERE id = ?")) {
            query.setInt(1, id);
            try (ResultSet row = query.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        }
    }

    @Test
    public void isSampleItemInBox_shouldReturnTrueForAssignedItem() {
        Assert.assertTrue(boxSampleItemService.isSampleItemInBox("1"));
    }

    @Test
    public void isSampleItemInBox_shouldReturnFalseForUnassignedItem() {
        Assert.assertFalse(boxSampleItemService.isSampleItemInBox("3"));
    }

    @Test
    public void countSampleItemsInBox_shouldReturnCorrectCount() {
        int count = boxSampleItemService.countSampleItemsInBox(1);

        Assert.assertEquals(2, count);
    }

    @Test
    public void countSampleItemsInBox_shouldReturnZeroForEmptyBox() {
        int count = boxSampleItemService.countSampleItemsInBox(2);

        Assert.assertEquals(0, count);
    }

    @Test
    public void updateReceptionStatus_shouldUpdateStatusAndNotes() {
        BoxSampleItem updated = boxSampleItemService.updateReceptionStatus(100, ReceptionStatus.RECEIVED_GOOD,
                "Verified OK", 1);

        Assert.assertEquals(Integer.valueOf(100), updated.getId());
        Assert.assertEquals(Integer.valueOf(1), updated.getShippingBox().getId());
        Assert.assertEquals("1", updated.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.RECEIVED_GOOD, updated.getReceptionStatus());
        Assert.assertEquals("Verified OK", updated.getReceptionNotes());

        BoxSampleItem fetched = boxSampleItemService.getBoxSampleItemById(100);

        Assert.assertEquals(Integer.valueOf(100), fetched.getId());
        Assert.assertEquals(Integer.valueOf(1), fetched.getShippingBox().getId());
        Assert.assertEquals("1", fetched.getSampleItem().getId());
        Assert.assertEquals(ReceptionStatus.RECEIVED_GOOD, fetched.getReceptionStatus());
        Assert.assertEquals("Verified OK", fetched.getReceptionNotes());
    }
}