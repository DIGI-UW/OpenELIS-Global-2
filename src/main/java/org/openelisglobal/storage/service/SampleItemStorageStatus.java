package org.openelisglobal.storage.service;

import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.SampleStatus;

/**
 * The storage pages' name for a sample item's status. Storage lists, searches,
 * filters and counts items by these names, so a removed or rejected item is not
 * shown or counted as active. Contract:
 * specs/001-sample-storage/contracts/storage-api.json.
 */
public final class SampleItemStorageStatus {

    public static final String ACTIVE = "active";
    public static final String DISPOSED = "disposed";
    public static final String CANCELLED = "cancelled";
    public static final String REJECTED = "rejected";

    private SampleItemStorageStatus() {
    }

    public static String of(String statusId, IStatusService statusService) {
        if (statusId == null || statusId.isEmpty()) {
            return ACTIVE;
        }
        if (statusService.matches(statusId, SampleStatus.Disposed)) {
            return DISPOSED;
        }
        if (statusService.matches(statusId, SampleStatus.Canceled)) {
            return CANCELLED;
        }
        if (statusService.matches(statusId, SampleStatus.SampleRejected)) {
            return REJECTED;
        }
        return ACTIVE;
    }

    /**
     * A filter is either one of the names above, matched on the item's name, or a
     * raw status id, matched on the id.
     */
    public static boolean matchesFilter(String statusId, String filter, IStatusService statusService) {
        String name = filter.trim().toLowerCase();
        if (ACTIVE.equals(name) || DISPOSED.equals(name) || CANCELLED.equals(name) || REJECTED.equals(name)) {
            return name.equals(of(statusId, statusService));
        }
        return filter.trim().equals(statusId);
    }
}
