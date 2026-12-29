package org.openelisglobal.orderentry.service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.service.AnalysisNotificationConfigService;
import org.openelisglobal.notification.service.TestNotificationConfigService;
import org.openelisglobal.notification.valueholder.NotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationConfigOption;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.orderentry.dao.OrderPatientMessageAskedDAO;
import org.openelisglobal.orderentry.dao.OrderPatientMessageDAO;
import org.openelisglobal.orderentry.dao.OrderPatientMessageEventDAO;
import org.openelisglobal.orderentry.form.PatientMessageChoice;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessage;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageAsked;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent.Channel;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderPatientMessageServiceImpl implements OrderPatientMessageService {

    @Autowired
    private OrderPatientMessageDAO messageDAO;

    @Autowired
    private OrderPatientMessageEventDAO eventDAO;

    @Autowired
    private OrderPatientMessageAskedDAO askedDAO;

    @Autowired
    private OrderTests orderTests;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private AnalysisNotificationConfigService analysisNotificationConfigService;

    @Autowired
    private TestNotificationConfigService testNotificationConfigService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private TestService testService;

    @Override
    @Transactional(readOnly = true)
    public List<PatientMessageChoice> choicesFor(String sampleId) {
        if (!GenericValidator.isInt(sampleId)) {
            return new ArrayList<>();
        }
        Integer sample = Integer.valueOf(sampleId);
        List<PatientMessageChoice> choices = new ArrayList<>();
        for (OrderPatientMessage row : messageDAO.forSample(sample)) {
            String testId = String.valueOf(row.getTestId());
            choices.add(new PatientMessageChoice(testId, testName(testId), row.isSms(), row.isEmail(),
                    row.isIncludeResult()));
        }
        return choices.isEmpty() && !isMarked(sample) ? earlierChoices(sampleId) : choices;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean followsBoxes(String sampleId) {
        if (!GenericValidator.isInt(sampleId)) {
            return false;
        }
        Integer sample = Integer.valueOf(sampleId);
        return isMarked(sample) || !messageDAO.forSample(sample).isEmpty();
    }

    private boolean isMarked(Integer sample) {
        return askedDAO.get(sample).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdValuePair> testsAwaitingCollection(String sampleId) {
        List<IdValuePair> tests = new ArrayList<>();
        if (!GenericValidator.isInt(sampleId)) {
            return tests;
        }
        Set<String> analysed = new HashSet<>();
        for (Analysis analysis : analysisService.getAnalysesBySampleId(sampleId)) {
            if (analysis.getTest() != null) {
                analysed.add(analysis.getTest().getId());
            }
        }
        for (String testId : orderTests.requestedTestIdsOf(sampleId)) {
            if (!analysed.contains(testId)) {
                tests.add(new IdValuePair(testId, testName(testId)));
            }
        }
        return tests;
    }

    /**
     * The patient messages an order saved before the boxes existed still sends, as
     * sending reads them: an analysis's own order-entry boxes, else the
     * laboratory's setting for its test. A requested test with no analysis yet
     * follows its laboratory setting. A test is ticked for a channel when any of
     * its analyses is.
     */
    private List<PatientMessageChoice> earlierChoices(String sampleId) {
        Map<String, PatientMessageChoice> byTest = new LinkedHashMap<>();
        for (Analysis analysis : analysisService.getAnalysesBySampleId(sampleId)) {
            if (analysis.getTest() == null) {
                continue;
            }
            String testId = analysis.getTest().getId();
            Optional<? extends NotificationConfig<?>> config = analysisNotificationConfigService
                    .getAnalysisNotificationConfigForAnalysisId(analysis.getId());
            addTicks(byTest, testId, config == null || config.isEmpty() ? laboratorySetting(testId) : config);
        }
        for (String testId : orderTests.testIdsOf(sampleId)) {
            if (!byTest.containsKey(testId)) {
                addTicks(byTest, testId, laboratorySetting(testId));
            }
        }
        return new ArrayList<>(byTest.values());
    }

    private Optional<? extends NotificationConfig<?>> laboratorySetting(String testId) {
        Optional<TestNotificationConfig> setting = testNotificationConfigService
                .getTestNotificationConfigForTestId(testId);
        return setting == null ? Optional.empty() : setting;
    }

    private void addTicks(Map<String, PatientMessageChoice> byTest, String testId,
            Optional<? extends NotificationConfig<?>> config) {
        if (config.isEmpty()) {
            return;
        }
        PatientMessageChoice choice = byTest.computeIfAbsent(testId,
                id -> new PatientMessageChoice(id, testName(id), false, false));
        choice.setSms(choice.isSms() || isActive(config.get().getPatientSMS()));
        choice.setEmail(choice.isEmail() || isActive(config.get().getPatientEmail()));
    }

    private static boolean isActive(NotificationConfigOption option) {
        return option != null && option.getActive();
    }

    @Override
    @Transactional
    public void saveChoices(String sampleId, List<PatientMessageChoice> choices, String sysUserId) {
        if (choices == null || !GenericValidator.isInt(sampleId)) {
            return;
        }
        Integer sample = Integer.valueOf(sampleId);
        Integer user = GenericValidator.isInt(sysUserId) ? Integer.valueOf(sysUserId) : null;
        messageDAO.lockOrder(sample);
        if (!isMarked(sample)) {
            OrderPatientMessageAsked asked = new OrderPatientMessageAsked();
            asked.setId(sample);
            asked.setRecordedById(user);
            asked.setSysUserId(sysUserId);
            askedDAO.insert(asked);
        }
        Set<String> onOrder = orderTests.testIdsOf(sampleId);
        Map<Integer, OrderPatientMessage> stored = new HashMap<>();
        for (OrderPatientMessage row : messageDAO.forSample(sample)) {
            stored.put(row.getTestId(), row);
        }
        Set<Integer> seen = new HashSet<>();
        for (PatientMessageChoice choice : choices) {
            if (choice == null || choice.getTestId() == null || !GenericValidator.isInt(choice.getTestId().trim())) {
                continue;
            }
            String testId = choice.getTestId().trim();
            if (!onOrder.contains(testId)) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "saveChoices",
                        "patient messages for test " + testId + " left out: it is not on order " + sampleId);
                continue;
            }
            Integer test = Integer.valueOf(testId);
            if (!seen.add(test)) {
                continue;
            }
            OrderPatientMessage row = stored.get(test);
            boolean hadSms = row != null && row.isSms();
            boolean hadEmail = row != null && row.isEmail();
            boolean hadResult = row != null && row.isIncludeResult();
            boolean includeResult = keepsIncludeResult(choice, testId);
            if (row != null && hadSms == choice.isSms() && hadEmail == choice.isEmail() && hadResult == includeResult) {
                continue;
            }
            boolean isNew = row == null;
            if (isNew) {
                row = new OrderPatientMessage();
                row.setSampleId(sample);
                row.setTestId(test);
            }
            row.setSms(choice.isSms());
            row.setEmail(choice.isEmail());
            row.setIncludeResult(includeResult);
            row.setRecordedById(user);
            row.setSysUserId(sysUserId);
            if (isNew) {
                messageDAO.insert(row);
            } else {
                messageDAO.update(row);
            }
            if (hadSms != choice.isSms()) {
                record(sample, test, Channel.SMS, choice.isSms(), user, sysUserId);
            }
            if (hadEmail != choice.isEmail()) {
                record(sample, test, Channel.EMAIL, choice.isEmail(), user, sysUserId);
            }
            if (hadResult != includeResult) {
                record(sample, test, Channel.RESULT, includeResult, user, sysUserId);
            }
        }
    }

    /**
     * OGC-1506 FR-F3: "Include the result" holds only beside a ticked box, since it
     * rides on that message, and never for a test the lab sends to patients as a
     * ready notice only (FR-F4).
     */
    private boolean keepsIncludeResult(PatientMessageChoice choice, String testId) {
        return choice.isIncludeResult() && (choice.isSms() || choice.isEmail())
                && !PatientMessages.NOTICE_ONLY.equals(testNotificationConfigService.getPatientMessages(testId));
    }

    private void record(Integer sample, Integer test, Channel channel, boolean ticked, Integer user, String sysUserId) {
        OrderPatientMessageEvent event = new OrderPatientMessageEvent();
        event.setSampleId(sample);
        event.setTestId(test);
        event.setChannel(channel);
        event.setTicked(ticked);
        event.setRecordedById(user);
        event.setSysUserId(sysUserId);
        eventDAO.insert(event);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, PatientMessageChoice> storedChoices(String sampleId) {
        Map<String, PatientMessageChoice> choices = new HashMap<>();
        if (!GenericValidator.isInt(sampleId)) {
            return choices;
        }
        for (OrderPatientMessage row : messageDAO.forSample(Integer.valueOf(sampleId))) {
            String testId = String.valueOf(row.getTestId());
            choices.put(testId,
                    new PatientMessageChoice(testId, null, row.isSms(), row.isEmail(), row.isIncludeResult()));
        }
        return choices;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Set<Channel>> resultChannelsSent(String sampleId) {
        Map<String, Set<Channel>> sent = new HashMap<>();
        if (!GenericValidator.isInt(sampleId)) {
            return sent;
        }
        for (String[] row : messageDAO.resultsSent(Integer.valueOf(sampleId))) {
            sent.computeIfAbsent(row[0], analysisId -> EnumSet.noneOf(Channel.class)).add(Channel.valueOf(row[1]));
        }
        return sent;
    }

    @Override
    @Transactional
    public void recordResultSent(String analysisId, Channel channel) {
        if (!GenericValidator.isInt(analysisId) || (channel != Channel.SMS && channel != Channel.EMAIL)) {
            return;
        }
        messageDAO.recordResultSent(Integer.valueOf(analysisId), channel.name());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditTrailItem> auditTrailItems(String sampleId) {
        List<AuditTrailItem> items = new ArrayList<>();
        if (!GenericValidator.isInt(sampleId)) {
            return items;
        }
        Map<Integer, String> users = new HashMap<>();
        for (OrderPatientMessageEvent event : eventDAO.forSample(Integer.valueOf(sampleId))) {
            String test = testName(String.valueOf(event.getTestId()));
            boolean includeResult = Channel.RESULT.equals(event.getChannel());
            String channel = includeResult ? ""
                    : MessageUtil.getMessage(
                            Channel.SMS.equals(event.getChannel()) ? "auditTrail.patientMessages.channel.sms"
                                    : "auditTrail.patientMessages.channel.email");
            AuditTrailItem item = new AuditTrailItem();
            item.setTimeStamp(event.getLastupdated());
            item.setDate(DateUtil.convertTimestampToStringDate(event.getLastupdated()));
            item.setTime(DateUtil.convertTimestampToStringTime(event.getLastupdated()));
            item.setAction("I");
            item.setUser(users.computeIfAbsent(event.getRecordedById(), this::userName));
            item.setItem(MessageUtil.getMessage(
                    includeResult ? "auditTrail.patientMessages.includeResult" : "auditTrail.patientMessages"));
            item.setAttribute(MessageUtil.getMessage(
                    event.isTicked() ? "auditTrail.patientMessages.ticked" : "auditTrail.patientMessages.unticked"));
            item.setIdentifier(test);
            item.setNewValue(channel);
            item.setClassName("patientMessageAudit");
            item.setReferencedId(String.valueOf(event.getId()));
            items.add(item);
        }
        return items;
    }

    private String userName(Integer userId) {
        if (userId == null) {
            return "";
        }
        SystemUser user = systemUserService.getUserById(String.valueOf(userId));
        return user == null ? "" : user.getDisplayName();
    }

    /** The test's name in the user's language, else its description. */
    private String testName(String testId) {
        Optional<Test> test = testService.getMatch("id", testId);
        return test.map(Test::getName).orElse("");
    }
}
