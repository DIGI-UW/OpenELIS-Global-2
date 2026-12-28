package org.openelisglobal.storage.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.SampleStatus;

public class SampleItemStorageStatusTest {

    private static final Map<SampleStatus, String> STATUS_IDS = Map.of(SampleStatus.Entered, "2", SampleStatus.Disposed,
            "24", SampleStatus.Canceled, "25", SampleStatus.SampleRejected, "26");

    private IStatusService statusService;

    @Before
    public void setUp() {
        statusService = mock(IStatusService.class);
        when(statusService.matches(anyString(), any(SampleStatus.class)))
                .thenAnswer(call -> STATUS_IDS.get((SampleStatus) call.getArgument(1)).equals(call.getArgument(0)));
    }

    @Test
    public void anEnteredItemIsActive() {
        assertEquals("active", SampleItemStorageStatus.of("2", statusService));
    }

    @Test
    public void anItemWithoutAStatusIsActive() {
        assertEquals("active", SampleItemStorageStatus.of(null, statusService));
        assertEquals("active", SampleItemStorageStatus.of("", statusService));
    }

    @Test
    public void aDisposedItemIsDisposed() {
        assertEquals("disposed", SampleItemStorageStatus.of("24", statusService));
    }

    @Test
    public void aRemovedItemIsCancelled() {
        assertEquals("cancelled", SampleItemStorageStatus.of("25", statusService));
    }

    @Test
    public void aRejectedItemIsRejected() {
        assertEquals("rejected", SampleItemStorageStatus.of("26", statusService));
    }

    @Test
    public void filterLabelsMatchTheirOwnStatusOnly() {
        assertEquals(true, SampleItemStorageStatus.matchesFilter("25", "Cancelled", statusService));
        assertEquals(false, SampleItemStorageStatus.matchesFilter("25", "active", statusService));
        assertEquals(true, SampleItemStorageStatus.matchesFilter("2", "active", statusService));
        assertEquals(true, SampleItemStorageStatus.matchesFilter("26", "rejected", statusService));
        assertEquals(true, SampleItemStorageStatus.matchesFilter("25", "25", statusService));
        assertEquals(false, SampleItemStorageStatus.matchesFilter("2", "25", statusService));
    }
}
