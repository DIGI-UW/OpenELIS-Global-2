package org.openelisglobal.storage.controller;

import java.util.Map;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.storage.service.SampleItemStorageStatus;

/**
 * Response-boundary translation of the raw-statusId {@code status} field on a
 * sample map to the spec-compliant enum string. Spec contract:
 * specs/001-sample-storage/contracts/storage-api.json — {@code "status": {
 * "enum": ["active", "disposed", "cancelled", "rejected"] }}.
 */
final class SampleStatusResponse {

    private SampleStatusResponse() {
    }

    // Shared by the listing, the search and the single-item endpoints: the client
    // reads this field to draw the status badge, and a raw status id draws Active.
    static void normalize(Map<String, Object> sample, IStatusService statusService) {
        Object raw = sample.get("status");
        String statusId = raw instanceof String ? (String) raw : null;
        sample.put("status", SampleItemStorageStatus.of(statusId, statusService));
    }
}
