package org.openelisglobal.analyzer.service;

import java.util.List;

public interface AnalyzerDeliveryIssueService {

    record Inbox(List<AnalyzerDeliveryIssue> rows, List<String> unavailableBridgeIds) {
    }

    Inbox getOpenIssues();

    void retry(String outboxEntryId, String actor);

    void dismiss(String outboxEntryId, String actor);
}
