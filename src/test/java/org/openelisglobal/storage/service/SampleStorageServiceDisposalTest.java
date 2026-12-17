package org.openelisglobal.storage.service;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.sampleitem.dao.SampleItemDAO;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.storage.dao.SampleStorageAssignmentDAO;
import org.openelisglobal.storage.dao.SampleStorageMovementDAO;
import org.openelisglobal.storage.valueholder.*;

/**
 * Unit tests for SampleStorageService disposal functionality (OGC-73) Tests
 * that disposal correctly sets numeric status ID and clears storage assignment
 */
@RunWith(MockitoJUnitRunner.class)
public class SampleStorageServiceDisposalTest {

    @Mock
    private SampleItemDAO sampleItemDAO;

    @Mock
    private SampleStorageAssignmentDAO sampleStorageAssignmentDAO;

    @Mock
    private SampleStorageMovementDAO sampleStorageMovementDAO;

    @Mock
    private StorageLocationService storageLocationService;

    @Mock
    private IStatusService statusService;

    @Mock
    private org.openelisglobal.sample.service.SampleService sampleService;

    @Mock
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItemService;

    @Mock
    private org.openelisglobal.systemuser.service.SystemUserService systemUserService;

    @Mock
    private UserContextHolder userContextHolder;

    @InjectMocks
    private SampleStorageServiceImpl sampleStorageService;

    private SampleItem testSampleItem;
    private SampleStorageAssignment testAssignment;
    private StorageDevice testDevice;
    private StorageRoom testRoom;
    private static final String DISPOSED_STATUS_ID = "24";
    private static final String TEST_ACCESSION_NUMBER = "ACC-2024-001";
    private static final String TEST_SAMPLE_ITEM_ID = "123";
    private static final String TEST_SYS_USER_ID = "42";

    @Before
    public void setUp() {
        // Create test hierarchy
        testRoom = new StorageRoom();
        testRoom.setId(1);
        testRoom.setCode("MAIN");
        testRoom.setName("Main Laboratory");
        testRoom.setActive(true);

        testDevice = new StorageDevice();
        testDevice.setId(10);
        testDevice.setCode("FRZ01");
        testDevice.setName("Freezer Unit 1");
        testDevice.setTypeEnum(StorageDevice.DeviceType.FREEZER);
        testDevice.setParentRoom(testRoom);
        testDevice.setActive(true);

        testSampleItem = new SampleItem();
        testSampleItem.setId(TEST_SAMPLE_ITEM_ID);
        testSampleItem.setStatusId("1"); // Active status
        testSampleItem.setExternalId(TEST_ACCESSION_NUMBER); // Use accession number as external ID for lookup

        testAssignment = new SampleStorageAssignment();
        testAssignment.setId(1);
        testAssignment.setSampleItem(testSampleItem);
        testAssignment.setLocationId(10);
        testAssignment.setLocationType("device");
        testAssignment.setPositionCoordinate("A1");

        // Mock StatusService - use lenient for common stubs that may not be used in all
        // tests
        lenient().when(statusService.getStatusID(SampleStatus.Disposed)).thenReturn(DISPOSED_STATUS_ID);
        // Default: non-disposed statuses don't match Disposed status
        lenient().when(statusService.matches(anyString(), eq(SampleStatus.Disposed))).thenReturn(false);

        // Mock external ID lookup for resolveSampleItem (ID lookup has been removed)
        lenient().when(sampleItemService.getSampleItemsByExternalID(TEST_ACCESSION_NUMBER))
                .thenReturn(java.util.Collections.singletonList(testSampleItem));
        lenient().when(userContextHolder.requireSysUserId()).thenReturn(TEST_SYS_USER_ID);
        lenient().when(sampleItemService.getStoredCopy(TEST_SAMPLE_ITEM_ID)).thenAnswer(invocation -> {
            SampleItem storedState = new SampleItem();
            storedState.setStatusId(testSampleItem.getStatusId());
            storedState.setRemainingQuantity(testSampleItem.getRemainingQuantity());
            return storedState;
        });
    }

    private SampleItem verifyAuditedUpdateAgainstStoredState() {
        org.mockito.ArgumentCaptor<SampleItem> storedState = org.mockito.ArgumentCaptor.forClass(SampleItem.class);
        verify(sampleItemService).updateAgainst(eq(testSampleItem), storedState.capture());
        verify(sampleItemService, never()).update(any(SampleItem.class));
        verify(sampleItemDAO, never()).update(any(SampleItem.class));
        return storedState.getValue();
    }

    @Test
    public void getSampleItemLocation_namesARemovedItemCancelled() {
        testSampleItem.setStatusId("25");
        when(sampleItemDAO.get(TEST_SAMPLE_ITEM_ID)).thenReturn(java.util.Optional.of(testSampleItem));
        when(statusService.matches("25", SampleStatus.Canceled)).thenReturn(true);

        assertEquals("cancelled", sampleStorageService.getSampleItemLocation(TEST_SAMPLE_ITEM_ID).get("status"));
    }

    @Test
    public void testDisposeSampleItem_SetsCorrectNumericStatusId() {
        // Arrange - external ID lookup is mocked in setUp()
        when(sampleStorageAssignmentDAO.findBySampleItemId(TEST_SAMPLE_ITEM_ID)).thenReturn(null);
        // No movement record created when there's no previous assignment (no previous location)

        // Act
        Map<String, Object> result = sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave",
                "Test disposal");

        // Assert
        SampleItem storedState = verifyAuditedUpdateAgainstStoredState();
        assertEquals("the audit must diff against the status before disposal", "1", storedState.getStatusId());
        assertEquals("Status ID should be set to disposed status ID", DISPOSED_STATUS_ID, testSampleItem.getStatusId());
        assertEquals("sysUserId must be stamped on the item for audit emit", TEST_SYS_USER_ID,
                testSampleItem.getSysUserId());
        assertEquals(TEST_SAMPLE_ITEM_ID, result.get("sampleItemId"));
        assertEquals("disposed", result.get("status"));
        // Verify no movement record was created (no previous location to track)
        verify(sampleStorageMovementDAO, never()).insert(any(SampleStorageMovement.class));
    }

    @Test
    public void testDisposeSampleItem_ClearsStorageAssignment() {
        // Arrange - external ID lookup is mocked in setUp()
        when(sampleStorageAssignmentDAO.findBySampleItemId(TEST_SAMPLE_ITEM_ID)).thenReturn(testAssignment);
        when(storageLocationService.get(10, StorageDevice.class)).thenReturn(testDevice);
        when(sampleStorageMovementDAO.insert(any(SampleStorageMovement.class))).thenReturn(1);

        // Act
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave", null);

        // Assert - Assignment updated with null location (not deleted) for audit trail
        verify(sampleStorageAssignmentDAO).update(testAssignment);
        verify(sampleStorageAssignmentDAO, never()).delete(any(SampleStorageAssignment.class));

        assertNull("Location ID should be null", testAssignment.getLocationId());
        assertNull("Location Type should be null", testAssignment.getLocationType());
        assertNull("Position Coordinate should be null", testAssignment.getPositionCoordinate());

        verifyAuditedUpdateAgainstStoredState();
    }

    @Test
    public void testDisposeSampleItem_CreatesMovementAuditRecord() {
        // Arrange - external ID lookup is mocked in setUp()
        when(sampleStorageAssignmentDAO.findBySampleItemId(TEST_SAMPLE_ITEM_ID)).thenReturn(testAssignment);
        when(storageLocationService.get(10, StorageDevice.class)).thenReturn(testDevice);
        when(sampleStorageMovementDAO.insert(any(SampleStorageMovement.class))).thenReturn(1);

        // Act
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave", "Test notes");

        // Assert
        verify(sampleStorageMovementDAO).insert(any(SampleStorageMovement.class));
    }

    @Test(expected = LIMSRuntimeException.class)
    public void testDisposeSampleItem_AlreadyDisposed_ThrowsException() {
        // Arrange - external ID lookup is mocked in setUp()
        testSampleItem.setStatusId(DISPOSED_STATUS_ID);
        // Override the blanket false mock - this specific mock takes precedence
        when(statusService.matches(DISPOSED_STATUS_ID, SampleStatus.Disposed)).thenReturn(true);

        // Act - should throw LIMSRuntimeException because sample is already disposed
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave", null);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void testDisposeSampleItem_InvalidSampleId_ThrowsException() {
        // Arrange - mock external ID lookup to return empty list (not found)
        when(sampleItemService.getSampleItemsByExternalID("invalid-id")).thenReturn(java.util.Collections.emptyList());

        // Act
        sampleStorageService.disposeSampleItem("invalid-id", "expired", "autoclave", null);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void testDisposeSampleItem_MissingReason_ThrowsException() {
        // Act
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, null, "autoclave", null);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void testDisposeSampleItem_MissingMethod_ThrowsException() {
        // Act
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", null, null);
    }

    /**
     * OGC-738b: disposal must stamp the acting user's id on the storage-movement
     * row instead of the previous hardcoded "system user" (id=1).
     */
    @Test
    public void testDisposeSampleItem_MovementUsesActualSysUserId() {
        when(sampleStorageAssignmentDAO.findBySampleItemId(TEST_SAMPLE_ITEM_ID)).thenReturn(testAssignment);
        when(storageLocationService.get(10, StorageDevice.class)).thenReturn(testDevice);
        when(sampleStorageMovementDAO.insert(any(SampleStorageMovement.class))).thenReturn(1);

        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave", "Test notes");

        org.mockito.ArgumentCaptor<SampleStorageMovement> captor = org.mockito.ArgumentCaptor
                .forClass(SampleStorageMovement.class);
        verify(sampleStorageMovementDAO).insert(captor.capture());
        assertEquals("movedByUserId must be the acting sysUserId, not hardcoded 1", Integer.valueOf(TEST_SYS_USER_ID),
                captor.getValue().getMovedByUserId());
    }

    @Test
    public void testDisposeSampleItem_BlankNotesLeaveNoNotesLabelInMovementReason() {
        when(sampleStorageAssignmentDAO.findBySampleItemId(TEST_SAMPLE_ITEM_ID)).thenReturn(testAssignment);
        when(storageLocationService.get(10, StorageDevice.class)).thenReturn(testDevice);
        when(sampleStorageMovementDAO.insert(any(SampleStorageMovement.class))).thenReturn(1);

        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "contaminated", "autoclave", " ");

        org.mockito.ArgumentCaptor<SampleStorageMovement> captor = org.mockito.ArgumentCaptor
                .forClass(SampleStorageMovement.class);
        verify(sampleStorageMovementDAO).insert(captor.capture());
        assertEquals("Disposal: contaminated | Method: autoclave", captor.getValue().getReason());
    }

    /**
     * OGC-738b: no authenticated user context is a programming/security error —
     * UserContextHolder.requireSysUserId() fails loudly rather than silently
     * stamping the system user.
     */
    @Test(expected = LIMSRuntimeException.class)
    public void testDisposeSampleItem_NoUserContext_ThrowsException() {
        when(userContextHolder.requireSysUserId())
                .thenThrow(new LIMSRuntimeException("No user context available"));
        sampleStorageService.disposeSampleItem(TEST_ACCESSION_NUMBER, "expired", "autoclave", null);
    }

    /**
     * OGC-1026 (R7, D13) — partial use decrements the remaining quantity through
     * the audit-emitting service path; exhaustion is remaining == 0, not a status.
     */
    @Test
    public void recordSampleUsage_partialUse_decrementsRemaining() {
        testSampleItem.setRemainingQuantity(new java.math.BigDecimal("3.5"));

        Map<String, Object> result = sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER,
                new java.math.BigDecimal("1.0"), false, TEST_SYS_USER_ID);

        SampleItem storedState = verifyAuditedUpdateAgainstStoredState();
        assertEquals("the audit must diff against the quantity before use", 0,
                storedState.getRemainingQuantity().compareTo(new java.math.BigDecimal("3.5")));
        assertEquals("sysUserId must be stamped for audit emit", TEST_SYS_USER_ID, testSampleItem.getSysUserId());
        assertEquals(0, testSampleItem.getRemainingQuantity().compareTo(new java.math.BigDecimal("2.5")));
        assertEquals(Boolean.FALSE, result.get("exhausted"));
    }

    /** Legacy samples fall back to the initial quantity as the baseline. */
    @Test
    public void recordSampleUsage_legacyNullRemaining_baselinesOnQuantity() {
        testSampleItem.setRemainingQuantity(null);
        testSampleItem.setQuantity(5.0);

        sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, new java.math.BigDecimal("2"), false,
                TEST_SYS_USER_ID);

        assertEquals(0, testSampleItem.getRemainingQuantity().compareTo(new java.math.BigDecimal("3")));
    }

    /** Mark used up zeroes the remaining quantity without needing an amount. */
    @Test
    public void recordSampleUsage_markUsedUp_zeroesRemaining() {
        testSampleItem.setRemainingQuantity(new java.math.BigDecimal("3.5"));

        Map<String, Object> result = sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, null, true,
                TEST_SYS_USER_ID);

        verifyAuditedUpdateAgainstStoredState();
        assertEquals(0, testSampleItem.getRemainingQuantity().compareTo(java.math.BigDecimal.ZERO));
        assertEquals(Boolean.TRUE, result.get("exhausted"));
    }

    @Test(expected = LIMSRuntimeException.class)
    public void recordSampleUsage_nonPositiveAmount_throws() {
        testSampleItem.setRemainingQuantity(new java.math.BigDecimal("3.5"));
        sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, java.math.BigDecimal.ZERO, false,
                TEST_SYS_USER_ID);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void recordSampleUsage_noQuantityTracked_throwsUnlessMarkUsedUp() {
        testSampleItem.setRemainingQuantity(null);
        testSampleItem.setQuantity(null);
        sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, new java.math.BigDecimal("1"), false,
                TEST_SYS_USER_ID);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void recordSampleUsage_alreadyDisposed_throws() {
        testSampleItem.setStatusId(DISPOSED_STATUS_ID);
        when(statusService.matches(DISPOSED_STATUS_ID, SampleStatus.Disposed)).thenReturn(true);
        sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, null, true, TEST_SYS_USER_ID);
    }

    @Test(expected = LIMSRuntimeException.class)
    public void recordSampleUsage_missingSysUserId_throws() {
        sampleStorageService.recordSampleUsage(TEST_ACCESSION_NUMBER, null, true, null);
    }
}
