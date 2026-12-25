package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.notification.dao.TestNotificationConfigDAO;
import org.openelisglobal.notification.valueholder.TestNotificationConfig;
import org.openelisglobal.test.service.TestService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The Test Notification Configuration list saves every test it shows. A row
 * without an id updates the test's stored settings instead of adding a second
 * row for the same test, so a second save from a page that was not reloaded is
 * not refused by the one-row-per-test constraint, and a test with nothing
 * ticked and nothing stored stays without a row.
 */
@RunWith(MockitoJUnitRunner.class)
public class TestNotificationConfigServiceImplUnitTest {

    @Mock
    private TestNotificationConfigDAO dao;
    @Mock
    private TestService testService;
    @Mock
    private NotificationPayloadTemplateService notificationPayloadTemplateService;

    private TestNotificationConfigServiceImpl service;
    private final List<TestNotificationConfig> saved = new ArrayList<>();

    @Before
    public void setUp() {
        TestNotificationConfigServiceImpl impl = new TestNotificationConfigServiceImpl();
        ReflectionTestUtils.setField(impl, "baseDAO", dao);
        ReflectionTestUtils.setField(impl, "testService", testService);
        ReflectionTestUtils.setField(impl, "notificationPayloadTemplateService", notificationPayloadTemplateService);
        service = Mockito.spy(impl);
        lenient().doAnswer(invocation -> {
            TestNotificationConfig config = invocation.getArgument(0);
            saved.add(config);
            return config;
        }).when(service).save(any(TestNotificationConfig.class));
    }

    private static org.openelisglobal.test.valueholder.Test test(String id) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        return test;
    }

    private static TestNotificationConfig row(String testId, boolean patientEmail) {
        TestNotificationConfig row = new TestNotificationConfig();
        row.setTest(test(testId));
        row.getPatientEmail().setActive(patientEmail);
        return row;
    }

    @Test
    public void aRowWithoutAnIdUpdatesTheTestsStoredSettingsInsteadOfAddingASecondRow() {
        TestNotificationConfig stored = new TestNotificationConfig();
        stored.setId(7);
        stored.setTest(test("1"));
        stored.getPatientEmail().setActive(true);
        stored.getProviderSMS().setActive(true);
        when(dao.getTestNotificationConfigForTestId("1")).thenReturn(Optional.of(stored));

        service.saveTestNotificationConfigsActiveStatuses(List.of(row("1", false)), "1");

        assertEquals(1, saved.size());
        assertSame(stored, saved.get(0));
        assertEquals(Integer.valueOf(7), saved.get(0).getId());
        assertFalse(saved.get(0).getPatientEmail().getActive());
        assertFalse(saved.get(0).getProviderSMS().getActive());
    }

    @Test
    public void aTestWithNothingTickedAndNothingStoredGetsNoRow() {
        when(dao.getTestNotificationConfigForTestId("2")).thenReturn(Optional.empty());

        service.saveTestNotificationConfigsActiveStatuses(List.of(row("2", false)), "1");

        assertTrue(saved.isEmpty());
    }

    @Test
    public void aTestWithAChannelTickedAndNothingStoredGetsItsFirstRow() {
        when(dao.getTestNotificationConfigForTestId("3")).thenReturn(Optional.empty());
        org.openelisglobal.test.valueholder.Test test = test("3");
        when(testService.get("3")).thenReturn(test);

        service.saveTestNotificationConfigsActiveStatuses(List.of(row("3", true)), "1");

        assertEquals(1, saved.size());
        assertNull(saved.get(0).getId());
        assertSame(test, saved.get(0).getTest());
        assertTrue(saved.get(0).getPatientEmail().getActive());
        assertFalse(saved.get(0).getPatientSMS().getActive());
    }

    @Test
    public void savingOneTestsMessagesWithNoChannelTickedStillStoresItsSettings() {
        when(dao.getTestNotificationConfigForTestId("4")).thenReturn(Optional.empty());
        when(testService.get("4")).thenReturn(test("4"));
        doAnswer(invocation -> {
            TestNotificationConfig config = invocation.getArgument(0);
            saved.add(config);
            config.setId(9);
            return config;
        }).when(service).save(any(TestNotificationConfig.class));
        doNothing().when(service).updatePayloadTemplatesMessageAndSubject(any(), any());
        TestNotificationConfig page = row("4", false);

        service.saveStatusAndMessages(page, "1");

        assertEquals(1, saved.size());
        assertEquals(Integer.valueOf(9), page.getId());
        verify(service).updatePayloadTemplatesMessageAndSubject(page, "1");
    }
}
