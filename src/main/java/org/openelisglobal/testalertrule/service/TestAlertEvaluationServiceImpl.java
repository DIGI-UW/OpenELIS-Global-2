package org.openelisglobal.testalertrule.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.text.StringEscapeUtils;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.alert.valueholder.AlertSeverity;
import org.openelisglobal.alert.valueholder.AlertStatus;
import org.openelisglobal.alert.valueholder.AlertType;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.delivery.service.RecipientAddresses;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.service.sender.AsyncNotificationDispatcher;
import org.openelisglobal.notification.valueholder.EmailNotification;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.RemoteNotification;
import org.openelisglobal.notification.valueholder.SMSNotification;
import org.openelisglobal.notifications.service.HeaderNotificationService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.resultvalidation.util.ValidationSignals;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class TestAlertEvaluationServiceImpl implements TestAlertEvaluationService {

    private static final ObjectMapper CONTEXT_MAPPER = new ObjectMapper();

    @Autowired
    private TestAlertRuleService alertRuleService;

    @Autowired
    private RuleResultScope ruleResultScope;

    @Autowired
    private AlertService alertService;

    @Autowired
    private ResultLimitService resultLimitService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private HeaderNotificationService headerNotificationService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private SampleHumanService sampleHumanService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private AsyncNotificationDispatcher asyncNotificationDispatcher;

    @Autowired
    private TestResultService testResultService;

    @Autowired
    private DictionaryService dictionaryService;

    @Autowired
    private UserRoleService userRoleService;

    @Autowired
    private DistributionListService distributionListService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private UserService userService;

    @Autowired
    private AnalysisAnchorService analysisAnchorService;

    @Override
    @Transactional
    public void evaluateAndDispatch(Result result, String sysUserId) {
        evaluateAndDispatch(result, sysUserId, new HashSet<>());
    }

    @Override
    @Transactional
    public void evaluateAndDispatch(Result result, String sysUserId, Set<String> raised) {
        if (result == null || result.getAnalysis() == null) {
            return;
        }
        Test test = result.getAnalysis().getTest();
        if (test == null) {
            return;
        }
        // the number drives the rules; the critical alert shows what the
        // technologist wrote
        String value = result.getValue();
        boolean critical = isCriticalValue(result, value);
        if (critical) {
            recordCriticalResultAlert(result, test,
                    "D".equals(result.getResultType()) ? answerLabel(result) : result.getEnteredValue());
        }
        List<TestAlertRule> matching = matchingRules(result, test, critical);
        for (TestAlertRule rule : matching) {
            String message = message(rule, test, result);
            if (raised.add(result.getAnalysis().getId() + "|" + alertKey(rule, result, message))) {
                dispatchHeader(rule, message, sysUserId);
            }
        }
        if (matching.stream().anyMatch(rule -> sendsOutsideTheLab(rule, result))
                && isAwaitingValidation(result.getAnalysis())
                && raised.add(awaitingValidationKey(result.getAnalysis().getId()))) {
            alertValidators(result.getAnalysis(), test);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> priorityAlertAnalysisIds(Collection<String> analysisIds) {
        Set<String> priority = new HashSet<>();
        if (analysisIds == null) {
            return priority;
        }
        Map<String, Boolean> testHasOutsideRule = new HashMap<>();
        for (String analysisId : new LinkedHashSet<>(analysisIds)) {
            try {
                Analysis analysis = analysisService.getAnalysisById(analysisId);
                Test test = analysis == null ? null : analysis.getTest();
                if (test == null || !testHasOutsideRule.computeIfAbsent(test.getId(), this::hasOutsideRule)) {
                    continue;
                }
                for (Result result : resultService.getResultsByAnalysis(analysis)) {
                    boolean critical = isCriticalValue(result, result.getValue());
                    if (matchingRules(result, test, critical).stream()
                            .anyMatch(rule -> sendsOutsideTheLab(rule, result))) {
                        priority.add(analysisId);
                        break;
                    }
                }
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
        return priority;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> raisedBeforeSave(Collection<String> analysisIds) {
        Set<String> raised = new HashSet<>();
        if (analysisIds == null) {
            return raised;
        }
        List<String> waiting = new ArrayList<>();
        for (String analysisId : new LinkedHashSet<>(analysisIds)) {
            try {
                Analysis analysis = analysisService.getAnalysisById(analysisId);
                if (analysis != null && isAwaitingValidation(analysis)) {
                    waiting.add(analysisId);
                }
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
        if (!waiting.isEmpty()) {
            priorityAlertAnalysisIds(waiting).forEach(analysisId -> raised.add(awaitingValidationKey(analysisId)));
        }
        return raised;
    }

    private static String awaitingValidationKey(String analysisId) {
        return analysisId + "|awaitingValidation";
    }

    private boolean hasOutsideRule(String testId) {
        List<TestAlertRule> rules = alertRuleService.getByTestId(testId);
        return rules != null && rules.stream()
                .anyMatch(rule -> Boolean.TRUE.equals(rule.getEnabled()) && mayReachOutsideTheLab(rule));
    }

    /**
     * Whether validating a result the rule matches sends a message outside the
     * laboratory: a channel the rule ticks has someone to reach on it, the rule's
     * typed address for that channel, an active member of one of its active lists
     * with an address for it, or the order's clinician (not turned off) or patient
     * with an address for it. The facility counts once it can hold report addresses
     * (FR-B1).
     */
    private boolean sendsOutsideTheLab(TestAlertRule rule, Result result) {
        boolean sms = Boolean.TRUE.equals(rule.getNotifySms());
        boolean email = Boolean.TRUE.equals(rule.getNotifyEmail());
        if (reachesItsTypedAddressesOrLists(rule, sms, email)) {
            return true;
        }
        if (Boolean.TRUE.equals(rule.getNotifyOrderingPhysician())) {
            Provider clinician = orderingClinician(result);
            if (clinician != null && !clinician.wasDeactivated()
                    && ((sms && notBlank(clinicianAddress(clinician, NotificationChannel.SMS)))
                            || (email && notBlank(clinicianAddress(clinician, NotificationChannel.EMAIL))))) {
                return true;
            }
        }
        if (Boolean.TRUE.equals(rule.getNotifyPatient())) {
            Person patient = orderPatient(result);
            return (sms && notBlank(patientPhone(patient))) || (email && notBlank(patientEmail(patient)));
        }
        return false;
    }

    /**
     * {@link #sendsOutsideTheLab(TestAlertRule, Result)} for any result of the
     * test: a rule that messages the clinician or the patient may, whoever they
     * are.
     */
    private boolean mayReachOutsideTheLab(TestAlertRule rule) {
        boolean sms = Boolean.TRUE.equals(rule.getNotifySms());
        boolean email = Boolean.TRUE.equals(rule.getNotifyEmail());
        return reachesItsTypedAddressesOrLists(rule, sms, email)
                || ((sms || email) && (Boolean.TRUE.equals(rule.getNotifyPatient())
                        || Boolean.TRUE.equals(rule.getNotifyOrderingPhysician())));
    }

    private boolean reachesItsTypedAddressesOrLists(TestAlertRule rule, boolean sms, boolean email) {
        if (!sms && !email) {
            return false;
        }
        if ((sms && notBlank(rule.getNotifyCustomPhone())) || (email && notBlank(rule.getNotifyCustomEmail()))) {
            return true;
        }
        return listMembers(rule).stream()
                .anyMatch(member -> (sms && notBlank(member.getPhone())) || (email && notBlank(member.getEmail())));
    }

    /**
     * A result on the validation queue: technically accepted, or technically
     * rejected where the site validates rejected tests too.
     */
    private boolean isAwaitingValidation(Analysis analysis) {
        String statusId = analysis.getStatusId();
        if (statusId == null) {
            return false;
        }
        if (statusId.equals(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance))) {
            return true;
        }
        return ConfigurationProperties.getInstance().isPropertyValueEqual(Property.VALIDATE_REJECTED_TESTS, "true")
                && statusId.equals(statusService.getStatusID(AnalysisStatus.TechnicalRejected));
    }

    /**
     * Tells every validator of the result's lab unit, in-app, that a result whose
     * validation will message people outside the laboratory is waiting for them.
     * The unit is the analysis's own, falling back to its test's.
     */
    private void alertValidators(Analysis analysis, Test test) {
        TestSection section = analysis.getTestSection() != null ? analysis.getTestSection() : test.getTestSection();
        if (section == null || section.getId() == null) {
            return;
        }
        Sample sample = analysisAnchorService.resolveSample(analysis);
        String labNumber = sample == null ? ""
                : AlphanumAccessionValidator.convertAlphaNumLabNumForDisplay(sample.getAccessionNumber());
        String message = MessageUtil.getMessage("message.delivery.alert.awaitingValidation",
                new String[] { testName(test), labNumber });
        for (String userId : userService.getActiveUserIdsWithRoleForLabUnit(section.getId(),
                Constants.ROLE_VALIDATION)) {
            try {
                headerNotificationService.notifyUser(userId, message);
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    @Override
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatchFinalized(ResultsValidatedEvent event) {
        for (Long analysisId : event.analysisIds()) {
            try {
                Analysis analysis = analysisService.get(String.valueOf(analysisId));
                Test test = analysis == null ? null : analysis.getTest();
                if (test == null) {
                    continue;
                }
                Set<String> sent = new HashSet<>();
                for (Result result : resultService.getResultsByAnalysis(analysis)) {
                    boolean critical = isCriticalValue(result, result.getValue());
                    for (TestAlertRule rule : matchingRules(result, test, critical)) {
                        String message = message(rule, test, result);
                        if (sent.add(alertKey(rule, result, message))) {
                            dispatchExternal(rule,
                                    MessageUtil.getMessage("notification.testAlert.subject", testName(test)), message,
                                    result);
                        }
                    }
                }
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    private List<TestAlertRule> matchingRules(Result result, Test test, boolean critical) {
        List<TestAlertRule> matching = new ArrayList<>();
        List<TestAlertRule> rules = alertRuleService.getByTestId(test.getId());
        if (rules == null || rules.isEmpty()) {
            return matching;
        }
        for (TestAlertRule rule : rules) {
            if (!Boolean.TRUE.equals(rule.getEnabled())) {
                continue;
            }
            // The rule names a measurement, not a test: a rule about the numeric
            // Ct Value must not be handed the coded PCR Result recorded beside
            // it, nor the same component's result from another specimen.
            if (!ruleResultScope.matches(result, rule.getComponentId(), rule.getSampleTypeId())) {
                continue;
            }
            if (!matches(rule, result, result.getValue(), critical)) {
                continue;
            }
            matching.add(rule);
        }
        return matching;
    }

    private String testName(Test test) {
        return test.getLocalizedName() != null ? test.getLocalizedName() : test.getName();
    }

    private String message(TestAlertRule rule, Test test, Result result) {
        return MessageUtil.getMessage("notification.testAlert.message", new String[] { rule.getName(), testName(test),
                StringEscapeUtils.unescapeHtml4(resultService.formatResultForDisplay(result, true)) });
    }

    private String answerLabel(Result result) {
        Dictionary answer = dictionaryService.getDictionaryById(result.getValue());
        return answer == null ? result.getValue() : answer.getLocalizedName();
    }

    private boolean matches(TestAlertRule rule, Result result, String value, boolean critical) {
        String trigger = rule.getTriggerType();
        if (trigger == null) {
            return false;
        }
        switch (trigger) {
        case "ALL":
            return true;
        case "SPECIFIC_VALUE":
            return valueMatches(rule.getTriggerValue(), value, result.getResultType());
        case "ABNORMAL":
            return resultService.isAbnormalDictionaryResult(result) || isAbnormalNumericValue(result, value);
        case "CRITICAL":
            return critical;
        default:
            // COMPLIANCE_BREACH needs the S-01 compliance module (OGC-528) and
            // doesn't fire until that lands.
            return false;
        }
    }

    /**
     * Whether the recorded value is the value the rule names.
     *
     * <p>
     * Numeric equality ignores equivalent trailing zeros ("200" and "200.00").
     * Historical results may contain reporting padding; a rule is about the
     * clinical number rather than its text representation.
     *
     * <p>
     * The rule's value may itself be written in scientific notation, the way the
     * result it names is shown on screen, so it is normalized before it is read as
     * a number. The result's side arrives already normalized.
     */
    private boolean valueMatches(String triggerValue, String value, String resultType) {
        if (triggerValue == null || value == null) {
            return false;
        }
        if (triggerValue.equals(value)) {
            return true;
        }
        if (!"N".equals(resultType)) {
            return false;
        }
        try {
            return Double.compare(Double.parseDouble(StringUtil.normalizeScientificNotation(triggerValue.trim())),
                    Double.parseDouble(value.trim())) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * A numeric value outside the reference range of the patient-conditional result
     * limit, judged by the same flag Results Entry and Validation show, so an
     * ABNORMAL rule fires on exactly the results those screens mark abnormal. A
     * critical value is abnormal too; a value outside the valid range is an entry
     * error rather than a finding, and a result with no matching range has no basis
     * to be called abnormal.
     */
    private boolean isAbnormalNumericValue(Result result, String value) {
        if (value == null || value.isBlank() || !"N".equals(result.getResultType())) {
            return false;
        }
        try {
            Analysis analysis = result.getAnalysis();
            Patient patient = sampleHumanService.getPatientForSample(analysis.getSampleItem().getSample());
            ResultLimit limit = resultLimitService.getResultLimitForResult(analysis, result, patient);
            String flag = ValidationSignals.resultFlag(limit, result.getResultType(), value);
            return ValidationSignals.FLAG_ABNORMAL.equals(flag) || ValidationSignals.FLAG_CRITICAL.equals(flag);
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return false;
        }
    }

    /**
     * OGC-1022 (R3) — a numeric value outside the authored critical bounds of the
     * patient-conditional result limit. POSITIVE_INFINITY is the "not authored"
     * sentinel for both bounds, so tests without critical bounds never fire. A
     * coded value is critical when the catalog marks its answer critical.
     */
    private boolean isCriticalValue(Result result, String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            Analysis analysis = result.getAnalysis();
            if ("D".equals(result.getResultType())) {
                String componentId = result.getTestResult() == null ? null : result.getTestResult().getComponentId();
                return testResultService.isCriticalAnswer(analysis.getTest().getId(), componentId, value);
            }
            if (!"N".equals(result.getResultType())) {
                return false;
            }
            double numeric = Double.parseDouble(value);
            Patient patient = sampleHumanService.getPatientForSample(analysis.getSampleItem().getSample());
            ResultLimit limit = resultLimitService.getResultLimitForResult(analysis, result, patient);
            return ValidationSignals.isCritical(limit, numeric);
        } catch (NumberFormatException e) {
            return false;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return false;
        }
    }

    /**
     * Posts the critical value to the Alerts dashboard (FR-A4/L: acknowledgment is
     * a follow-up there and never gates Save). AlertService dedupes an already-open
     * alert for the same analysis into a duplicate-count bump; while nobody has
     * acknowledged it, the alert then shows the latest critical value saved on the
     * analysis. A correction back into the normal range leaves it on that last
     * critical value: closing it is the dashboard's follow-up. An acknowledged
     * alert keeps the value that was acknowledged. Failure to record the alert must
     * never fail the save that triggered it.
     */
    private void recordCriticalResultAlert(Result result, Test test, String value) {
        try {
            Analysis analysis = result.getAnalysis();
            String accession = analysis.getSampleItem().getSample().getAccessionNumber();
            String testName = testName(test);
            String message = testName + " result " + value + " is a critical value (order " + accession + ")";
            Map<String, String> context = new LinkedHashMap<>();
            context.put("accessionNumber", accession);
            context.put("testName", testName);
            context.put("value", value);
            context.put("analysisId", analysis.getId());
            String contextJson = CONTEXT_MAPPER.writeValueAsString(context);
            Alert alert = alertService.createAlert(AlertType.CRITICAL_RESULT, "ANALYSIS",
                    Long.valueOf(analysis.getId()), AlertSeverity.CRITICAL, message, contextJson);
            if (alert != null && alert.getStatus() == AlertStatus.OPEN && !message.equals(alert.getMessage())) {
                alert.setMessage(message);
                alert.setContextData(contextJson);
                alertService.update(alert);
            }
        } catch (JsonProcessingException | RuntimeException e) {
            LogEvent.logError(e);
        }
    }

    /**
     * One alert of a rule about one component's answer: the selections of a
     * multi-select answer share its message, so they raise it once.
     */
    private String alertKey(TestAlertRule rule, Result result, String message) {
        return rule.getId() + "|" + ruleResultScope.componentIdOf(result) + "|" + message;
    }

    /**
     * The role's members and the user who saved the result, each once: the user
     * always sees the alert in-app, and a user in the role sees it a single time.
     */
    private void dispatchHeader(TestAlertRule rule, String message, String sysUserId) {
        Set<String> recipients = new LinkedHashSet<>(roleMembers(rule));
        if (notBlank(sysUserId)) {
            recipients.add(sysUserId);
        }
        for (String userId : recipients) {
            try {
                headerNotificationService.notifyUser(userId, message);
            } catch (RuntimeException e) {
                LogEvent.logError(e);
            }
        }
    }

    private List<String> roleMembers(TestAlertRule rule) {
        if (!notBlank(rule.getNotifyRoleId())) {
            return List.of();
        }
        try {
            Role role = roleService.get(rule.getNotifyRoleId());
            if (role == null || role.getName() == null) {
                return List.of();
            }
            List<String> members = userRoleService.getUserIdsForRole(role.getName());
            return members == null ? List.of() : members;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return List.of();
        }
    }

    /**
     * Sends the rule's message on each channel it ticks: to its typed address, to
     * the active members of its active distribution lists, to the order's clinician
     * and to its patient, the clinician and the patient under their names. An
     * address the typed address, the lists and the clinician share gets one message
     * per channel: the typed address first, then the members in name order, then
     * the clinician, so the first of them with the address is the one the log
     * names. The patient's message is the patient's own (OGC-1506 FR-E2 makes it an
     * instruction), so it is sent whoever else has the address.
     *
     * <p>
     * Skipped is a status, not a silence (FR-A9): a clinician or patient with no
     * address for a ticked channel, and a clinician turned off in Provider
     * Management, get a Skipped row that says why. An order with no provider or no
     * patient has no one to skip. The order's facility is reached once it can hold
     * report addresses (FR-B1); until then the rule's facility tick sends nothing.
     */
    private void dispatchExternal(TestAlertRule rule, String subject, String message, Result result) {
        List<DistributionListMember> listMembers = listMembers(rule);
        Provider clinician = Boolean.TRUE.equals(rule.getNotifyOrderingPhysician()) ? orderingClinician(result) : null;
        String clinicianSkip = clinician != null && clinician.wasDeactivated()
                ? MessageUtil.getMessage("delivery.skip.inactive")
                : null;
        Person patient = Boolean.TRUE.equals(rule.getNotifyPatient()) ? orderPatient(result) : null;
        if (Boolean.TRUE.equals(rule.getNotifySms())) {
            Set<String> phones = new HashSet<>();
            if (notBlank(rule.getNotifyCustomPhone()) && phones.add(phoneKey(rule.getNotifyCustomPhone()))) {
                sendSms(rule, result, rule.getNotifyCustomPhone(), subject, message,
                        NotificationRecipientType.TYPED_ADDRESS, null, null);
            }
            for (DistributionListMember member : listMembers) {
                if (notBlank(member.getPhone()) && phones.add(phoneKey(member.getPhone()))) {
                    sendSms(rule, result, member.getPhone(), subject, message,
                            NotificationRecipientType.DISTRIBUTION_LIST, member.getName(), null);
                }
            }
            if (clinician != null) {
                String phone = clinicianAddress(clinician, NotificationChannel.SMS);
                if (!notBlank(phone) || phones.add(phoneKey(phone))) {
                    sendSms(rule, result, phone, subject, message, NotificationRecipientType.ORDERING_PROVIDER,
                            RecipientAddresses.displayName(clinician.getPerson()), clinicianSkip);
                }
            }
            if (patient != null) {
                sendSms(rule, result, patientPhone(patient), subject, message, NotificationRecipientType.PATIENT,
                        RecipientAddresses.displayName(patient), null);
            }
        }
        if (Boolean.TRUE.equals(rule.getNotifyEmail())) {
            Set<String> emails = new HashSet<>();
            if (notBlank(rule.getNotifyCustomEmail()) && emails.add(addressKey(rule.getNotifyCustomEmail()))) {
                sendEmail(rule, result, rule.getNotifyCustomEmail(), subject, message,
                        NotificationRecipientType.TYPED_ADDRESS, null, null);
            }
            for (DistributionListMember member : listMembers) {
                if (notBlank(member.getEmail()) && emails.add(addressKey(member.getEmail()))) {
                    sendEmail(rule, result, member.getEmail(), subject, message,
                            NotificationRecipientType.DISTRIBUTION_LIST, member.getName(), null);
                }
            }
            if (clinician != null) {
                String email = clinicianAddress(clinician, NotificationChannel.EMAIL);
                if (!notBlank(email) || emails.add(addressKey(email))) {
                    sendEmail(rule, result, email, subject, message, NotificationRecipientType.ORDERING_PROVIDER,
                            RecipientAddresses.displayName(clinician.getPerson()), clinicianSkip);
                }
            }
            if (patient != null) {
                sendEmail(rule, result, patientEmail(patient), subject, message, NotificationRecipientType.PATIENT,
                        RecipientAddresses.displayName(patient), null);
            }
        }
    }

    private void sendSms(TestAlertRule rule, Result result, String phone, String subject, String message,
            NotificationRecipientType recipientType, String recipientName, String skipReason) {
        SMSNotification sms = new SMSNotification();
        sms.setReceiverPhoneNumber(phone);
        sms.setPayload(new AlertNotificationPayload(subject, message));
        dispatch(rule, result, sms, recipientType, recipientName, skipReason);
    }

    private void sendEmail(TestAlertRule rule, Result result, String email, String subject, String message,
            NotificationRecipientType recipientType, String recipientName, String skipReason) {
        EmailNotification mail = new EmailNotification();
        mail.setRecipientEmailAddress(email);
        mail.setPayload(new AlertNotificationPayload(subject, message));
        dispatch(rule, result, mail, recipientType, recipientName, skipReason);
    }

    /**
     * Queued in the delivery outbox under product Alert with the rule's name and
     * the order's lab number; the delivery worker sends and retries it. A blank
     * address or a skip reason writes it as Skipped instead.
     */
    private void dispatch(TestAlertRule rule, Result result, RemoteNotification notification,
            NotificationRecipientType recipientType, String recipientName, String skipReason) {
        String accession = null;
        try {
            accession = result.getAnalysis().getSampleItem().getSample().getAccessionNumber();
        } catch (RuntimeException e) {
            // an alert without an order reference is still queued
        }
        asyncNotificationDispatcher.dispatch(notification, rule.getName(), accession, recipientType, recipientName,
                null, skipReason);
    }

    /**
     * The people the rule's distribution lists reach now: active members of active
     * lists. A rule with no lists asks nothing of the lists.
     */
    private List<DistributionListMember> listMembers(TestAlertRule rule) {
        if (rule.getDistributionListIds() == null || rule.getDistributionListIds().isEmpty()) {
            return List.of();
        }
        try {
            return distributionListService.getActiveRecipients(rule.getDistributionListIds());
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return List.of();
        }
    }

    /** Addresses compared without case or spaces, so one inbox gets one copy. */
    private static String addressKey(String address) {
        return address.replaceAll("\\s", "").toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Phone numbers compared by their digits, since a number may be saved with
     * spaces, dashes or brackets, so one phone gets one text. A value with no
     * digits falls back to the address comparison.
     */
    private static String phoneKey(String phone) {
        String digits = phone.replaceAll("\\D", "");
        return digits.isEmpty() ? addressKey(phone) : digits;
    }

    /** The order's patient, as a person; null when it has none. */
    private Person orderPatient(Result result) {
        try {
            Patient patient = sampleHumanService.getPatientForSample(result.getAnalysis().getSampleItem().getSample());
            return patient != null ? patient.getPerson() : null;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return null;
        }
    }

    /** The patient's mobile number, else their primary phone. */
    private String patientPhone(Person patient) {
        if (patient == null) {
            return null;
        }
        return notBlank(patient.getCellPhone()) ? patient.getCellPhone() : blankToNull(patient.getPrimaryPhone());
    }

    private String patientEmail(Person patient) {
        return patient == null ? null : blankToNull(patient.getEmail());
    }

    /** The order's ordering provider; null when it names none. */
    private Provider orderingClinician(Result result) {
        try {
            return sampleHumanService.getProviderForSample(result.getAnalysis().getSampleItem().getSample());
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return null;
        }
    }

    /**
     * Where the clinician is reached on the channel: the email or phone of the
     * provider's person record (OGC-1506 FR-B6).
     */
    private static String clinicianAddress(Provider clinician, NotificationChannel channel) {
        return RecipientAddresses.providerAddress(clinician.getPerson(), channel);
    }

    private String blankToNull(String value) {
        return notBlank(value) ? value : null;
    }

    private boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
