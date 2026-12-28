package org.openelisglobal.shipment.fhir;

import java.util.List;
import java.util.Map;

public record ShipmentImportReport(int imported, List<Failure> failures) {

    public record Failure(String boxId, String messageKey, Map<String, String> messageArgs) {
    }
}
