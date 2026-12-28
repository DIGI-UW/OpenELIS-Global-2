package org.openelisglobal.notification.service;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.delivery.service.DeliveryOutboxService;
import org.openelisglobal.delivery.service.DeliveryRequest;
import org.openelisglobal.delivery.service.RecipientAddresses;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notification.valueholder.AnalysisNotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationConfigOption;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationMethod;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationNature;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationPersonType;
import org.openelisglobal.notification.valueholder.NotificationLog.Product;
import org.openelisglobal.notification.valueholder.NotificationPayload;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.PatientResultsViewNotificationPayload;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.orderentry.form.PatientMessageChoice;
import org.openelisglobal.orderentry.service.OrderPatientMessageService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.security.DaemonContextExecutor;
import org.openelisglobal.testresultsview.service.ClientResultsViewInfoService;
import org.openelisglobal.testresultsview.valueholder.ClientResultsViewBean;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Result notices to patients and ordering providers, queued through the outbox
 * after a save that released results has committed.
 *
 * <p>
 * A patient whose tests use the laboratory-wide notice, which names no test and
 * no result, gets one "results ready" notice per order, once every test of the
 * order that still counts (not canceled, not rejected) is released. A test with
 * its own template, or a laboratory-wide template that names the test or its
 * result, keeps its own message per released test.
 *
 * <p>
 * An order saved with its patient message boxes (OGC-1506 FR-F1) sends the
 * patient only what those boxes agreed to: the ready notice on each channel
 * ticked for any of its tests, and no message per test. An order saved before
 * the boxes existed still follows its earlier settings.
 */
@Service
public class TestNotificationServiceImpl implements TestNotificationService {

    /** Event code of the patient's one "results ready" notice per order. */
    public static final String READY_NOTICE_EVENT = "READY_NOTICE";

    private static final List<String> PER_RESULT_TOKENS = List.of("[testName]", "[testResult]", "[accessPassword]");

    @Autowired
    private ClientResultsViewInfoService clientResultsViewInfoService;
    @Autowired
    private NotificationPayloadTemplateService notificationPayloadTemplateService;
    @Autowired
    private SampleHumanService sampleHumanService;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private TestNotificationConfigService testNotificationConfigService;
    @Autowired
    private AnalysisNotificationConfigService analysisNotificationConfigService;
    @Autowired
    private UserContextHolder userContextHolder;
    @Autowired
    private DaemonContextExecutor daemonContextExecutor;
    @Autowired
    private DeliveryOutboxService deliveryOutboxService;
    @Autowired
    private ConfigurationProperties configurationProperties;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private ResultService resultService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private OrderPatientMessageService orderPatientMessageService;

    @Value("${org.openelisglobal.ozeki.active:false}")
    private Boolean ozekiActive;

    @PostConstruct
    public void init() {
        daemonContextExecutor
                .executeAsDaemon(() -> ensureNotificationsPayloadTemplatesExist(NotificationPayloadType.TEST_RESULT));
    }

    private void ensureNotificationsPayloadTemplatesExist(NotificationPayloadType testResult) {
        if (notificationPayloadTemplateService.getSystemDefaultPayloadTemplateForType(testResult) == null) {
            createSystemDefaultNotificationPayloadTemplate(NotificationPayloadType.TEST_RESULT);
        }
    }

    private NotificationPayloadTemplate createSystemDefaultNotificationPayloadTemplate(NotificationPayloadType type) {
        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        DefaultPayloadTemplates.Default factory = DefaultPayloadTemplates.forSite(type, configurationProperties);
        template.setMessageTemplate(factory.getMessage());
        template.setSubjectTemplate(factory.getSubject());
        template.setSysUserId(userContextHolder.getDaemonSysUserId());
        template.setType(type);
        notificationPayloadTemplateService.save(template);
        return template;
    }

    /**
     * Runs after the save commits, on its own thread, so a slow or failing notice
     * never holds up or undoes the save. Each test and each order gets its own
     * transaction: one that fails is logged and the others still go out.
     */
    @Override
    @Async
    @TransactionalEventListener
    public void notifyReleased(ResultsValidatedEvent event) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (Long analysisId : event.analysisIds()) {
            try {
                tx.executeWithoutResult(status -> notifyForTest(String.valueOf(analysisId)));
            } catch (RuntimeException e) {
                LogEvent.logError(this.getClass().getSimpleName(), "notifyReleased",
                        "could not queue the notices of analysis " + analysisId);
                LogEvent.logError(e);
            }
        }
        for (Long sampleId : event.sampleIds()) {
            try {
                tx.executeWithoutResult(status -> notifyIfOrderReady(String.valueOf(sampleId)));
            } catch (RuntimeException e) {
                LogEvent.logError(this.getClass().getSimpleName(), "notifyReleased",
                        "could not queue the ready notice of sample " + sampleId);
                LogEvent.logError(e);
            }
        }
    }

    /**
     * Runs on its own thread, after the save committed, with the same order check
     * as a release: the lock and the check for an earlier notice keep it to one
     * notice per order when a release and this both see the order complete.
     */
    @Override
    @Async
    public void notifyOrdersSettled(Collection<String> analysisIds) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Set<String> sampleIds;
        try {
            sampleIds = tx.execute(status -> sampleIdsOf(analysisIds));
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "notifyOrdersSettled",
                    "could not find the orders of analyses " + analysisIds);
            LogEvent.logError(e);
            return;
        }
        for (String sampleId : sampleIds) {
            try {
                tx.executeWithoutResult(status -> notifyIfOrderReady(sampleId));
            } catch (RuntimeException e) {
                LogEvent.logError(this.getClass().getSimpleName(), "notifyOrdersSettled",
                        "could not queue the ready notice of sample " + sampleId);
                LogEvent.logError(e);
            }
        }
    }

    private Set<String> sampleIdsOf(Collection<String> analysisIds) {
        Set<String> sampleIds = new LinkedHashSet<>();
        for (String analysisId : analysisIds) {
            Analysis analysis = analysisService.get(analysisId);
            if (analysis != null && analysis.getSampleItem() != null && analysis.getSampleItem().getSample() != null) {
                sampleIds.add(analysis.getSampleItem().getSample().getId());
            }
        }
        return sampleIds;
    }

    /**
     * The released test's own messages: every active patient and provider option
     * whose template is not the laboratory-wide ready notice. One message per test,
     * whatever the number of results it holds. A patient or provider with no
     * address on file gets a Skipped row that says so; an order with no patient or
     * no provider gets none. Additional contacts of an option still get each test's
     * message, ready notice or not. A patient whose order has its own patient
     * message boxes gets no message per test: the boxes agree to the ready notice
     * only.
     */
    private void notifyForTest(String analysisId) {
        Analysis analysis = analysisService.get(analysisId);
        if (analysis == null || analysis.getTest() == null) {
            return;
        }
        Optional<? extends NotificationConfig<?>> config = configFor(analysis);
        if (config.isEmpty()) {
            return;
        }
        List<Result> results = resultService.getResultsByAnalysis(analysis);
        if (results == null || results.isEmpty()) {
            return;
        }
        ReleasedTest released = new ReleasedTest(analysis, results);
        boolean patientFollowsOrderBoxes = orderPatientMessageService.followsBoxes(released.sample().getId());
        for (NotificationMethod method : NotificationMethod.values()) {
            if (!systemEnabledForMethod(method)) {
                continue;
            }
            for (NotificationPersonType personType : NotificationPersonType.values()) {
                NotificationConfigOption option = config.get().getOptionFor(NotificationNature.RESULT_VALIDATION,
                        method, personType);
                if (!option.getActive()) {
                    continue;
                }
                NotificationPayloadTemplate template = findTemplate(option);
                try {
                    if (isReadyNotice(template)
                            || (patientFollowsOrderBoxes && NotificationPersonType.PATIENT.equals(personType))) {
                        sendToAdditionalContacts(channelOf(method), option, testPayload(template, released),
                                released.sample());
                    } else {
                        sendTestNotice(method, personType, option, template, released);
                    }
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "notifyForTest",
                            "could not queue " + method + " notification to " + personType);
                    LogEvent.logError(e);
                }
            }
        }
    }

    private void sendTestNotice(NotificationMethod method, NotificationPersonType personType,
            NotificationConfigOption option, NotificationPayloadTemplate template, ReleasedTest released) {
        Sample sample = released.sample();
        NotificationPayload payload = testPayload(template, released);
        NotificationChannel channel = channelOf(method);
        NotificationRecipientType recipientType = recipientTypeOf(personType);
        OrderRecipient recipient = recipientOf(sample, recipientType);
        if (recipient == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "sendTestNotice",
                    "can't send " + method + " to the " + recipientType + " as the order names none");
        } else {
            queueTo(channel, NotificationPayloadType.TEST_RESULT.name(), recipientType, recipient,
                    addressOf(recipient.person(), recipientType, channel), payload, sample);
        }
        sendToAdditionalContacts(channel, option, payload, sample);
    }

    private NotificationPayload testPayload(NotificationPayloadTemplate template, ReleasedTest released) {
        return new PatientResultsViewNotificationPayload(released.password(template), "",
                released.analysis().getTest().getName(), released.resultForDisplay(), "", "", labName(), template);
    }

    private void sendToAdditionalContacts(NotificationChannel channel, NotificationConfigOption option,
            NotificationPayload payload, Sample sample) {
        if (!NotificationChannel.EMAIL.equals(channel) || option.getAdditionalContacts() == null) {
            return;
        }
        for (String contact : option.getAdditionalContacts()) {
            if (!GenericValidator.isBlankOrNull(contact)) {
                queueTo(channel, NotificationPayloadType.TEST_RESULT.name(), NotificationRecipientType.TYPED_ADDRESS,
                        null, contact, payload, sample);
            }
        }
    }

    private static NotificationRecipientType recipientTypeOf(NotificationPersonType personType) {
        return NotificationPersonType.PATIENT.equals(personType) ? NotificationRecipientType.PATIENT
                : NotificationRecipientType.ORDERING_PROVIDER;
    }

    /**
     * The order's patient or ordering provider; null when it has none. A provider
     * turned off in Provider Management is still named, with the reason nothing is
     * sent to them (FR-A9).
     */
    private OrderRecipient recipientOf(Sample sample, NotificationRecipientType recipientType) {
        if (NotificationRecipientType.PATIENT.equals(recipientType)) {
            Patient patient = sampleHumanService.getPatientForSample(sample);
            return patient == null ? null : new OrderRecipient(patient.getPerson(), patient.getId(), null);
        }
        Provider provider = sampleHumanService.getProviderForSample(sample);
        return provider == null ? null
                : new OrderRecipient(provider.getPerson(), provider.getId(),
                        provider.wasDeactivated() ? MessageUtil.getMessage("delivery.skip.inactive") : null);
    }

    /**
     * The order's patient or provider a notice is for: their person record, their
     * id so a resend reaches the same one (FR-A12), and why nothing is sent to them
     * when they are turned off.
     */
    private record OrderRecipient(Person person, String id, String skipReason) {
    }

    private static String addressOf(Person person, NotificationRecipientType recipientType,
            NotificationChannel channel) {
        return NotificationRecipientType.PATIENT.equals(recipientType)
                ? RecipientAddresses.patientAddress(person, channel)
                : RecipientAddresses.providerAddress(person, channel);
    }

    /**
     * One ready notice per order, recipient and channel, for the patient and for
     * the ordering provider, once every counted test of the order is released and
     * at least one of them asks that recipient for the laboratory-wide notice. The
     * lock on the lab number holds a second save that finishes at the same moment
     * until this one has written its row, so the check for an earlier notice sees
     * it. A recipient with no address on file gets a Skipped row, so the lab can
     * see the notice was due but had nowhere to go.
     */
    private void notifyIfOrderReady(String sampleId) {
        List<Analysis> counted = analysisService.getAnalysesBySampleIdExcludedByStatusId(sampleId, excludedStatusIds());
        if (counted == null || counted.isEmpty()) {
            return;
        }
        String finalized = statusService.getStatusID(AnalysisStatus.Finalized);
        for (Analysis analysis : counted) {
            if (!finalized.equals(analysis.getStatusId())) {
                return;
            }
        }
        Sample sample = counted.get(0).getSampleItem().getSample();
        if (GenericValidator.isBlankOrNull(sample.getAccessionNumber())) {
            return;
        }
        NotificationPayloadTemplate readyNotice = notificationPayloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT);
        boolean patientFollowsBoxes = orderPatientMessageService.followsBoxes(sampleId);
        Map<String, PatientMessageChoice> patientChoices = patientFollowsBoxes
                ? orderPatientMessageService.storedChoices(sampleId)
                : Map.of();
        for (NotificationPersonType personType : NotificationPersonType.values()) {
            NotificationRecipientType recipientType = recipientTypeOf(personType);
            boolean byPatientBoxes = patientFollowsBoxes && NotificationPersonType.PATIENT.equals(personType);
            NotificationPayloadTemplate notice = byPatientBoxes ? patientReadyNotice(readyNotice) : readyNotice;
            for (NotificationMethod method : NotificationMethod.values()) {
                boolean asked = byPatientBoxes ? anyTickedFor(counted, method, patientChoices)
                        : anyAsksForReadyNotice(counted, method, personType);
                if (!systemEnabledForMethod(method) || !asked) {
                    continue;
                }
                OrderRecipient recipient = recipientOf(sample, recipientType);
                if (recipient == null) {
                    LogEvent.logWarn(this.getClass().getSimpleName(), "notifyIfOrderReady",
                            "can't send the ready notice to the " + recipientType + " as the order names none");
                    continue;
                }
                NotificationChannel channel = channelOf(method);
                deliveryOutboxService.lockReference(sample.getAccessionNumber());
                if (deliveryOutboxService.hasQueued(Product.NOTICE, READY_NOTICE_EVENT, sample.getAccessionNumber(),
                        recipientType, channel)) {
                    continue;
                }
                NotificationPayload payload = new PatientResultsViewNotificationPayload("", "", "", "", "", "",
                        labName(), notice);
                queueTo(channel, READY_NOTICE_EVENT, recipientType, recipient,
                        addressOf(recipient.person(), recipientType, channel), payload, sample);
            }
        }
    }

    /**
     * The ready notice the patient's ticked boxes send: the laboratory-wide
     * template, or the shipped notice text in the site's language when that
     * template is missing or names a test, a result or a password, which a notice
     * for the whole order has no value for.
     */
    private NotificationPayloadTemplate patientReadyNotice(NotificationPayloadTemplate readyNotice) {
        if (isReadyNotice(readyNotice)) {
            return readyNotice;
        }
        DefaultPayloadTemplates.Default shipped = DefaultPayloadTemplates.forSite(NotificationPayloadType.TEST_RESULT,
                configurationProperties);
        NotificationPayloadTemplate notice = new NotificationPayloadTemplate();
        notice.setType(NotificationPayloadType.TEST_RESULT);
        notice.setSubjectTemplate(shipped.getSubject());
        notice.setMessageTemplate(shipped.getMessage());
        return notice;
    }

    /**
     * Whether the patient's box for this channel is ticked for any counted test.
     */
    private static boolean anyTickedFor(List<Analysis> counted, NotificationMethod method,
            Map<String, PatientMessageChoice> patientChoices) {
        for (Analysis analysis : counted) {
            PatientMessageChoice choice = analysis.getTest() == null ? null
                    : patientChoices.get(analysis.getTest().getId());
            if (choice != null && (NotificationMethod.SMS.equals(method) ? choice.isSms() : choice.isEmail())) {
                return true;
            }
        }
        return false;
    }

    private boolean anyAsksForReadyNotice(List<Analysis> counted, NotificationMethod method,
            NotificationPersonType personType) {
        for (Analysis analysis : counted) {
            Optional<? extends NotificationConfig<?>> config = configFor(analysis);
            if (config.isEmpty()) {
                continue;
            }
            NotificationConfigOption option = config.get().getOptionFor(NotificationNature.RESULT_VALIDATION, method,
                    personType);
            if (option.getActive() && isReadyNotice(findTemplate(option))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The laboratory-wide template, as long as it names nothing that belongs to one
     * test (its name, its result, a password to that result).
     */
    private boolean isReadyNotice(NotificationPayloadTemplate template) {
        NotificationPayloadTemplate labWide = notificationPayloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT);
        if (template == null || labWide == null || template.getId() == null
                || !template.getId().equals(labWide.getId())) {
            return false;
        }
        for (String token : PER_RESULT_TOKENS) {
            if (contains(template.getSubjectTemplate(), token) || contains(template.getMessageTemplate(), token)) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(String text, String token) {
        return text != null && text.contains(token);
    }

    /** The order-entry boxes of this test, else the laboratory's setting for it. */
    private Optional<? extends NotificationConfig<?>> configFor(Analysis analysis) {
        Optional<? extends NotificationConfig<?>> config = analysisNotificationConfigService
                .getAnalysisNotificationConfigForAnalysisId(analysis.getId());
        if (config.isEmpty() && analysis.getTest() != null) {
            config = testNotificationConfigService.getTestNotificationConfigForTestId(analysis.getTest().getId());
        }
        return config;
    }

    private Set<String> excludedStatusIds() {
        Set<String> excluded = new HashSet<>();
        excluded.add(statusService.getStatusID(AnalysisStatus.Canceled));
        excluded.add(statusService.getStatusID(AnalysisStatus.SampleRejected));
        return excluded;
    }

    private static NotificationChannel channelOf(NotificationMethod method) {
        return NotificationMethod.SMS.equals(method) ? NotificationChannel.SMS : NotificationChannel.EMAIL;
    }

    /**
     * The site name, or "The laboratory" in the site's language when no name is
     * set, so the notice never opens with an empty name.
     */
    private String labName() {
        return DefaultPayloadTemplates.labName(configurationProperties);
    }

    /**
     * One Sent Messages row per recipient and channel; the delivery worker sends
     * it, retries it and records every attempt. A blank address, or a recipient
     * turned off, makes the row Skipped, with the reason. A typed address has no
     * recipient record.
     */
    private void queueTo(NotificationChannel channel, String eventCode, NotificationRecipientType recipientType,
            OrderRecipient receiver, String address, NotificationPayload payload, Sample sample) {
        String displayName = receiver == null ? address : RecipientAddresses.displayName(receiver.person());
        DeliveryRequest request = new DeliveryRequest().setProduct(Product.NOTICE).setEventCode(eventCode)
                .setRecipientType(recipientType).setRecipientDisplayName(displayName)
                .setRecipientRefId(receiver == null ? null : receiver.id())
                .setSkipReason(receiver == null ? null : receiver.skipReason())
                .setRecipientEmail(NotificationChannel.EMAIL.equals(channel) ? address : null)
                .setRecipientPhone(NotificationChannel.SMS.equals(channel) ? address : null)
                .setSubject(payload.getSubject()).setMessage(payload.getMessage())
                .setReferenceAccession(sample.getAccessionNumber()).addChannel(channel);
        deliveryOutboxService.enqueue(request);
    }

    private NotificationPayloadTemplate findTemplate(NotificationConfigOption option) {
        NotificationPayloadTemplate template;
        TestNotificationConfig testNotificationConfig = testNotificationConfigService
                .getForConfigOption(option.getId());
        AnalysisNotificationConfig analyzerNotificationConfig = analysisNotificationConfigService
                .getForConfigOption(option.getId());
        // default to system default for type
        if (option.getPayloadTemplate() == null
                && (testNotificationConfig == null || testNotificationConfig.getDefaultPayloadTemplate() == null)
                && (analyzerNotificationConfig == null
                        || analyzerNotificationConfig.getDefaultPayloadTemplate() == null)) {
            template = notificationPayloadTemplateService
                    .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT);
            // ... unless this option is for a test and it has a test default
        } else if (option.getPayloadTemplate() == null && (analyzerNotificationConfig == null
                || analyzerNotificationConfig.getDefaultPayloadTemplate() == null)) {
            template = testNotificationConfig.getDefaultPayloadTemplate();
            // ... unless this option is for an analysis and it has an analysis default
        } else if (option.getPayloadTemplate() == null) {
            template = analyzerNotificationConfig.getDefaultPayloadTemplate();
            // ...unless there is one configured for this option
        } else {
            template = option.getPayloadTemplate();
        }
        return template;
    }

    private boolean systemEnabledForMethod(NotificationMethod methodType) {
        switch (methodType) {
        case EMAIL:
            return emailEnabledForSystem();
        case SMS:
            return smsEnabledForSystem();
        default:
            return false;
        }
    }

    /**
     * SMS goes through the SMS channel once it is set up; until then the gateways
     * configured by property keep working as before.
     */
    private boolean smsEnabledForSystem() {
        return deliveryOutboxService.isChannelSetUp(NotificationChannel.SMS)
                || Boolean.TRUE.toString()
                        .equals(ConfigurationProperties.getInstance()
                                .getPropertyValue(Property.PATIENT_RESULTS_BMP_SMS_ENABLED))
                || Boolean.TRUE.toString()
                        .equals(ConfigurationProperties.getInstance()
                                .getPropertyValue(Property.PATIENT_RESULTS_SMPP_SMS_ENABLED))
                || Boolean.TRUE.equals(ozekiActive);
    }

    /**
     * Email is the Email channel on the Channels page, not the retired SMTP
     * connection.
     */
    private boolean emailEnabledForSystem() {
        return deliveryOutboxService.isChannelSetUp(NotificationChannel.EMAIL);
    }

    /**
     * A released test and what its messages show: every result it holds, joined,
     * and an access password made only for a template that hands one out.
     */
    private final class ReleasedTest {
        private final Analysis analysis;
        private final List<Result> results;
        private String resultForDisplay;
        private ClientResultsViewBean resultsView;

        private ReleasedTest(Analysis analysis, List<Result> results) {
            this.analysis = analysis;
            this.results = results;
        }

        private Analysis analysis() {
            return analysis;
        }

        private Sample sample() {
            return analysis.getSampleItem().getSample();
        }

        private String password(NotificationPayloadTemplate template) {
            if (template == null || !(contains(template.getSubjectTemplate(), "[accessPassword]")
                    || contains(template.getMessageTemplate(), "[accessPassword]"))) {
                return "";
            }
            if (resultsView == null) {
                resultsView = clientResultsViewInfoService.save(new ClientResultsViewBean(results.get(0)));
            }
            return resultsView.getPassword();
        }

        private String resultForDisplay() {
            if (resultForDisplay == null) {
                List<String> values = new ArrayList<>();
                for (Result result : results) {
                    String value = displayOf(result);
                    if (!GenericValidator.isBlankOrNull(value)) {
                        values.add(value);
                    }
                }
                resultForDisplay = String.join(", ", values);
            }
            return resultForDisplay;
        }
    }

    /**
     * A coded answer (single or one selection of several) by its name, a number or
     * text as entered.
     */
    private String displayOf(Result result) {
        String type = result.getResultType();
        String value = result.getValue();
        if (GenericValidator.isBlankOrNull(value)) {
            return "";
        }
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(type)) {
            if (!value.chars().allMatch(Character::isDigit)) {
                return value;
            }
            Dictionary dictionary = dictionaryService.getDataForId(value);
            if (dictionary == null) {
                return value;
            }
            String name = dictionary.getLocalizedName();
            if (GenericValidator.isBlankOrNull(name) || "unknown".equals(name)) {
                name = GenericValidator.isBlankOrNull(dictionary.getLocalAbbreviation()) ? dictionary.getDictEntry()
                        : dictionary.getLocalAbbreviation();
            }
            return name;
        }
        if (TypeOfTestResultServiceImpl.ResultType.isNumeric(type)
                || TypeOfTestResultServiceImpl.ResultType.isTextOnlyVariant(type)) {
            return value;
        }
        return "";
    }
}
