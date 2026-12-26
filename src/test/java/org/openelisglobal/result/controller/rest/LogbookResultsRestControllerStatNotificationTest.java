package org.openelisglobal.result.controller.rest;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.notifications.service.StatPriorityNotificationService;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.openelisglobal.result.valueholder.Result;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The logbook result save hands its newly entered results to the shared notice
 * service, which decides which are first results on STAT orders and who is told
 * (StatPriorityNotificationServiceTest). Here: the hand-off, and that a notice
 * that fails never fails the save that already happened.
 */
@RunWith(MockitoJUnitRunner.class)
public class LogbookResultsRestControllerStatNotificationTest {

    @Mock
    private ReferralTypeService referralTypeService;
    @Mock
    private StatPriorityNotificationService statPriorityNotificationService;

    @InjectMocks
    private LogbookResultsRestController controller;

    @Before
    public void setUp() {
        ReflectionTestUtils.setField(controller, "statPriorityNotificationService", statPriorityNotificationService);
    }

    @Test
    public void theNewlyEnteredResults_areHandedToTheNoticeService() {
        List<Result> entered = List.of(mock(Result.class), mock(Result.class));

        controller.sendStatResultNotifications(entered);

        verify(statPriorityNotificationService).notifyStatResults(entered);
    }

    @Test
    public void aNoticeThatFails_leavesTheSavedResultsAlone() {
        List<Result> entered = List.of(mock(Result.class));
        doThrow(new IllegalStateException("bell down")).when(statPriorityNotificationService)
                .notifyStatResults(entered);

        controller.sendStatResultNotifications(entered);

        verify(statPriorityNotificationService).notifyStatResults(entered);
    }
}
