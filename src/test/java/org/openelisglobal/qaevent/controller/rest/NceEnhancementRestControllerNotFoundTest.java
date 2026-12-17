package org.openelisglobal.qaevent.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.hibernate.ObjectNotFoundException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.qaevent.controller.rest.NceEnhancementRestController.AssignRequest;
import org.openelisglobal.qaevent.controller.rest.NceEnhancementRestController.HistoryEntryRequest;
import org.openelisglobal.qaevent.controller.rest.NceEnhancementRestController.NceDashboardItemDTO;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceActionLogService;
import org.openelisglobal.qaevent.service.NceAttachmentService;
import org.openelisglobal.qaevent.service.NceCategoryService;
import org.openelisglobal.qaevent.service.NceHistoryService;
import org.openelisglobal.qaevent.service.NceNumberGeneratorService;
import org.openelisglobal.qaevent.service.NceSpecimenService;
import org.openelisglobal.qaevent.service.NceTypeService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceAttachment;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

@RunWith(MockitoJUnitRunner.class)
public class NceEnhancementRestControllerNotFoundTest {

    @Mock
    private NceNumberGeneratorService nceNumberGeneratorService;
    @Mock
    private NceCategoryService nceCategoryService;
    @Mock
    private NceTypeService nceTypeService;
    @Mock
    private NCEventService ncEventService;
    @Mock
    private NceAttachmentService nceAttachmentService;
    @Mock
    private NceHistoryService nceHistoryService;
    @Mock
    private NceSpecimenService nceSpecimenService;
    @Mock
    private NceActionLogService nceActionLogService;
    @Mock
    private SystemUserService systemUserService;
    @Mock
    private SampleItemService sampleItemService;
    @Mock
    private SampleService sampleService;
    @Mock
    private AnalysisService analysisService;

    @InjectMocks
    private NceEnhancementRestController controller;

    @Test
    public void downloadAttachment_returns404WhenAttachmentNotFound() {
        when(nceAttachmentService.get(999)).thenThrow(new ObjectNotFoundException(999, NceAttachment.class.getName()));

        ResponseEntity<Resource> response = controller.downloadAttachment(999);

        assertEquals(404, response.getStatusCode().value());
    }

    @Test
    public void addHistoryEntry_returns404WhenNceNotFound() {
        when(ncEventService.get(999)).thenThrow(new ObjectNotFoundException(999, NcEvent.class.getName()));

        HistoryEntryRequest request = new HistoryEntryRequest();
        request.nceId = 999;
        request.description = "Follow-up note";

        ResponseEntity<Map<String, Object>> response = controller.addHistoryEntry(request,
                mock(HttpServletRequest.class));

        assertEquals(404, response.getStatusCode().value());
        assertEquals("NCE not found", response.getBody().get("error"));
    }

    @Test
    public void assignNce_returns404WhenNceNotFound() {
        when(ncEventService.get(999)).thenThrow(new ObjectNotFoundException(999, NcEvent.class.getName()));

        AssignRequest request = new AssignRequest();
        request.nceId = 999;
        request.assignedTo = "5";

        ResponseEntity<Map<String, Object>> response = controller.assignNce(request, mock(HttpServletRequest.class));

        assertEquals(404, response.getStatusCode().value());
        assertEquals("NCE not found", response.getBody().get("error"));
    }

    @Test
    public void assignNce_returns400WhenAssigneeNotFound() {
        NcEvent event = new NcEvent();
        event.setId(10);
        when(ncEventService.get(10)).thenReturn(event);
        when(systemUserService.get("777")).thenThrow(new ObjectNotFoundException("777", SystemUser.class.getName()));

        AssignRequest request = new AssignRequest();
        request.nceId = 10;
        request.assignedTo = "777";

        ResponseEntity<Map<String, Object>> response = controller.assignNce(request, mock(HttpServletRequest.class));

        assertEquals(400, response.getStatusCode().value());
        assertEquals("User not found", response.getBody().get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getDashboard_toleratesOrphanedSpecimenWithoutCrashing() {
        NcEvent event = new NcEvent();
        event.setId(10);
        event.setNceNumber("NCE-2026-001");
        event.setStatus("Pending");
        when(ncEventService.getAll()).thenReturn(List.of(event));

        NceSpecimen orphaned = new NceSpecimen();
        orphaned.setSampleItemId(555);
        when(nceSpecimenService.getSpecimenByNceId(10)).thenReturn(List.of(orphaned));
        when(sampleItemService.get("555")).thenThrow(new ObjectNotFoundException("555", SampleItem.class.getName()));
        when(nceAttachmentService.findByNceId(10)).thenReturn(Collections.emptyList());
        when(nceHistoryService.findByNceId(10)).thenReturn(Collections.emptyList());
        when(nceActionLogService.getNceActionLogByNceId(10)).thenReturn(Collections.emptyList());

        ResponseEntity<Map<String, Object>> response = controller.getDashboardData();

        assertEquals(200, response.getStatusCode().value());
        List<NceDashboardItemDTO> nceList = (List<NceDashboardItemDTO>) response.getBody().get("nceList");
        assertEquals(1, nceList.size());
        assertEquals(1, nceList.get(0).linkedSpecimens.size());
        assertEquals(Integer.valueOf(555), nceList.get(0).linkedSpecimens.get(0).sampleItemId);
        assertNull(nceList.get(0).linkedSpecimens.get(0).sampleType);
        assertNull(nceList.get(0).linkedSpecimens.get(0).labOrderNumber);
    }
}
