package org.openelisglobal.testreflex.service;

import java.util.Map;

/**
 * A reflex rule that cannot be saved as configured. The message key and its
 * arguments are returned to the editor so it can explain which rule or field
 * needs attention.
 */
public class ReflexRuleViolation extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String messageKey;
    private final Map<String, String> messageArgs;

    public ReflexRuleViolation(String messageKey, Map<String, String> messageArgs) {
        super(messageKey + " " + messageArgs);
        this.messageKey = messageKey;
        this.messageArgs = messageArgs;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public Map<String, String> getMessageArgs() {
        return messageArgs;
    }
}

