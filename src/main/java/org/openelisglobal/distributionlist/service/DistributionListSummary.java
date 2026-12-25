package org.openelisglobal.distributionlist.service;

import java.util.List;
import org.openelisglobal.distributionlist.valueholder.DistributionList;

/**
 * A distribution list as its page shows it: the list, how many of its members
 * are active, and the alert rules that are on and alert it.
 */
public record DistributionListSummary(DistributionList list, long activeMemberCount, List<RuleUse> usedBy) {

    /** An alert rule that alerts the list, named with its test. */
    public record RuleUse(String ruleId, String ruleName, String testId, String testName) {
    }
}
