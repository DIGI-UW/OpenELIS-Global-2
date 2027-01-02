package org.openelisglobal.testalertrule.service;

import java.util.Set;
import org.openelisglobal.notification.valueholder.NotificationChannel;

/**
 * OGC-1506 FR-F6: an alert rule's instruction to the patient about a result, as
 * the rule would send it: the rule's id and name, the instruction as typed
 * without its outer spaces, and the channels the rule sends on.
 */
public record PatientInstruction(String ruleId, String ruleName, String text, Set<NotificationChannel> channels) {
}
