package org.openelisglobal.notification.service;

import java.util.List;
import java.util.Optional;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.notification.dao.TestNotificationConfigDAO;
import org.openelisglobal.notification.valueholder.NotificationConfigOption;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestNotificationConfigServiceImpl extends AuditableBaseObjectServiceImpl<TestNotificationConfig, Integer>
        implements TestNotificationConfigService {

    @Autowired
    private TestNotificationConfigDAO baseDAO;
    @Autowired
    private TestService testService;
    @Autowired
    private NotificationPayloadTemplateService notificationPayloadTemplateService;

    public TestNotificationConfigServiceImpl() {
        super(TestNotificationConfig.class);
        this.auditTrailLog = false;
    }

    @Override
    protected BaseDAO<TestNotificationConfig, Integer> getBaseObjectDAO() {
        return baseDAO;
    }

    @Override
    public Optional<TestNotificationConfig> getTestNotificationConfigForTestId(String testId) {
        return baseDAO.getTestNotificationConfigForTestId(testId);
    }

    /**
     * Saves which channels a test notifies on. A row without an id updates the
     * test's stored settings when it has some, so a page that was not reloaded
     * after a save does not add a second row for the same test. The lock on the
     * test makes a first save that runs alongside another wait for it, then update
     * the row it wrote.
     */
    @Override
    @Transactional
    public TestNotificationConfig saveTestNotificationConfigActiveStatuses(
            TestNotificationConfig targetTestNotificationConfig, String sysUserId) {
        if (targetTestNotificationConfig.getId() == null) {
            baseDAO.lockTest(targetTestNotificationConfig.getTest().getId());
        }
        TestNotificationConfig oldConfig = targetTestNotificationConfig.getId() != null
                ? get(targetTestNotificationConfig.getId())
                : getTestNotificationConfigForTestId(targetTestNotificationConfig.getTest().getId()).orElse(null);
        if (oldConfig == null) {
            oldConfig = new TestNotificationConfig();
            oldConfig.setTest(testService.get(targetTestNotificationConfig.getTest().getId()));
            NotificationPayloadTemplate incoming = targetTestNotificationConfig.getDefaultPayloadTemplate();
            if (incoming != null && incoming.getId() != null) {
                NotificationPayloadTemplate systemDefault = notificationPayloadTemplateService
                        .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT);
                boolean isSystemDefault = systemDefault != null && incoming.getId().equals(systemDefault.getId());
                if (!isSystemDefault) {
                    NotificationPayloadTemplate existing = notificationPayloadTemplateService.get(incoming.getId());
                    if (existing != null) {
                        oldConfig.setDefaultPayloadTemplate(existing);
                    }
                }
            }
        }

        oldConfig.getPatientEmail().setActive(targetTestNotificationConfig.getPatientEmail().getActive());
        oldConfig.getPatientSMS().setActive(targetTestNotificationConfig.getPatientSMS().getActive());
        oldConfig.getProviderEmail().setActive(targetTestNotificationConfig.getProviderEmail().getActive());
        oldConfig.getProviderSMS().setActive(targetTestNotificationConfig.getProviderSMS().getActive());
        oldConfig.setSysUserId(sysUserId);
        return save(oldConfig);
    }

    private static boolean anyChannelActive(TestNotificationConfig config) {
        return config.getPatientEmail().getActive() || config.getPatientSMS().getActive()
                || config.getProviderEmail().getActive() || config.getProviderSMS().getActive();
    }

    /**
     * Saves the Test Notification list. The list sends every test it shows; a test
     * with no stored settings and no channel ticked is left without a row.
     */
    @Override
    @Transactional
    public void saveTestNotificationConfigsActiveStatuses(List<TestNotificationConfig> targetTestNotificationConfigs,
            String sysUserId) {
        for (TestNotificationConfig targetTestNotificationConfig : targetTestNotificationConfigs) {
            if (targetTestNotificationConfig.getId() == null && !anyChannelActive(targetTestNotificationConfig)
                    && getTestNotificationConfigForTestId(targetTestNotificationConfig.getTest().getId()).isEmpty()) {
                continue;
            }
            saveTestNotificationConfigActiveStatuses(targetTestNotificationConfig, sysUserId);
        }
    }

    @Override
    @Transactional
    public void removeEmptyPayloadTemplates(TestNotificationConfig newTestNotificationConfig, String sysUserId) {
        TestNotificationConfig oldConfig;
        if (newTestNotificationConfig.getId() != null) {
            oldConfig = get(newTestNotificationConfig.getId());
            if (testDefaultEmpty(newTestNotificationConfig.getDefaultPayloadTemplate())) {
                oldConfig.setDefaultPayloadTemplate(null);
                oldConfig.setSysUserId(sysUserId);
            }
            for (NotificationConfigOption newOption : newTestNotificationConfig.getOptions()) {
                if (testDefaultEmpty(newOption.getPayloadTemplate())) {
                    NotificationConfigOption oldOption = oldConfig.getOptionFor(newOption.getNotificationNature(),
                            newOption.getNotificationMethod(), newOption.getNotificationPersonType());
                    oldOption.setPayloadTemplate(null);
                    oldOption.setSysUserId(sysUserId);
                }
            }
            save(oldConfig);
        }
    }

    private boolean testDefaultEmpty(NotificationPayloadTemplate notificationPayloadTemplate) {
        if (notificationPayloadTemplate == null
                || GenericValidator.isBlankOrNull(notificationPayloadTemplate.getMessageTemplate())) {
            return true;
        }
        return false;
    }

    @Override
    @Transactional
    public void updatePayloadTemplatesMessageAndSubject(TestNotificationConfig newTestNotificationConfig,
            String sysUserId) {
        TestNotificationConfig oldConfig;

        if (newTestNotificationConfig.getId() != null) {
            oldConfig = get(newTestNotificationConfig.getId());

            NotificationPayloadTemplate systemDefault = notificationPayloadTemplateService
                    .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT);
            Integer systemDefaultId = systemDefault == null ? null : systemDefault.getId();

            applyPerTestTemplate(oldConfig::setDefaultPayloadTemplate, oldConfig.getDefaultPayloadTemplate(),
                    newTestNotificationConfig.getDefaultPayloadTemplate(), sysUserId, systemDefaultId);

            for (NotificationConfigOption newOption : newTestNotificationConfig.getOptions()) {
                NotificationConfigOption oldOption = oldConfig.getOptionFor(newOption.getNotificationNature(),
                        newOption.getNotificationMethod(), newOption.getNotificationPersonType());
                applyPerTestTemplate(oldOption::setPayloadTemplate, oldOption.getPayloadTemplate(),
                        newOption.getPayloadTemplate(), sysUserId, systemDefaultId);
            }
        } else {
            oldConfig = newTestNotificationConfig;
            oldConfig.setTest(testService.get(newTestNotificationConfig.getTestId()));
            validateAsTestResult(oldConfig.getDefaultPayloadTemplate());
            for (NotificationConfigOption option : oldConfig.getOptions()) {
                validateAsTestResult(option.getPayloadTemplate());
            }
        }
        save(oldConfig);
    }

    /**
     * A per-test template goes through the same merge-field check as the shared
     * ones (FR-D1): nothing that names the patient is saved on this path either.
     */
    private static void validateAsTestResult(NotificationPayloadTemplate template) {
        if (template == null) {
            return;
        }
        if (template.getType() == null) {
            template.setType(NotificationPayloadType.TEST_RESULT);
        }
        NotificationPayloadTemplateServiceImpl.validate(template);
    }

    /**
     * Writes the incoming subject/message into a per-test template slot. If the
     * slot is empty or currently points at the system-default row (identified by
     * {@code systemDefaultId}), a fresh template is created via {@code setter};
     * otherwise the existing template is updated in place.
     */
    private void applyPerTestTemplate(java.util.function.Consumer<NotificationPayloadTemplate> setter,
            NotificationPayloadTemplate existing, NotificationPayloadTemplate incoming, String sysUserId,
            Integer systemDefaultId) {
        if (incoming == null) {
            return;
        }
        boolean sharesSystemDefault = existing != null && existing.getId() != null && systemDefaultId != null
                && existing.getId().equals(systemDefaultId);
        if (existing == null || sharesSystemDefault) {
            NotificationPayloadTemplate fresh = new NotificationPayloadTemplate();
            fresh.setSubjectTemplate(incoming.getSubjectTemplate());
            fresh.setMessageTemplate(incoming.getMessageTemplate());
            fresh.setType(NotificationPayloadType.TEST_RESULT);
            fresh.setSysUserId(sysUserId);
            NotificationPayloadTemplateServiceImpl.validate(fresh);
            setter.accept(fresh);
        } else {
            existing.setSubjectTemplate(incoming.getSubjectTemplate());
            existing.setMessageTemplate(incoming.getMessageTemplate());
            existing.setSysUserId(sysUserId);
            NotificationPayloadTemplateServiceImpl.validate(existing);
        }
    }

    @Override
    public List<TestNotificationConfig> getTestNotificationConfigsForTestId(List<String> testIds) {
        return baseDAO.getTestNotificationConfigsForTestIds(testIds);
    }

    @Override
    public TestNotificationConfig getForConfigOption(Integer configOptionId) {
        return baseDAO.getForConfigOption(configOptionId);
    }

    @Override
    @Transactional
    public void saveStatusAndMessages(TestNotificationConfig config, String sysUserId) {
        TestNotificationConfig savedConfig = saveTestNotificationConfigActiveStatuses(config, sysUserId);
        config.setId(savedConfig.getId());
        updatePayloadTemplatesMessageAndSubject(config, sysUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public PatientMessages getPatientMessages(String testId) {
        return getTestNotificationConfigForTestId(testId).map(TestNotificationConfig::getPatientMessages)
                .orElse(PatientMessages.ON_REQUEST);
    }

    /**
     * A test with no settings row gets one with the four channels the Test
     * Notification page writes, each turned off: the setting turns no message on,
     * and later reads of the channels find them stored rather than adding them. The
     * lock on the test makes a first save that runs alongside another wait for it,
     * then update the row it wrote.
     */
    @Override
    @Transactional
    public PatientMessages savePatientMessages(String testId, PatientMessages patientMessages, String sysUserId) {
        baseDAO.lockTest(testId);
        TestNotificationConfig config = getTestNotificationConfigForTestId(testId).orElse(null);
        if (config == null) {
            config = new TestNotificationConfig();
            config.setTest(testService.get(testId));
            config.getPatientEmail().setActive(false);
            config.getPatientSMS().setActive(false);
            config.getProviderEmail().setActive(false);
            config.getProviderSMS().setActive(false);
            config.setPatientMessages(patientMessages);
            config.setSysUserId(sysUserId);
            insert(config);
        } else {
            config.setPatientMessages(patientMessages);
            config.setSysUserId(sysUserId);
            update(config);
        }
        return config.getPatientMessages();
    }
}
