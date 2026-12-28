package org.openelisglobal.notification.service;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.notification.valueholder.TestNotificationConfig.PatientMessages;

public interface TestNotificationConfigService extends BaseObjectService<TestNotificationConfig, Integer> {

    Optional<TestNotificationConfig> getTestNotificationConfigForTestId(String testId);

    TestNotificationConfig saveTestNotificationConfigActiveStatuses(TestNotificationConfig targetTestNotificationConfig,
            String sysUserId);

    void saveTestNotificationConfigsActiveStatuses(List<TestNotificationConfig> targetTestNotificationConfigs,
            String sysUserId);

    void removeEmptyPayloadTemplates(TestNotificationConfig testNotificationConfig, String sysUserId);

    void updatePayloadTemplatesMessageAndSubject(TestNotificationConfig testNotificationConfig, String sysUserId);

    List<TestNotificationConfig> getTestNotificationConfigsForTestId(List<String> testIds);

    TestNotificationConfig getForConfigOption(Integer configOptionId);

    void saveStatusAndMessages(TestNotificationConfig config, String sysUserId);

    /**
     * OGC-1506 FR-F4: the test's Patient messages setting; ON_REQUEST for a test
     * that has never been given one.
     */
    PatientMessages getPatientMessages(String testId);

    /**
     * Stores the test's Patient messages setting, creating the test's notification
     * settings when it has none. Its channels and templates are left as they are.
     */
    PatientMessages savePatientMessages(String testId, PatientMessages patientMessages, String sysUserId);
}
