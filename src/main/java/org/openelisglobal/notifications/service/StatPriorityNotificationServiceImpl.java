package org.openelisglobal.notifications.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.internationalization.MessageUtil;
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
    public void notifyStatResults(List<Analysis> newResultAnalyses) {
        if (newResultAnalyses == null || newResultAnalyses.isEmpty()) {
            return;
        }
        Map<Analysis, Sample> statSamples = new LinkedHashMap<>();
        for (Analysis analysis : newResultAnalyses) {
            Sample sample = analysis == null ? null : analysisAnchorService.resolveSample(analysis);
            if (sample != null && OrderPriority.STAT.equals(sample.getPriority())) {
                statSamples.put(analysis, sample);
            }
        }
        if (statSamples.isEmpty()) {
            return;
        }
        String prefix = prefix(MessageUtil.getMessage("notification.result.stat"));
        send(prefix,
                entriesByRecipient(new ArrayList<>(statSamples.keySet()), Constants.ROLE_VALIDATION,
                        analysis -> AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(
                                statSamples.get(analysis).getAccessionNumber()) + " - " + testName(analysis)));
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
