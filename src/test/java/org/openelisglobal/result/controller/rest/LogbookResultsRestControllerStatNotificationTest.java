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
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.notifications.service.StatPriorityNotificationService;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The logbook result save hands its newly entered analyses to the shared notice
 * service, which decides which are STAT and who is told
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
    public void theNewlyEnteredAnalyses_areHandedToTheNoticeService() {
        List<Analysis> entered = List.of(mock(Analysis.class), mock(Analysis.class));

        controller.sendStatResultNotifications(entered);

        verify(statPriorityNotificationService).notifyStatResults(entered);
    }

    @Test
    public void aNoticeThatFails_leavesTheSavedResultsAlone() {
        List<Analysis> entered = List.of(mock(Analysis.class));
        doThrow(new IllegalStateException("bell down")).when(statPriorityNotificationService)
                .notifyStatResults(entered);

        controller.sendStatResultNotifications(entered);

        verify(statPriorityNotificationService).notifyStatResults(entered);
    }
}
