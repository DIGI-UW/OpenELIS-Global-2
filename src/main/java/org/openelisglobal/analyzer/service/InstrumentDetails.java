package org.openelisglobal.analyzer.service;

import java.util.List;

/**
 * An instrument as the register describes it. {@code serviceStatus} is null for
 * a retired instrument.
 */
public record InstrumentDetails(String analyzerId, String name, boolean sendsResults, String kindId, String kindCode,
        String kindLabel, String makeModel, String serialNumber, String assetTag, String location,
        List<String> labUnitIds, List<String> usedForTestIds, String status, InstrumentServiceStatus serviceStatus) {

    public InstrumentDetails {
        labUnitIds = labUnitIds == null ? List.of() : List.copyOf(labUnitIds);
        usedForTestIds = usedForTestIds == null ? List.of() : List.copyOf(usedForTestIds);
    }
}
