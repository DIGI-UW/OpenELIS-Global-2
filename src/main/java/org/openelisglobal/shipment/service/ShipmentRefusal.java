package org.openelisglobal.shipment.service;

import java.util.LinkedHashMap;
import java.util.Map;

public class ShipmentRefusal extends IllegalStateException {

    private final String messageKey;
    private final Map<String, String> messageArgs;

    public ShipmentRefusal(String message, String messageKey, Map<String, String> messageArgs) {
        super(message);
        this.messageKey = messageKey;
        this.messageArgs = messageArgs;
    }

    public String messageKey() {
        return messageKey;
    }

    public Map<String, String> messageArgs() {
        return messageArgs;
    }

    public Map<String, Object> body() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", getMessage());
        body.put("messageKey", messageKey);
        body.put("messageArgs", messageArgs);
        return body;
    }
}
