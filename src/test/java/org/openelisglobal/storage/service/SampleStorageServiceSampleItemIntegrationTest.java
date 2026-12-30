package org.openelisglobal.storage.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.storage.dao.SampleStorageAssignmentDAO;
import org.openelisglobal.storage.dao.SampleStorageMovementDAO;
import org.openelisglobal.storage.valueholder.SampleStorageAssignment;
import org.openelisglobal.storage.valueholder.SampleStorageMovement;
import org.openelisglobal.storage.valueholder.StorageRack;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * SampleStorageService for sample items against the real schema. The sample
 * item paths (assign, move, location lookup, rack capacity) were only covered
 * with Mockito, so none of them touched the assignment and movement tables.
 *
 * Fixture (sample-storage-integration-test-data.xml): room, device, shelf, rack
 * and box all have id 1000; sample items 1000 and 1002 are unassigned and 1001
 * is already in the rack at position A1.
 */
public class SampleStorageServiceSampleItemIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UNASSIGNED_ITEM = "1000";
    private static final String SECOND_UNASSIGNED_ITEM = "1002";
    private static final String ASSIGNED_ITEM = "1001";
    private static final String LOCATION_ID = "1000";

    private static final String ROOM_PATH = "Test Integration Room";
    private static final String DEVICE_PATH = ROOM_PATH + " > Test Freezer";
    private static final String SHELF_PATH = DEVICE_PATH + " > Test Shelf";
    private static final String RACK_PATH = SHELF_PATH + " > Test Rack";

    @Autowired
    private SampleStorageService sampleStorageService;

    @Autowired
    private StorageLocationService storageLocationService;

    @Autowired
    private SampleStorageAssignmentDAO sampleStorageAssignmentDAO;

    @Autowired
    private SampleStorageMovementDAO sampleStorageMovementDAO;

    @Autowired
    private DataSource dataSource;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/sample-storage-integration-test-data.xml");
        // the fixture replaces system_user with "testuser" (id 1), which the service
        // needs to resolve the acting user
        authenticateAs("testuser");
    }

    @After
    public void cleanUp() throws Exception {
        setActive("storage_room", 1000, true);
        cleanRowsInCurrentConnection(new String[] { "sample_storage_movement", "sample_storage_assignment" });
    }

    // ---- assignSampleItemWithLocation ------------------------------------

    @Test
    public void assignSampleItemWithLocation_toRoom_storesTheAssignmentAndItsAuditRow() {
        Map<String, Object> response = sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID,
                "room", null, "first placement");

        assertEquals(ROOM_PATH, response.get("hierarchicalPath"));

        SampleStorageAssignment saved = sampleStorageAssignmentDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals("room", saved.getLocationType());
        assertEquals(Integer.valueOf(1000), saved.getLocationId());
        assertNull(saved.getPositionCoordinate());
        assertEquals("first placement", saved.getNotes());
        assertEquals(response.get("assignmentId"), String.valueOf(saved.getId()));

        List<SampleStorageMovement> movements = sampleStorageMovementDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals(1, movements.size());
        SampleStorageMovement movement = movements.get(0);
        assertNull("A first placement has no previous location", movement.getPreviousLocationType());
        assertNull(movement.getPreviousLocationId());
        assertEquals("room", movement.getNewLocationType());
        assertEquals(Integer.valueOf(1000), movement.getNewLocationId());
        assertEquals("first placement", movement.getReason());
    }

    @Test
    public void assignSampleItemWithLocation_buildsThePathForEveryLocationLevel() {
        assertEquals(DEVICE_PATH, assignAndReadPath(UNASSIGNED_ITEM, "device", null));
        assertEquals(SHELF_PATH, assignAndReadPath(SECOND_UNASSIGNED_ITEM, "shelf", null));
    }

    @Test
    public void assignSampleItemWithLocation_toRackWithPosition_appendsThePosition() {
        Map<String, Object> response = sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID,
                "rack", "B2", null);

        assertEquals(RACK_PATH + " > B2", response.get("hierarchicalPath"));
        SampleStorageAssignment saved = sampleStorageAssignmentDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals("B2", saved.getPositionCoordinate());
        assertEquals("B2",
                sampleStorageMovementDAO.findBySampleItemId(UNASSIGNED_ITEM).get(0).getNewPositionCoordinate());
    }

    @Test
    public void assignSampleItemWithLocation_toBoxWithoutPosition_usesTheBoxLabelAsThePosition() {
        Map<String, Object> response = sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID,
                "box", null, null);

        assertEquals(RACK_PATH + " > Box A", response.get("hierarchicalPath"));
        SampleStorageAssignment saved = sampleStorageAssignmentDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals("box", saved.getLocationType());
        assertEquals("Box A", saved.getPositionCoordinate());
        // the audit row records only a position the caller typed
        assertNull(sampleStorageMovementDAO.findBySampleItemId(UNASSIGNED_ITEM).get(0).getNewPositionCoordinate());
    }

    @Test
    public void assignSampleItemWithLocation_refusesABoxPositionThatIsTaken() {
        sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID, "box", "A1", null);

        LIMSRuntimeException refused = assertThrows(LIMSRuntimeException.class, () -> sampleStorageService
                .assignSampleItemWithLocation(SECOND_UNASSIGNED_ITEM, LOCATION_ID, "box", "A1", null));

        assertEquals("Position A1 is already occupied. Please select a different position.", refused.getMessage());
        assertNull(sampleStorageAssignmentDAO.findBySampleItemId(SECOND_UNASSIGNED_ITEM));
    }

    @Test
    public void assignSampleItemWithLocation_refusesASampleThatIsAlreadyAssignedAndNamesWhereItIs() {
        LIMSRuntimeException refused = assertThrows(LIMSRuntimeException.class, () -> sampleStorageService
                .assignSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "room", null, null));

        assertEquals("Sample is already assigned to " + RACK_PATH + " > A1 at position A1."
                + " Please move the sample before assigning it again.", refused.getMessage());
        // the existing assignment is untouched
        assertEquals("rack", sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM).getLocationType());
    }

    @Test
    public void assignSampleItemWithLocation_refusesAnInactiveLocation() throws Exception {
        setActive("storage_room", 1000, false);

        LIMSRuntimeException refused = assertThrows(LIMSRuntimeException.class, () -> sampleStorageService
                .assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID, "device", null, null));

        assertEquals("Cannot assign to inactive location", refused.getMessage());
        assertNull(sampleStorageAssignmentDAO.findBySampleItemId(UNASSIGNED_ITEM));
        assertTrue(sampleStorageMovementDAO.findBySampleItemId(UNASSIGNED_ITEM).isEmpty());
    }

    @Test
    public void assignSampleItemWithLocation_refusesBadInput() {
        assertEquals("Location ID is required", messageOf(
                () -> sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, " ", "room", null, null)));
        assertEquals("Location type is required", messageOf(() -> sampleStorageService
                .assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID, null, null, null)));
        assertEquals("Invalid location type: cabinet. Must be one of: 'room', 'device', 'shelf', 'rack', 'box'",
                messageOf(() -> sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID,
                        "cabinet", null, null)));
        assertEquals("Room not found: 999999", messageOf(() -> sampleStorageService
                .assignSampleItemWithLocation(UNASSIGNED_ITEM, "999999", "room", null, null)));
    }

    // ---- moveSampleItemWithLocation --------------------------------------

    @Test
    public void moveSampleItemWithLocation_updatesTheAssignmentAndRecordsWhereItCameFrom() {
        String movementId = sampleStorageService.moveSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "shelf", null,
                "needs a colder shelf", null);

        SampleStorageAssignment moved = sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM);
        assertEquals("shelf", moved.getLocationType());
        assertEquals(Integer.valueOf(1000), moved.getLocationId());
        assertNull("A move without a position clears the old one", moved.getPositionCoordinate());
        assertEquals("needs a colder shelf", moved.getNotes());

        List<SampleStorageMovement> movements = sampleStorageMovementDAO.findBySampleItemId(ASSIGNED_ITEM);
        assertEquals(1, movements.size());
        SampleStorageMovement movement = movements.get(0);
        assertEquals(movementId, String.valueOf(movement.getId()));
        assertEquals("rack", movement.getPreviousLocationType());
        assertEquals(Integer.valueOf(1000), movement.getPreviousLocationId());
        assertEquals("A1", movement.getPreviousPositionCoordinate());
        assertEquals("shelf", movement.getNewLocationType());
        assertEquals("needs a colder shelf", movement.getReason());
    }

    @Test
    public void moveSampleItemWithLocation_prefersTheNotesOverTheReasonOnTheAssignment() {
        sampleStorageService.moveSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "box", "C3", "reason text",
                "  notes text  ");

        SampleStorageAssignment moved = sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM);
        assertEquals("notes text", moved.getNotes());
        assertEquals("C3", moved.getPositionCoordinate());
        // the audit row keeps the reason
        assertEquals("reason text", sampleStorageMovementDAO.findBySampleItemId(ASSIGNED_ITEM).get(0).getReason());
    }

    @Test
    public void moveSampleItemWithLocation_placesAnUnassignedSampleAndHasNoPreviousLocation() {
        sampleStorageService.moveSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID, "device", null, "first placement",
                null);

        SampleStorageAssignment created = sampleStorageAssignmentDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals("device", created.getLocationType());
        assertEquals("first placement", created.getNotes());

        List<SampleStorageMovement> movements = sampleStorageMovementDAO.findBySampleItemId(UNASSIGNED_ITEM);
        assertEquals(1, movements.size());
        assertNull(movements.get(0).getPreviousLocationType());
        assertNull(movements.get(0).getPreviousLocationId());
        assertEquals("device", movements.get(0).getNewLocationType());
    }

    @Test
    public void moveSampleItemWithLocation_refusesAnInactiveTargetAndLeavesTheSampleWhereItWas() throws Exception {
        setActive("storage_room", 1000, false);

        LIMSRuntimeException refused = assertThrows(LIMSRuntimeException.class, () -> sampleStorageService
                .moveSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "device", null, null, null));

        assertEquals("Cannot move to inactive location", refused.getMessage());
        assertEquals("rack", sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM).getLocationType());
        assertTrue(sampleStorageMovementDAO.findBySampleItemId(ASSIGNED_ITEM).isEmpty());
    }

    @Test
    public void moveSampleItemWithLocation_refusesBadInput() {
        assertEquals("Location ID is required", messageOf(
                () -> sampleStorageService.moveSampleItemWithLocation(ASSIGNED_ITEM, null, "room", null, null, null)));
        assertEquals("Invalid location type: cabinet. Must be one of: 'room', 'device', 'shelf', 'rack', 'box'",
                messageOf(() -> sampleStorageService.moveSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "cabinet",
                        null, null, null)));
        assertEquals("Target room not found: 999999", messageOf(() -> sampleStorageService
                .moveSampleItemWithLocation(ASSIGNED_ITEM, "999999", "room", null, null, null)));
    }

    // ---- getSampleItemLocation -------------------------------------------

    @Test
    public void getSampleItemLocation_describesAnAssignedSampleExactly() {
        Map<String, Object> location = sampleStorageService.getSampleItemLocation(ASSIGNED_ITEM);

        assertEquals(ASSIGNED_ITEM, location.get("sampleItemId"));
        assertEquals("1000", location.get("locationId"));
        assertEquals("rack", location.get("locationType"));
        assertEquals(RACK_PATH + " > A1", location.get("hierarchicalPath"));
        assertEquals(RACK_PATH + " > A1", location.get("location"));
        assertEquals("A1", location.get("positionCoordinate"));
        assertEquals(Integer.valueOf(1), location.get("assignedBy"));
        assertEquals("", location.get("notes"));
    }

    @Test
    public void getSampleItemLocation_followsAMoveAndIsEmptyForAnUnknownIdentifier() {
        sampleStorageService.moveSampleItemWithLocation(ASSIGNED_ITEM, LOCATION_ID, "room", null, null, null);

        Map<String, Object> location = sampleStorageService.getSampleItemLocation(ASSIGNED_ITEM);
        assertEquals("room", location.get("locationType"));
        assertEquals(ROOM_PATH, location.get("hierarchicalPath"));
        assertEquals("", location.get("positionCoordinate"));

        assertTrue(sampleStorageService.getSampleItemLocation(" ").isEmpty());
        assertTrue(sampleStorageService.getSampleItemLocation(null).isEmpty());
    }

    // ---- recordSampleUsage -----------------------------------------------

    @Test
    public void recordSampleUsage_takesTheAmountOffTheRemainingQuantity() throws Exception {
        setQuantity(UNASSIGNED_ITEM, 10, 10);

        Map<String, Object> response = sampleStorageService.recordSampleUsage(UNASSIGNED_ITEM, new BigDecimal("2.5"),
                false, "1");

        assertEquals(UNASSIGNED_ITEM, response.get("sampleItemId"));
        assertEquals(0, new BigDecimal("7.5").compareTo((BigDecimal) response.get("remainingQuantity")));
        assertEquals(Boolean.FALSE, response.get("exhausted"));
        // the stored sample item carries the new remaining quantity
        Map<String, Object> stored = sampleStorageService.getSampleItemLocation(UNASSIGNED_ITEM);
        assertEquals(0, new BigDecimal("7.5").compareTo((BigDecimal) stored.get("remainingQuantity")));
    }

    @Test
    public void recordSampleUsage_markUsedUpEmptiesTheSample() throws Exception {
        setQuantity(UNASSIGNED_ITEM, 10, 4);

        Map<String, Object> response = sampleStorageService.recordSampleUsage(UNASSIGNED_ITEM, null, true, "1");

        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) response.get("remainingQuantity")));
        assertEquals(Boolean.TRUE, response.get("exhausted"));
    }

    @Test
    public void recordSampleUsage_refusesAnAmountThatIsNotPositiveAndASampleWithNoQuantity() throws Exception {
        assertEquals("Amount used must be a positive number",
                messageOf(() -> sampleStorageService.recordSampleUsage(UNASSIGNED_ITEM, BigDecimal.ZERO, false, "1")));
        assertEquals("SampleItem does not track a quantity; use mark-used-up instead",
                messageOf(() -> sampleStorageService.recordSampleUsage(UNASSIGNED_ITEM, BigDecimal.ONE, false, "1")));
        assertEquals("sysUserId is required for usage audit",
                messageOf(() -> sampleStorageService.recordSampleUsage(UNASSIGNED_ITEM, BigDecimal.ONE, false, " ")));
        assertEquals("SampleItem ID is required",
                messageOf(() -> sampleStorageService.recordSampleUsage(null, BigDecimal.ONE, false, "1")));
    }

    // ---- disposeSampleItem -----------------------------------------------

    @Test
    public void disposeSampleItem_refusesMissingReasonMethodOrId() {
        assertEquals("SampleItem ID is required",
                messageOf(() -> sampleStorageService.disposeSampleItem(" ", "expired", "autoclave", null)));
        assertEquals("Disposal reason is required",
                messageOf(() -> sampleStorageService.disposeSampleItem(ASSIGNED_ITEM, null, "autoclave", null)));
        assertEquals("Disposal method is required",
                messageOf(() -> sampleStorageService.disposeSampleItem(ASSIGNED_ITEM, "expired", " ", null)));
        // nothing was disposed
        assertEquals("rack", sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM).getLocationType());
    }

    @Test
    public void disposeSampleItem_clearsTheLocationAndKeepsAnAuditRowOfWhereItWas() {
        Map<String, Object> response = sampleStorageService.disposeSampleItem(ASSIGNED_ITEM, "expired", "autoclave",
                "bin 3");

        assertEquals("disposed", response.get("status"));
        assertEquals(RACK_PATH + " > A1", response.get("previousLocation"));
        assertEquals("expired", response.get("reason"));
        assertEquals("autoclave", response.get("method"));
        assertEquals("bin 3", response.get("notes"));

        SampleStorageAssignment assignment = sampleStorageAssignmentDAO.findBySampleItemId(ASSIGNED_ITEM);
        assertNull(assignment.getLocationType());
        assertNull(assignment.getLocationId());
        assertNull(assignment.getPositionCoordinate());

        List<SampleStorageMovement> movements = sampleStorageMovementDAO.findBySampleItemId(ASSIGNED_ITEM);
        assertEquals(1, movements.size());
        SampleStorageMovement movement = movements.get(0);
        assertEquals(response.get("disposalId"), String.valueOf(movement.getId()));
        assertEquals("rack", movement.getPreviousLocationType());
        assertEquals("A1", movement.getPreviousPositionCoordinate());
        assertNull(movement.getNewLocationType());
        assertEquals("Disposal: expired | Method: autoclave | Notes: bin 3", movement.getReason());

        assertEquals("A disposed sample cannot be disposed twice", "SampleItem is already disposed",
                messageOf(() -> sampleStorageService.disposeSampleItem(ASSIGNED_ITEM, "expired", "autoclave", null)));
    }

    // ---- calculateCapacity -----------------------------------------------

    @Test
    public void calculateCapacity_countsTheBoxCapacityAndTheSamplesInTheRack() {
        StorageRack rack = (StorageRack) storageLocationService.get(1000, StorageRack.class);

        CapacityWarning empty = sampleStorageService.calculateCapacity(rack);
        assertEquals(0, empty.getOccupied());
        assertEquals(96, empty.getTotalCapacity());
        assertEquals(0, empty.getPercentage());
        assertFalse(empty.hasWarning());

        sampleStorageService.assignSampleItemWithLocation(UNASSIGNED_ITEM, LOCATION_ID, "box", "A1", null);
        sampleStorageService.assignSampleItemWithLocation(SECOND_UNASSIGNED_ITEM, LOCATION_ID, "box", "A2", null);

        CapacityWarning twoSamples = sampleStorageService.calculateCapacity(rack);
        assertEquals(2, twoSamples.getOccupied());
        assertEquals(96, twoSamples.getTotalCapacity());
        assertEquals(2, twoSamples.getPercentage());
        assertFalse(twoSamples.hasWarning());
    }

    // ---- helpers ---------------------------------------------------------

    private String assignAndReadPath(String sampleItemId, String locationType, String position) {
        return (String) sampleStorageService
                .assignSampleItemWithLocation(sampleItemId, LOCATION_ID, locationType, position, null)
                .get("hierarchicalPath");
    }

    private String messageOf(Runnable call) {
        return assertThrows(LIMSRuntimeException.class, call::run).getMessage();
    }

    private void setQuantity(String sampleItemId, double quantity, double remaining) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE clinlims.sample_item SET quantity = ?, remaining_quantity = ? WHERE id = ?")) {
            statement.setDouble(1, quantity);
            statement.setDouble(2, remaining);
            statement.setInt(3, Integer.parseInt(sampleItemId));
            assertEquals(1, statement.executeUpdate());
        }
    }

    private void setActive(String table, int id, boolean active) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection
                        .prepareStatement("UPDATE clinlims." + table + " SET active = ? WHERE id = ?")) {
            statement.setBoolean(1, active);
            statement.setInt(2, id);
            assertEquals(1, statement.executeUpdate());
        }
    }
}
