package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * An instrument the Maintenance page can scope to or log an event for. A
 * retired one keeps its history but takes no new event.
 * {@code certificateTypeIds} are the event types its active certificate-based
 * checks are due by: a Completed event of one of them needs a certificate
 * number and a Valid until date.
 */
public record MaintenanceInstrumentOption(String id, String name, String kindLabel, boolean retired,
        List<String> certificateTypeIds) {

    public MaintenanceInstrumentOption {
        certificateTypeIds = certificateTypeIds == null ? List.of() : List.copyOf(certificateTypeIds);
    }
}
