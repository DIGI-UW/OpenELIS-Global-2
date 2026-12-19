package org.openelisglobal.coldstorage.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.coldstorage.dao.CorrectiveActionDAO;
import org.openelisglobal.coldstorage.valueholder.CorrectiveAction;
import org.openelisglobal.coldstorage.valueholder.CorrectiveActionStatus;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;

@RunWith(MockitoJUnitRunner.class)
public class CorrectiveActionServiceImplTest {

    @Mock
    private CorrectiveActionDAO correctiveActionDAO;

    @Mock
    private FreezerService freezerService;

    @Mock
    private SystemUserService systemUserService;

    @InjectMocks
    private CorrectiveActionServiceImpl service;

    @Test
    public void updateStatus_rejectsRetractedAndCompletedDirectly() {
        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionStatus(1L, CorrectiveActionStatus.RETRACTED, 1));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionStatus(1L, CorrectiveActionStatus.COMPLETED, 1));
        verify(correctiveActionDAO, never()).update(any());
    }

    @Test
    public void terminalActions_rejectDescriptionAndStatusMutations() {
        CorrectiveAction retracted = actionWithStatus(1L, CorrectiveActionStatus.RETRACTED);
        CorrectiveAction completed = actionWithStatus(2L, CorrectiveActionStatus.COMPLETED);
        when(correctiveActionDAO.get(1L)).thenReturn(Optional.of(retracted));
        when(correctiveActionDAO.get(2L)).thenReturn(Optional.of(completed));

        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionStatus(1L, CorrectiveActionStatus.PENDING, 1));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionDescription(1L, "tampered", 1));
        assertThrows(IllegalArgumentException.class, () -> service.completeCorrectiveAction(1L, 1, "notes"));

        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionStatus(2L, CorrectiveActionStatus.IN_PROGRESS, 1));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateCorrectiveActionDescription(2L, "tampered", 1));
        assertThrows(IllegalArgumentException.class, () -> service.completeCorrectiveAction(2L, 1, "notes"));

        verify(correctiveActionDAO, never()).update(any());
    }

    @Test
    public void retract_rejectsAlreadyRetractedAndBlankReason_allowsRetractingCompleted() {
        CorrectiveAction retracted = actionWithStatus(1L, CorrectiveActionStatus.RETRACTED);
        CorrectiveAction completed = actionWithStatus(2L, CorrectiveActionStatus.COMPLETED);
        SystemUser admin = new SystemUser();
        admin.setId("1");

        when(correctiveActionDAO.get(1L)).thenReturn(Optional.of(retracted));
        when(correctiveActionDAO.get(2L)).thenReturn(Optional.of(completed));
        when(systemUserService.get("1")).thenReturn(admin);

        assertThrows(IllegalArgumentException.class, () -> service.retractCorrectiveAction(2L, 1, "   "));
        assertThrows(IllegalArgumentException.class, () -> service.retractCorrectiveAction(1L, 1, "duplicate"));

        CorrectiveAction result = service.retractCorrectiveAction(2L, 1, "Logged on wrong freezer");
        assertEquals(CorrectiveActionStatus.RETRACTED, result.getStatus());
        assertNotNull(result.getRetractedAt());
        assertEquals("Logged on wrong freezer", result.getRetractionReason());
        verify(correctiveActionDAO).update(completed);
    }

    private static CorrectiveAction actionWithStatus(Long id, CorrectiveActionStatus status) {
        CorrectiveAction action = new CorrectiveAction();
        action.setId(id);
        action.setStatus(status);
        return action;
    }
}