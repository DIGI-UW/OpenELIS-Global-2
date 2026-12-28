package org.openelisglobal.sample.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.notifications.service.StatPriorityNotificationService;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.valueholder.OrderPriority;

/**
 * The order save hands a STAT order to the shared notice service, which decides
 * who is told (StatPriorityNotificationServiceTest). Here: only STAT orders go,
 * and a notice that fails never fails the save that already happened.
 */
@RunWith(MockitoJUnitRunner.class)
public class SamplePatientEntryRestControllerStatNotificationTest {

    @Mock
    private StatPriorityNotificationService statPriorityNotificationService;

    @InjectMocks
    private SamplePatientEntryRestController controller;

    @Test
    public void aStatOrder_isHandedToTheNoticeServiceByItsLabNumber() {
        controller.sendStatOrderNotifications(order(OrderPriority.STAT));

        verify(statPriorityNotificationService).notifyStatOrder("LAB-101");
    }

    @Test
    public void aRoutineOrder_raisesNoNotice() {
        controller.sendStatOrderNotifications(order(OrderPriority.ROUTINE));
        controller.sendStatOrderNotifications(null);

        verify(statPriorityNotificationService, never()).notifyStatOrder(any());
    }

    @Test
    public void aNoticeThatFails_leavesTheSavedOrderAlone() {
        doThrow(new IllegalStateException("bell down")).when(statPriorityNotificationService)
                .notifyStatOrder("LAB-101");

        controller.sendStatOrderNotifications(order(OrderPriority.STAT));

        verify(statPriorityNotificationService).notifyStatOrder("LAB-101");
    }

    private static SampleOrderItem order(OrderPriority priority) {
        SampleOrderItem order = new SampleOrderItem();
        order.setLabNo("LAB-101");
        order.setPriority(priority);
        return order;
    }
}
