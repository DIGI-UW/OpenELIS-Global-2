package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * An instrument as the register describes it. Its service status is not part of
 * the description: InstrumentServiceStatusService works it out.
 */
public record InstrumentDetails(String analyzerId, String name, boolean sendsResults, String kindId, String kindCode,
        String kindLabel, String makeModel, String serialNumber, String assetTag, String location,
        List<String> labUnitIds, List<String> usedForTestIds, String status) {

    public InstrumentDetails {
        labUnitIds = labUnitIds == null ? List.of() : List.copyOf(labUnitIds);
        usedForTestIds = usedForTestIds == null ? List.of() : List.copyOf(usedForTestIds);
    }
}
