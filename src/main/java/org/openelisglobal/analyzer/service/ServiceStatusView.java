package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * An instrument's service status with every reason that stands, its required
 * checks and its manual removal (OGC-1015 FR-D4). {@code status} is null for a
 * retired instrument.
 */
public record ServiceStatusView(String analyzerId, String name, boolean retired, String status,
        List<ServiceReasonView> reasons, List<RequiredCheckView> checks, ManualRemovalView manualRemoval) {

    public ServiceStatusView {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
        checks = checks == null ? List.of() : List.copyOf(checks);
    }
}
