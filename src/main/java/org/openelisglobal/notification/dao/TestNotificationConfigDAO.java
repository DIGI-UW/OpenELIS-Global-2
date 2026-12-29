package org.openelisglobal.notification.dao;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;

public interface TestNotificationConfigDAO extends BaseDAO<TestNotificationConfig, Integer> {

    Optional<TestNotificationConfig> getTestNotificationConfigForTestId(String testId);

    List<TestNotificationConfig> getTestNotificationConfigsForTestIds(List<String> testIds);

    TestNotificationConfig getForConfigOption(Integer configOptionId);

    /**
     * Holds the test's notification settings until the transaction ends, so two
     * first saves for one test do not both insert its row.
     */
    void lockTest(String testId);
}
