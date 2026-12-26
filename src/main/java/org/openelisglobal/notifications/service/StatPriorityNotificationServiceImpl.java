package org.openelisglobal.notifications.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.valueholder.TestSection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Recipients come from {@link UserService#getActiveUserIdsWithRoleForLabUnit},
 * one lookup per lab unit. The methods are deliberately not transactional: each
 * notice is saved in its own transaction, so one recipient that cannot be told
 * never costs the others theirs, and a failure here never reaches the order or
 * result save that raised it.
 */
@Service
public class StatPriorityNotificationServiceImpl implements StatPriorityNotificationService {

    @Autowired
    private SampleService sampleService;

    @Autowired
    private UserService userService;

    @Autowired
    private AnalysisAnchorService analysisAnchorService;

    @Autowired
    private HeaderNotificationService headerNotificationService;

    @Autowired
    private ResultService resultService;

    @Override
    public void notifyStatOrder(String accessionNumber) {
        if (accessionNumber == null) {
            return;
        }
        Sample sample = sampleService.getSampleByAccessionNumber(accessionNumber);
        if (sample == null || !OrderPriority.STAT.equals(sample.getPriority())) {
            return;
        }
        List<Analysis> analyses = sampleService.getAnalysis(sample);
        if (analyses == null || analyses.isEmpty()) {
            return;
        }
        String prefix = prefix(MessageUtil.getMessage("notification.order.stat",
                AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(accessionNumber)));
        send(prefix,
                entriesByRecipient(analyses, Constants.ROLE_RESULTS, StatPriorityNotificationServiceImpl::testName));
    }

    @Override
    public void notifyStatResults(List<Result> newResults) {
        if (newResults == null || newResults.isEmpty()) {
            return;
        }
        Set<String> newResultIds = newResults.stream().filter(Objects::nonNull).map(Result::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, Analysis> statAnalyses = new LinkedHashMap<>();
        Map<String, Sample> statSamples = new HashMap<>();
        for (Result result : newResults) {
            Analysis analysis = result == null ? null : result.getAnalysis();
            if (analysis == null || analysis.getId() == null || statAnalyses.containsKey(analysis.getId())) {
                continue;
            }
            Sample sample = analysisAnchorService.resolveSample(analysis);
            if (sample == null || !OrderPriority.STAT.equals(sample.getPriority())
                    || hadAResultBefore(analysis, newResultIds)) {
                continue;
            }
            statAnalyses.put(analysis.getId(), analysis);
            statSamples.put(analysis.getId(), sample);
        }
        if (statAnalyses.isEmpty()) {
            return;
        }
        String prefix = prefix(MessageUtil.getMessage("notification.result.stat"));
        send(prefix,
                entriesByRecipient(new ArrayList<>(statAnalyses.values()), Constants.ROLE_VALIDATION,
                        analysis -> AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(
                                statSamples.get(analysis.getId()).getAccessionNumber()) + " - " + testName(analysis)));
    }

    /**
     * Whether the analysis held a result with a value that is not one of this
     * save's new results, so its first result was entered, and announced, earlier.
     */
    private boolean hadAResultBefore(Analysis analysis, Set<String> newResultIds) {
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        return results != null && results.stream()
                .anyMatch(r -> r.getValue() != null && !r.getValue().isBlank() && !newResultIds.contains(r.getId()));
    }

    /**
     * Each recipient's own entries, in the order the analyses came, so a user who
     * works two of the order's lab units sees both and a user who works one sees
     * only that one (issue #4862: entries must never carry over between users).
     */
    private Map<String, List<String>> entriesByRecipient(List<Analysis> analyses, String roleName,
            Function<Analysis, String> entry) {
        Map<String, List<String>> recipientsByUnit = new HashMap<>();
        Map<String, List<String>> entries = new LinkedHashMap<>();
        for (Analysis analysis : analyses) {
            String unitId = labUnitId(analysis);
            if (unitId == null) {
                continue;
            }
            List<String> recipients = recipientsByUnit.computeIfAbsent(unitId,
                    id -> userService.getActiveUserIdsWithRoleForLabUnit(id, roleName));
            for (String userId : recipients) {
                entries.computeIfAbsent(userId, id -> new ArrayList<>()).add(entry.apply(analysis));
            }
        }
        return entries;
    }

    private void send(String prefix, Map<String, List<String>> entries) {
        entries.forEach((userId, userEntries) -> {
            try {
                headerNotificationService.notifyUser(userId, prefix + String.join(", ", userEntries));
            } catch (RuntimeException e) {
                LogEvent.logError("sending a STAT priority notice to user " + userId, e);
            }
        });
    }

    /**
     * The analysis's own lab unit; a reflexed analysis is filed under its parent's
     * unit, which may differ from the unit its test is configured for. Only an
     * analysis with no unit recorded falls back to the test's.
     */
    private static String labUnitId(Analysis analysis) {
        TestSection section = analysis.getTestSection();
        if ((section == null || section.getId() == null) && analysis.getTest() != null) {
            section = analysis.getTest().getTestSection();
        }
        return section == null ? null : section.getId();
    }

    private static String testName(Analysis analysis) {
        return analysis.getTest() == null ? "" : analysis.getTest().getLocalizedName();
    }

    private static String prefix(String message) {
        if (message == null) {
            return "";
        }
        return message.endsWith(" ") ? message : message + " ";
    }
}
