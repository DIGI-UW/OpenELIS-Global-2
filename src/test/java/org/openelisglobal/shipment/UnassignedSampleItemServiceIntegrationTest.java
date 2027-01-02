package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.shipment.dto.SampleItemDTO;
import org.openelisglobal.shipment.service.UnassignedSampleItemService;
import org.springframework.beans.factory.annotation.Autowired;

public class UnassignedSampleItemServiceIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private UnassignedSampleItemService unassignedSampleItemService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/unassigned-sample-item-service.xml");
    }

    @After
    public void cleanUp() throws Exception {
        cleanRowsInCurrentConnection(
                new String[] { "referral", "box_sample_item", "shipping_box", "analysis", "sample_item", "sample" });
    }

    @Test
    public void isAlreadyAssigned_unassignedBloodSampleItem_returnsFalse() {
        assertFalse("Sample item id=1 has no box assignment", unassignedSampleItemService.isAlreadyAssigned("1"));
    }

    @Test
    public void isAlreadyAssigned_unassignedUrineSampleItem_returnsFalse() {
        assertFalse("Sample item id=2 has no box assignment", unassignedSampleItemService.isAlreadyAssigned("2"));
    }

    @Test
    public void isAlreadyAssigned_assignedSerumSampleItem_returnsTrue() {
        assertTrue("Sample item id=3 is in box BOX-2024-001", unassignedSampleItemService.isAlreadyAssigned("3"));
    }

    @Test
    public void isAlreadyAssigned_nonExistentSampleItem_returnsFalse() {
        assertFalse("Non-existent sample item must return false",
                unassignedSampleItemService.isAlreadyAssigned("99999"));
    }

    @Test
    public void referralsTheReferenceLabRejectedOrAnsweredAreNotOfferedForShipping() {
        jdbcTemplate.update("UPDATE clinlims.referral SET status = 'REJECTED' WHERE id = 1");
        jdbcTemplate.update("UPDATE clinlims.referral SET status = 'COMPLETED' WHERE id = 2");

        assertEquals(List.of(), unassignedSampleItemService.getAllUnassigned());
        assertEquals(List.of(), unassignedSampleItemService.searchUnassignedByAccessionNumber("ACC-001"));
    }

    @Test
    public void aSampleReferredAgainAfterARejectionIsOfferedWithOnlyItsOpenReferral() {
        jdbcTemplate.update("UPDATE clinlims.referral SET status = 'REJECTED' WHERE id = 1");
        jdbcTemplate.update("INSERT INTO clinlims.referral (id, analysis_id, organization_id, organization_name,"
                + " referral_reason_id, referral_type_id, requester_name, status, canceled, referral_request_date,"
                + " lastupdated, fhir_uuid) VALUES (4, 1, 1, 'National Reference Lab', 1, 1, 'Dr. Kamau', 'DRAFT',"
                + " false, now(), now(), '44444444-4444-4444-4444-444444444444')");

        SampleItemDTO blood = unassignedSampleItemService.getAllUnassigned().stream()
                .filter(dto -> "1".equals(dto.getSampleItemId())).findFirst().orElseThrow();

        assertEquals(List.of("DRAFT"), blood.getReferralTests().stream().map(t -> t.getStatus()).toList());
    }

    @Test
    public void aSampleReferredToTwoLabsIsOfferedForEachOfThem() {
        jdbcTemplate.update("INSERT INTO clinlims.organization (id, name, is_active, lastupdated)"
                + " SELECT 902, 'Second Reference Lab', 'Y', now()"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.organization WHERE id = 902)");
        jdbcTemplate.update("INSERT INTO clinlims.referral (id, analysis_id, organization_id, organization_name,"
                + " referral_reason_id, referral_type_id, requester_name, status, canceled, referral_request_date,"
                + " lastupdated, fhir_uuid) VALUES (4, 1, 902, 'Second Reference Lab', 1, 1, 'Dr. Kamau', 'DRAFT',"
                + " false, now(), now(), '44444444-4444-4444-4444-444444444444')");

        List<SampleItemDTO> forSecondLab = unassignedSampleItemService.getUnassignedByDestinationFacility("902");

        assertEquals(List.of("1"), forSecondLab.stream().map(SampleItemDTO::getSampleItemId).toList());
        assertEquals(Set.of("1", "902"), Set.copyOf(forSecondLab.get(0).getDestinationFacilityIds()));
    }

    @Test
    public void getAllUnassigned_shouldReturnOnlyUnassignedSampleItems() {
        List<SampleItemDTO> results = unassignedSampleItemService.getAllUnassigned();
        assertEquals("Exactly 2 sample items are unassigned in the fixture", 2, results.size());
    }

    @Test
    public void getAllUnassigned_shouldIncludeBloodSampleItemWithCorrectFields() {
        List<SampleItemDTO> results = unassignedSampleItemService.getAllUnassigned();

        SampleItemDTO bloodItem = results.stream().filter(dto -> "1".equals(dto.getSampleItemId())).findFirst()
                .orElseThrow(() -> new AssertionError("Blood sample item id=1 not found"));

        assertEquals("Blood Sample", bloodItem.getTypeOfSample());
        assertEquals("1", bloodItem.getTypeOfSampleId());
        assertEquals("ACC-001-1", bloodItem.getAccessionNumber());
        assertEquals("HIV Viral Load", bloodItem.getReferralTests().get(0).getTestName());
        assertEquals("National Reference Lab", bloodItem.getReferralTests().get(0).getOrganizationName());
        assertEquals("CREATED", bloodItem.getReferralTests().get(0).getStatus());
    }

    @Test
    public void searchUnassignedByAccessionNumber_exactMatch_shouldReturnBothSampleItemsForSameAccession() {
        List<SampleItemDTO> results = unassignedSampleItemService.searchUnassignedByAccessionNumber("ACC-001");
        assertEquals("ACC-001 has 2 unassigned sample items", 2, results.size());
    }

    @Test
    public void getSampleItemById_unassignedBloodItem_shouldReturnCorrectDTO() {
        SampleItemDTO dto = unassignedSampleItemService.getSampleItemById("1");

        assertEquals("1", dto.getSampleItemId());
        assertEquals("Blood Sample", dto.getTypeOfSample());
        assertEquals("ACC-001-1", dto.getAccessionNumber());
        assertNull(dto.getAssignedBoxId());
        assertEquals(1, dto.getReferralTests().size());
        assertEquals("HIV Viral Load", dto.getReferralTests().get(0).getTestName());
    }

    @Test
    public void getSampleItemById_assignedSerumItem_shouldReturnDTOWithBoxDetails() {
        SampleItemDTO dto = unassignedSampleItemService.getSampleItemById("3");

        assertEquals("3", dto.getSampleItemId());
        assertEquals("Serum Sample", dto.getTypeOfSample());
        assertEquals(Integer.valueOf(1), dto.getAssignedBoxId());
        assertEquals("BOX-2024-001", dto.getAssignedBoxName());
    }
}
