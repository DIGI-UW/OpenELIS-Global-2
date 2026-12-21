package org.openelisglobal.panel.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Test;
import org.mockito.InOrder;
import org.openelisglobal.audittrail.dao.AuditTrailService;
import org.openelisglobal.panel.dao.PanelDAO;
import org.openelisglobal.panel.daoimpl.PanelDAOImpl;
import org.openelisglobal.panel.valueholder.Panel;
import org.springframework.test.util.ReflectionTestUtils;

public class PanelCacheInvalidationTest {

    @After
    public void tearDown() {
        new PanelDAOImpl().clearIDMaps();
    }

    @Test
    public void clearIDMaps_clearsNameIdMapSoNewAndRemovedPanelsReload() {
        Panel oldPanel = buildPanel("1", "OldPanel", "Old description");
        Panel newPanel = buildPanel("2", "NewPanel", "New description");
        AtomicReference<List<Panel>> activePanels = new AtomicReference<>(List.of(oldPanel));

        PanelDAOImpl dao = new PanelDAOImpl() {
            @Override
            public List<Panel> getAllActivePanels() {
                return activePanels.get();
            }
        };
        dao.clearIDMaps();

        assertEquals("1", dao.getIdForPanelName("OldPanel"));
        assertEquals("OldPanel", dao.getNameForPanelId("1"));
        assertEquals("Old description", dao.getDescriptionForPanelId("1"));

        activePanels.set(List.of(newPanel));
        dao.clearIDMaps();

        assertEquals("2", dao.getIdForPanelName("NewPanel"));
        assertNull(dao.getIdForPanelName("OldPanel"));
        assertEquals("NewPanel", dao.getNameForPanelId("2"));
        assertEquals("New description", dao.getDescriptionForPanelId("2"));
    }

    @Test
    public void panelService_insertSaveAndUpdateClearMapsAfterWrite() {
        PanelDAO panelDAO = mock(PanelDAO.class);
        AuditTrailService auditTrailService = mock(AuditTrailService.class);
        PanelServiceImpl service = new PanelServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", panelDAO);
        ReflectionTestUtils.setField(service, "auditTrailService", auditTrailService);

        Panel panel = buildPanel("1", "Chemistry", "Chemistry panel");
        panel.setSysUserId("1");
        when(panelDAO.duplicatePanelExists(panel)).thenReturn(false);
        when(panelDAO.get("1")).thenReturn(Optional.of(panel));
        when(panelDAO.insert(panel)).thenReturn("1");
        when(panelDAO.update(panel)).thenReturn(panel);

        service.insert(panel);
        InOrder insertOrder = inOrder(panelDAO);
        insertOrder.verify(panelDAO).insert(panel);
        insertOrder.verify(panelDAO).clearIDMaps();

        clearInvocations(panelDAO);
        service.save(panel);
        InOrder saveOrder = inOrder(panelDAO);
        saveOrder.verify(panelDAO).update(panel);
        saveOrder.verify(panelDAO, atLeastOnce()).clearIDMaps();

        clearInvocations(panelDAO);
        service.update(panel);
        InOrder updateOrder = inOrder(panelDAO);
        updateOrder.verify(panelDAO).update(panel);
        updateOrder.verify(panelDAO).clearIDMaps();
    }

    private Panel buildPanel(String id, String name, String description) {
        Panel panel = new Panel();
        panel.setId(id);
        panel.setPanelName(name);
        panel.setDescription(description);
        return panel;
    }
}
