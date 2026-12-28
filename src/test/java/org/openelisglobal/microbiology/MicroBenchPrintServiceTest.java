package org.openelisglobal.microbiology;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.Test;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.service.*;

public class MicroBenchPrintServiceTest {
    @Test
    public void selectedCasesReadOnlyRequestedIdsAndRejectChangedOwnership() {
        var workspace = mock(MicroCaseWorkspaceService.class);
        var access = mock(MicrobiologyCaseAccessService.class);
        var cultures = mock(MicroCultureService.class);
        var service = new MicroBenchServiceImpl(workspace, cultures,
                mock(org.openelisglobal.microbiology.dao.MicroIncomingItemDAO.class),
                mock(org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO.class),
                mock(org.openelisglobal.microbiology.dao.MicroCaseOrderDetailDAO.class), access,
                mock(MicroBenchCaseService.class));
        when(access.canReadLabUnit("reader", "unit")).thenReturn(true);
        var shell = new MicroCaseShellForm();
        shell.id = "case";
        shell.labUnitId = "unit";
        when(workspace.get("case", "reader")).thenReturn(shell);
        assertEquals(List.of("case"),
                service.selectedCases("unit", List.of("case"), "reader").stream().map(r -> r.caseId).toList());
        verify(workspace).get("case", "reader");
        verify(workspace, never()).search(any(), anyString());
        var received = new MicroCultureForm();
        received.id = "received-provenance";
        received.receivedIsolate = true;
        when(cultures.getRows("case")).thenReturn(List.of(received));
        var selected = service.selectedCases("unit", List.of("case"), "reader");
        assertEquals(1, selected.size());
        assertNull(selected.get(0).cultureId);
        assertNull(selected.get(0).culture);
        shell.labUnitId = "transferred";
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.selectedCases("unit", List.of("case"), "reader"));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.selectedCases("unit", List.of("case"), "outsider"));
    }
}
