package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.log.LogEvent;
import org.springframework.stereotype.Service;

@Service
public class AnalyzerDeliveryIssueServiceImpl implements AnalyzerDeliveryIssueService {

    private static final String DEAD_LETTERED = "DMQ";
    private static final String RETRYING = "RETRYING";

    private final BridgeOutboxClient outboxClient;
    private final AnalyzerService analyzerService;
    private final AnalyzerDeliveryActionService deliveryActionService;
    private final AnalyzerBridgePairingService pairingService;

    public AnalyzerDeliveryIssueServiceImpl(BridgeOutboxClient outboxClient, AnalyzerService analyzerService,
            AnalyzerDeliveryActionService deliveryActionService, AnalyzerBridgePairingService pairingService) {
        this.pairingService = pairingService;
        this.outboxClient = outboxClient;
        this.analyzerService = analyzerService;
        this.deliveryActionService = deliveryActionService;
    }

    @Override
    public Inbox getOpenIssues() {
        List<Analyzer> analyzers = analyzerService.getAllWithMapping();
        List<AnalyzerDeliveryIssue> issues = new ArrayList<>();
        List<String> unavailable = new ArrayList<>();
        var remotes = pairingService.remotes();
        try {
            issues.addAll(read(outboxClient, null, null, analyzers));
        } catch (BridgeAnalyzerConnectionException failure) {
            if (remotes.isEmpty())
                throw failure;
            if (!BridgeOutboxClient.NOT_CONFIGURED.equals(failure.messageKey())) {
                unavailable.add("default");
            }
        }
        for (var bridge : remotes) {
            try {
                issues.addAll(read(outboxClient.remote(bridge.id()), bridge.id(), bridge.name(), analyzers));
            } catch (BridgeAnalyzerConnectionException failure) {
                unavailable.add(bridge.id());
            }
        }
        return new Inbox(issues, unavailable);
    }

    private List<AnalyzerDeliveryIssue> read(BridgeOutboxClient client, String bridgeId, String name,
            List<Analyzer> analyzers) {
        Map<String, Analyzer> byConnection = analyzers.stream()
                .filter(analyzer -> java.util.Objects.equals(analyzer.getBridgeId(), bridgeId)
                        && analyzer.getBridgeConnectionId() != null)
                .collect(
                        Collectors.toMap(Analyzer::getBridgeConnectionId, Function.identity(), (first, next) -> first));
        Map<String, AnalyzerDeliveryIssue> issues = new LinkedHashMap<>();
        for (String state : List.of(DEAD_LETTERED, RETRYING, "RECEIVED", "PENDING")) {
            for (JsonNode row : client.list(state)) {
                String id = text(row, "id");
                if (id == null || !id.matches("[A-Za-z0-9_:-]+")) {
                    throw new BridgeAnalyzerConnectionException("analyzer.deliveryIssues.error.bridgeInvalidResponse");
                }
                // A receipt may move between states during the scan. Its ID is local to this
                // Bridge.
                issues.put(id, toIssue(row, byConnection, bridgeId == null ? id : bridgeId + "~" + id, bridgeId, name));
            }
        }
        return List.copyOf(issues.values());
    }

    private record Entry(BridgeOutboxClient client, String bridgeId, String id) {
    }

    private Entry entry(String key) {
        int separator = key.indexOf('~');
        if (separator < 0)
            return new Entry(outboxClient, null, key);
        String bridgeId = key.substring(0, separator);
        String id = key.substring(separator + 1);
        if (!bridgeId.matches("[1-9][0-9]{0,9}") || !id.matches("[A-Za-z0-9_:-]+")) {
            throw new IllegalArgumentException("Invalid delivery ID");
        }
        return new Entry(outboxClient.remote(bridgeId), bridgeId, id);
    }

    @Override
    public void retry(String outboxEntryId, String actor) {
        Entry entry = entry(outboxEntryId);
        entry.client().retry(entry.id());
        LogEvent.logInfo(getClass().getSimpleName(), "retry",
                "Analyzer delivery " + outboxEntryId + " retry requested by user " + actor);
        // The Bridge records only OpenELIS's service account, so the person who asked
        // is recorded here.
        deliveryActionService.retain(outboxEntryId, AnalyzerDeliveryActionService.RETRY, resolveAnalyzerId(entry),
                actor);
    }

    @Override
    public void dismiss(String outboxEntryId, String actor) {
        Entry entry = entry(outboxEntryId);
        entry.client().dismiss(entry.id());
        LogEvent.logInfo(getClass().getSimpleName(), "dismiss",
                "Analyzer delivery " + outboxEntryId + " dismissed by user " + actor);
        deliveryActionService.retain(outboxEntryId, AnalyzerDeliveryActionService.DISMISS, resolveAnalyzerId(entry),
                actor);
    }

    /**
     * The Bridge action endpoints do not echo the entry, so the analyzer is read
     * from the entry itself once the Bridge has accepted the action. Attribution of
     * the actor does not depend on this, so a failed lookup leaves the analyzer
     * unresolved rather than losing the record.
     */
    private String resolveAnalyzerId(Entry entry) {
        try {
            String connectionId = text(entry.client().get(entry.id()), "connectionId");
            return connectionId == null ? null
                    : analyzerService.findByBridgeConnectionId(connectionId)
                            .filter(a -> java.util.Objects.equals(entry.bridgeId(), a.getBridgeId()))
                            .map(Analyzer::getId).orElse(null);
        } catch (RuntimeException exception) {
            LogEvent.logWarn(getClass().getSimpleName(), "resolveAnalyzerId",
                    "Cannot resolve the analyzer for delivery " + entry.id() + ": " + exception.getMessage());
        }
        return null;
    }

    private static AnalyzerDeliveryIssue toIssue(JsonNode row, Map<String, Analyzer> byConnection, String id,
            String bridgeId, String bridgeName) {
        String connectionId = text(row, "connectionId");
        Analyzer analyzer = connectionId == null ? null : byConnection.get(connectionId);
        String state = text(row, "state");
        return new AnalyzerDeliveryIssue(id, state, analyzer == null ? null : analyzer.getId(),
                analyzer == null ? null : analyzer.getName(), connectionId, text(row, "sourceId"), text(row, "sender"),
                text(row, "protocol"), text(row, "accession"), row.path("attempts").asInt(0), text(row, "receivedAt"),
                text(row, "failureReason"),
                row.path("lastHttpStatus").isNumber() ? row.path("lastHttpStatus").asInt() : null,
                text(row, "lastError"), DEAD_LETTERED.equals(state),
                row.path("listenerPort").isIntegralNumber() ? row.path("listenerPort").asInt() : null,
                text(row, "transport"), bridgeId, bridgeName);
    }

    private static String text(JsonNode row, String field) {
        JsonNode value = row.path(field);
        return value.isNull() || value.isMissingNode() || value.asText().isBlank() ? null : value.asText();
    }
}
