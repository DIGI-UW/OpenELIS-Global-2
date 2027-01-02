package org.openelisglobal.testalertrule.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.delivery.service.DeliveryRecipient;
import org.openelisglobal.delivery.service.DeliverySettingsService;
import org.openelisglobal.delivery.service.RecipientAddresses;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.service.DefaultPayloadTemplates;
import org.openelisglobal.notification.service.TestNotificationService;
import org.openelisglobal.notification.service.sender.AsyncNotificationDispatcher;
import org.openelisglobal.notification.valueholder.EmailNotification;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.RemoteNotification;
import org.openelisglobal.notification.valueholder.SMSNotification;
import org.openelisglobal.notifications.service.HeaderNotificationService;
import org.openelisglobal.organization.valueholder.Organization;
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
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testalertrule.valueholder.TestAlertRule;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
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

    @Lazy
    @Autowired
    private SampleService sampleService;

    @Autowired
    private DeliverySettingsService deliverySettingsService;

    @Lazy
    @Autowired
    private TestNotificationService testNotificationService;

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
     * with an address for it, or the order's clinician (not turned off), active
     * facility (by its report addresses, FR-B1) or patient with an address for it,
     * the patient only when the rule has an instruction for them (FR-E2).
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
        if (Boolean.TRUE.equals(rule.getNotifyReferringFacility())) {
            OrderFacility facility = orderFacility(result);
            if (facility != null && facility.active()
                    && ((sms && notBlank(RecipientAddresses.facilityPhone(facility.facility())))
                            || (email && !facility.emails().isEmpty()))) {
                return true;
            }
        }
        if (Boolean.TRUE.equals(rule.getNotifyPatient()) && notBlank(rule.getPatientInstruction())) {
            Patient patient = orderPatient(result);
            Person person = patient == null ? null : patient.getPerson();
            return (sms && notBlank(RecipientAddresses.patientAddress(person, NotificationChannel.SMS)))
                    || (email && notBlank(RecipientAddresses.patientAddress(person, NotificationChannel.EMAIL)));
        }
        return false;
    }

    /**
     * {@link #sendsOutsideTheLab(TestAlertRule, Result)} for any result of the
     * test: a rule that messages the clinician, the facility or the patient may,
     * whoever they are; the patient only when the rule has an instruction for them.
     */
    private boolean mayReachOutsideTheLab(TestAlertRule rule) {
        boolean sms = Boolean.TRUE.equals(rule.getNotifySms());
        boolean email = Boolean.TRUE.equals(rule.getNotifyEmail());
        return reachesItsTypedAddressesOrLists(rule, sms, email) || ((sms || email)
                && ((Boolean.TRUE.equals(rule.getNotifyPatient()) && notBlank(rule.getPatientInstruction()))
                        || Boolean.TRUE.equals(rule.getNotifyOrderingPhysician())
                        || Boolean.TRUE.equals(rule.getNotifyReferringFacility())));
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

    /**
     * A read that fails is logged and answers empty: the result then goes out
     * without the instructions, and the rules send them on their own. It runs in
     * its own transaction, so a failed read cannot roll back the release that asked
     * (the record that the result was sent included); when the failure rolls that
     * transaction back, its commit throws to the caller.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<List<PatientInstruction>> patientInstructions(String analysisId) {
        try {
            List<PatientInstruction> instructions = new ArrayList<>();
            firingPatientRules(analysisId)
                    .forEach((rule, result) -> instructions.add(new PatientInstruction(rule.getId(), rule.getName(),
                            rule.getPatientInstruction().strip(), patientChannels(rule))));
            return Optional.of(instructions);
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "patientInstructions",
                    "could not read the patient instructions of analysis " + analysisId);
            LogEvent.logError(e);
            return Optional.empty();
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sendPatientInstructions(String analysisId, NotificationChannel channel, Set<String> carriedRuleIds) {
        firingPatientRules(analysisId).forEach((rule, result) -> {
            if (!carriedRuleIds.contains(rule.getId()) && patientChannels(rule).contains(channel)) {
                Patient patient = orderPatient(result);
                if (patient != null) {
                    sendToPatient(rule, result, patient, channel);
                }
            }
        });
    }

    /**
     * Each enabled rule of the analysis's test that sends the patient an
     * instruction on at least one channel and that a result of the analysis
     * matches, in the order of the rules, with the first result it matches. An id
     * that names no analysis has none.
     */
    private Map<TestAlertRule, Result> firingPatientRules(String analysisId) {
        Analysis analysis = analysisService.getAnalysisById(analysisId);
        Test test = analysis == null ? null : analysis.getTest();
        if (test == null) {
            return Map.of();
        }
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        List<TestAlertRule> rules = alertRuleService.getByTestId(test.getId());
        if (results == null || rules == null) {
            return Map.of();
        }
        Map<TestAlertRule, Result> firing = new LinkedHashMap<>();
        for (TestAlertRule rule : rules) {
            if (!patientChannels(rule).isEmpty()) {
                results.stream().filter(result -> fires(rule, result, isCriticalValue(result, result.getValue())))
                        .findFirst().ifPresent(result -> firing.put(rule, result));
            }
        }
        return firing;
    }

    /**
     * The channels on which the rule sends the patient its instruction: none when
     * it does not message the patient or has no instruction.
     */
    private Set<NotificationChannel> patientChannels(TestAlertRule rule) {
        if (!Boolean.TRUE.equals(rule.getNotifyPatient()) || !notBlank(rule.getPatientInstruction())) {
            return Set.of();
        }
        Set<NotificationChannel> channels = EnumSet.noneOf(NotificationChannel.class);
        if (Boolean.TRUE.equals(rule.getNotifySms())) {
            channels.add(NotificationChannel.SMS);
        }
        if (Boolean.TRUE.equals(rule.getNotifyEmail())) {
            channels.add(NotificationChannel.EMAIL);
        }
        return Set.copyOf(channels);
    }

    private List<TestAlertRule> matchingRules(Result result, Test test, boolean critical) {
        List<TestAlertRule> matching = new ArrayList<>();
        List<TestAlertRule> rules = alertRuleService.getByTestId(test.getId());
        if (rules == null || rules.isEmpty()) {
            return matching;
        }
        for (TestAlertRule rule : rules) {
            if (fires(rule, result, critical)) {
                matching.add(rule);
            }
        }
        return matching;
    }

    /**
     * Whether an enabled rule fires on the result. The rule names a measurement,
     * not a test: a rule about the numeric Ct Value must not be handed the coded
     * PCR Result recorded beside it, nor the same component's result from another
     * specimen.
     */
    private boolean fires(TestAlertRule rule, Result result, boolean critical) {
        return Boolean.TRUE.equals(rule.getEnabled())
                && ruleResultScope.matches(result, rule.getComponentId(), rule.getSampleTypeId())
                && matches(rule, result, result.getValue(), critical);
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
            ComparatorValue comparator = ComparatorValue.parse(value);
            if (comparator != null) {
                return comparator.isAbnormal(limit);
            }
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
            ComparatorValue comparator = ComparatorValue.parse(value);
            double numeric = comparator == null ? Double.parseDouble(value) : 0;
            Patient patient = sampleHumanService.getPatientForSample(analysis.getSampleItem().getSample());
            ResultLimit limit = resultLimitService.getResultLimitForResult(analysis, result, patient);
            return comparator == null ? ValidationSignals.isCritical(limit, numeric) : comparator.isCritical(limit);
        } catch (NumberFormatException e) {
            return false;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return false;
        }
    }

    /**
     * A result like >1000 is a range; it counts only if the whole range is past the
     * limit.
     */
    private record ComparatorValue(boolean above, double bound, double nearest) {

        private static final Pattern FORMAT = Pattern.compile("^\\s*(<=|>=|<|>)(.+)$");

        static ComparatorValue parse(String value) {
            Matcher matcher = FORMAT.matcher(value);
            if (!matcher.matches()) {
                return null;
            }
            double bound;
            try {
                bound = Double.parseDouble(StringUtil.normalizeScientificNotation(matcher.group(2).trim()));
            } catch (NumberFormatException e) {
                return null;
            }
            if (!Double.isFinite(bound)) {
                return null;
            }
            String operator = matcher.group(1);
            boolean above = operator.startsWith(">");
            double strict = above ? Math.nextUp(bound) : Math.nextDown(bound);
            return new ComparatorValue(above, bound, operator.endsWith("=") ? bound : strict);
        }

        boolean isCritical(ResultLimit limit) {
            return limit != null && isBeyond(limit.getLowCritical(), limit.getHighCritical());
        }

        boolean isAbnormal(ResultLimit limit) {
            if (limit == null || limit.getId() == null || bound < limit.getLowValid() || bound > limit.getHighValid()) {
                return false;
            }
            return isCritical(limit) || isBeyond(limit.getLowNormal(), limit.getHighNormal());
        }

        private boolean isBeyond(double low, double high) {
            double limit = above ? high : low;
            return Double.isFinite(limit) && (above ? nearest > limit : nearest < limit);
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
     * the active members of its active distribution lists, to the order's
     * clinician, to its facility and to its patient, the clinician, the facility
     * and the patient under their names. An address the typed address, the lists,
     * the clinician and the facility share gets one message per channel: the typed
     * address first, then the members in name order, then the clinician, then the
     * facility, so the first of them with the address is the one the log names. The
     * patient is sent the rule's instruction in the patient's own text (OGC-1506
     * FR-E2), never the alert, so it is sent whoever else has the address; a rule
     * with no instruction writes a Skipped row for the patient that says so.
     *
     * <p>
     * The facility is reached at its report addresses (OGC-1506 FR-B1), never its
     * general email or phone: each report email address of the facility and of the
     * order's ward (FR-N6), and the facility's report number by SMS.
     *
     * <p>
     * Skipped is a status, not a silence (FR-A9): a clinician, facility or patient
     * with no address for a ticked channel, a clinician turned off in Provider
     * Management and an inactive facility get a Skipped row that says why. An order
     * with no provider, facility or patient has no one to skip.
     *
     * <p>
     * Each row records the provider, facility, patient or list member it is for, so
     * a resend reaches the same one (FR-A12). The patient is reached at their
     * primary phone, else their mobile (FR-F4), as a resend would.
     *
     * <p>
     * FR-F6: on a channel on which the release sends the patient this result, the
     * release owns the rule's instruction: the result message carries it, or the
     * release has the rule send it alone through
     * {@link #sendPatientInstructions(String, NotificationChannel, Set)}. So the
     * rule sends the patient nothing there here. A rule with no instruction still
     * writes its Skipped row.
     */
    private void dispatchExternal(TestAlertRule rule, String subject, String message, Result result) {
        List<DistributionListMember> listMembers = listMembers(rule);
        Provider clinician = Boolean.TRUE.equals(rule.getNotifyOrderingPhysician()) ? orderingClinician(result) : null;
        DeliveryRecipient clinicianRecipient = clinician == null ? null
                : new DeliveryRecipient(NotificationRecipientType.ORDERING_PROVIDER,
                        RecipientAddresses.displayName(clinician.getPerson()), clinician.getId(),
                        clinician.wasDeactivated() ? MessageUtil.getMessage("delivery.skip.inactive") : null);
        OrderFacility facility = Boolean.TRUE.equals(rule.getNotifyReferringFacility()) ? orderFacility(result) : null;
        DeliveryRecipient facilityRecipient = facility == null ? null
                : new DeliveryRecipient(NotificationRecipientType.FACILITY, facility.facility().getOrganizationName(),
                        facility.facility().getId(),
                        facility.active() ? null : MessageUtil.getMessage("delivery.skip.inactive"));
        Patient patient = Boolean.TRUE.equals(rule.getNotifyPatient()) ? orderPatient(result) : null;
        Set<NotificationChannel> withTheResult = patient == null || !notBlank(rule.getPatientInstruction()) ? Set.of()
                : patientResultChannels(result);
        if (Boolean.TRUE.equals(rule.getNotifySms())) {
            Set<String> phones = new HashSet<>();
            if (notBlank(rule.getNotifyCustomPhone()) && phones.add(phoneKey(rule.getNotifyCustomPhone()))) {
                sendSms(rule, result, rule.getNotifyCustomPhone(), subject, message, DeliveryRecipient.typedAddress());
            }
            for (DistributionListMember member : listMembers) {
                if (notBlank(member.getPhone()) && phones.add(phoneKey(member.getPhone()))) {
                    sendSms(rule, result, member.getPhone(), subject, message, memberRecipient(member));
                }
            }
            if (clinician != null) {
                String phone = clinicianAddress(clinician, NotificationChannel.SMS);
                if (!notBlank(phone) || phones.add(phoneKey(phone))) {
                    sendSms(rule, result, phone, subject, message, clinicianRecipient);
                }
            }
            if (facility != null) {
                String phone = RecipientAddresses.facilityPhone(facility.facility());
                if (!notBlank(phone) || phones.add(phoneKey(phone))) {
                    sendSms(rule, result, phone, subject, message, facilityRecipient);
                }
            }
            if (patient != null && !withTheResult.contains(NotificationChannel.SMS)) {
                sendToPatient(rule, result, patient, NotificationChannel.SMS);
            }
        }
        if (Boolean.TRUE.equals(rule.getNotifyEmail())) {
            Set<String> emails = new HashSet<>();
            if (notBlank(rule.getNotifyCustomEmail()) && emails.add(addressKey(rule.getNotifyCustomEmail()))) {
                sendEmail(rule, result, rule.getNotifyCustomEmail(), subject, message,
                        DeliveryRecipient.typedAddress());
            }
            for (DistributionListMember member : listMembers) {
                if (notBlank(member.getEmail()) && emails.add(addressKey(member.getEmail()))) {
                    sendEmail(rule, result, member.getEmail(), subject, message, memberRecipient(member));
                }
            }
            if (clinician != null) {
                String email = clinicianAddress(clinician, NotificationChannel.EMAIL);
                if (!notBlank(email) || emails.add(addressKey(email))) {
                    sendEmail(rule, result, email, subject, message, clinicianRecipient);
                }
            }
            if (facility != null) {
                List<String> addresses = facility.emails();
                if (addresses.isEmpty() || !facility.active()) {
                    sendEmail(rule, result, addresses.isEmpty() ? null : addresses.get(0), subject, message,
                            facilityRecipient);
                } else {
                    for (String address : addresses) {
                        if (emails.add(addressKey(address))) {
                            sendEmail(rule, result, address, subject, message, facilityRecipient);
                        }
                    }
                }
            }
            if (patient != null && !withTheResult.contains(NotificationChannel.EMAIL)) {
                sendToPatient(rule, result, patient, NotificationChannel.EMAIL);
            }
        }
    }

    /**
     * The rule's own message to the patient on one channel: its instruction, or a
     * Skipped row when it has none, as is the patient with no address there.
     */
    private void sendToPatient(TestAlertRule rule, Result result, Patient patient, NotificationChannel channel) {
        DeliveryRecipient recipient = new DeliveryRecipient(NotificationRecipientType.PATIENT,
                RecipientAddresses.displayName(patient.getPerson()), patient.getId(),
                notBlank(rule.getPatientInstruction()) ? null : MessageUtil.getMessage("delivery.skip.noInstruction"));
        PatientInstructionMessage message = patientMessage(rule, patient);
        String address = RecipientAddresses.patientAddress(patient.getPerson(), channel);
        if (NotificationChannel.SMS.equals(channel)) {
            sendSms(rule, result, address, message.emailSubject(), message.text(), recipient);
        } else {
            sendEmail(rule, result, address, message.emailSubject(), message.emailBody(), recipient);
        }
    }

    /**
     * The channels on which the release sends the patient this result's message.
     * When they cannot be read the rule sends its instruction as before: a second
     * message is better than a lost instruction.
     */
    private Set<NotificationChannel> patientResultChannels(Result result) {
        try {
            Analysis analysis = result.getAnalysis();
            return analysis == null ? Set.of() : testNotificationService.patientResultChannels(analysis.getId());
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "patientResultChannels",
                    "could not read the result channels of result " + result.getId());
            LogEvent.logError(e);
            return Set.of();
        }
    }

    /**
     * The rule's instruction to the patient in the site's language, greeting the
     * patient by first name and ending with the lab contact set under delivery
     * settings, when there is one.
     */
    private PatientInstructionMessage patientMessage(TestAlertRule rule, Patient patient) {
        ConfigurationProperties properties = ConfigurationProperties.getInstance();
        String labContact = null;
        try {
            labContact = deliverySettingsService.get().getLabContact();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
        }
        return new PatientInstructionMessage(DefaultPayloadTemplates.labName(properties),
                patient.getPerson() == null ? null : patient.getPerson().getFirstName(), rule.getPatientInstruction(),
                labContact, DefaultPayloadTemplates.siteLocale(properties));
    }

    private static DeliveryRecipient memberRecipient(DistributionListMember member) {
        return new DeliveryRecipient(NotificationRecipientType.DISTRIBUTION_LIST, member.getName(), member.getId(),
                null);
    }

    private void sendSms(TestAlertRule rule, Result result, String phone, String subject, String message,
            DeliveryRecipient recipient) {
        SMSNotification sms = new SMSNotification();
        sms.setReceiverPhoneNumber(phone);
        sms.setPayload(new AlertNotificationPayload(subject, message));
        dispatch(rule, result, sms, recipient);
    }

    private void sendEmail(TestAlertRule rule, Result result, String email, String subject, String message,
            DeliveryRecipient recipient) {
        EmailNotification mail = new EmailNotification();
        mail.setRecipientEmailAddress(email);
        mail.setPayload(new AlertNotificationPayload(subject, message));
        dispatch(rule, result, mail, recipient);
    }

    /**
     * Queued in the delivery outbox under product Alert with the rule's name and
     * the order's lab number; the delivery worker sends and retries it. A blank
     * address or a skip reason writes it as Skipped instead.
     */
    private void dispatch(TestAlertRule rule, Result result, RemoteNotification notification,
            DeliveryRecipient recipient) {
        String accession = null;
        try {
            accession = result.getAnalysis().getSampleItem().getSample().getAccessionNumber();
        } catch (RuntimeException e) {
            // an alert without an order reference is still queued
        }
        asyncNotificationDispatcher.dispatch(notification, rule.getName(), accession, recipient, null);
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

    /** The order's patient; null when it has none. */
    private Patient orderPatient(Result result) {
        try {
            return sampleHumanService.getPatientForSample(result.getAnalysis().getSampleItem().getSample());
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return null;
        }
    }

    /**
     * The order's facility, the one its patient report names, with the report email
     * addresses of it and of the order's ward; null when the order names none.
     */
    private OrderFacility orderFacility(Result result) {
        try {
            Sample sample = result.getAnalysis().getSampleItem().getSample();
            Organization facility = sampleService.getOrganizationRequester(sample,
                    TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
            if (facility == null) {
                return null;
            }
            Organization ward = sampleService.getOrganizationRequester(sample,
                    TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID);
            return new OrderFacility(facility, RecipientAddresses.facilityEmails(facility, ward),
                    !"N".equals(facility.getIsActive()));
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            return null;
        }
    }

    /**
     * The order's facility, where it is reached by email, and whether it is active.
     */
    private record OrderFacility(Organization facility, List<String> emails, boolean active) {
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

    private boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
