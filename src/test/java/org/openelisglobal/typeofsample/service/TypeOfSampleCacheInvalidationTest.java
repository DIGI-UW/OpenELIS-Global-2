package org.openelisglobal.typeofsample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Test;
import org.mockito.InOrder;
import org.openelisglobal.audittrail.dao.AuditTrailService;
import org.openelisglobal.typeofsample.dao.TypeOfSampleDAO;
import org.openelisglobal.typeofsample.daoimpl.TypeOfSampleDAOImpl;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.springframework.test.util.ReflectionTestUtils;

public class TypeOfSampleCacheInvalidationTest {

    @After
    public void tearDown() {
        new TypeOfSampleDAOImpl().clearMap();
    }

    @Test
    public void daoClearMap_reloadsIdNameMapAfterUpdate() {
        TypeOfSample oldType = buildType("1", "Serum", "SER");
        TypeOfSample newType = buildType("1", "Plasma", "PLS");
        AtomicReference<List<TypeOfSample>> rows = new AtomicReference<>(List.of(oldType));

        TypeOfSampleDAOImpl dao = new TypeOfSampleDAOImpl() {
            @Override
            public List<TypeOfSample> getAllTypeOfSamples() {
                return rows.get();
            }
        };
        dao.clearMap();

        assertEquals("Serum", dao.getNameForTypeOfSampleId("1"));

        rows.set(List.of(newType));
        dao.clearMap();

        assertEquals("Plasma", dao.getNameForTypeOfSampleId("1"));
    }

    @Test
    public void clearCache_clearsServiceMapsCallsDaoClearMapAndLazilyRebuildsIdentityMap() {
        TypeOfSampleDAO dao = mock(TypeOfSampleDAO.class);
        TypeOfSampleTestService tosTestService = mock(TypeOfSampleTestService.class);
        TypeOfSampleServiceImpl service = new TypeOfSampleServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        ReflectionTestUtils.setField(service, "typeOfSampleTestService", tosTestService);

        TypeOfSample serum = buildType("1", "Serum", "SER");
        TypeOfSample plasma = buildType("2", "Plasma", "PLS");
        when(dao.getAllTypeOfSamples()).thenReturn(List.of(serum), List.of(plasma), List.of(plasma));

        assertEquals("Serum", service.getTypeOfSampleNameForId("1"));
        assertEquals("1", service.getTypeOfSampleIdForLocalAbbreviation("SER"));

        service.clearCache();
        verify(dao).clearMap();

        assertNull(service.getTypeOfSampleNameForId("1"));
        assertEquals("Plasma", service.getTypeOfSampleNameForId("2"));
        assertEquals("2", service.getTypeOfSampleIdForLocalAbbreviation("PLS"));

        TypeOfSampleTest link = new TypeOfSampleTest();
        link.setTestId("T1");
        link.setTypeOfSampleId("2");
        when(tosTestService.getAllTypeOfSampleTests()).thenReturn(Collections.singletonList(link));
        when(dao.getTypeOfSampleById("2")).thenReturn(plasma);

        List<TypeOfSample> forTest = service.getTypeOfSampleForTest("T1");
        assertNotNull(forTest);
        assertEquals(1, forTest.size());
        assertEquals("2", forTest.get(0).getId());
    }

    @Test
    public void insertSaveUpdateAndDelete_invalidateCachesAfterWrite() {
        TypeOfSampleDAO dao = mock(TypeOfSampleDAO.class);
        AuditTrailService auditTrailService = mock(AuditTrailService.class);
        TypeOfSampleServiceImpl service = new TypeOfSampleServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        ReflectionTestUtils.setField(service, "auditTrailService", auditTrailService);

        TypeOfSample oldSampleType = buildType("1", "Old Name", "OLD");
        TypeOfSample sampleType = buildType("1", "Whole Blood", "WB");
        sampleType.setSysUserId("1");
        when(dao.duplicateTypeOfSampleExists(sampleType)).thenReturn(false);
        when(dao.get("1")).thenReturn(Optional.of(sampleType));
        when(dao.insert(sampleType)).thenReturn("1");
        when(dao.update(sampleType)).thenReturn(sampleType);
        when(dao.getAllTypeOfSamples()).thenReturn(List.of(oldSampleType), List.of(sampleType));

        // Prime service cache with stale name before write
        assertEquals("Old Name", service.getTypeOfSampleNameForId("1"));

        clearInvocations(dao);
        service.insert(sampleType);
        InOrder insertOrder = inOrder(dao);
        insertOrder.verify(dao).insert(sampleType);
        insertOrder.verify(dao).clearMap();

        // Next read should see updated name because insert cleared service caches
        assertEquals("Whole Blood", service.getTypeOfSampleNameForId("1"));

        clearInvocations(dao);
        service.save(sampleType);
        InOrder saveOrder = inOrder(dao);
        saveOrder.verify(dao).update(sampleType);
        saveOrder.verify(dao, atLeastOnce()).clearMap();

        clearInvocations(dao);
        service.update(sampleType);
        InOrder updateOrder = inOrder(dao);
        updateOrder.verify(dao).update(sampleType);
        updateOrder.verify(dao).clearMap();

        clearInvocations(dao);
        service.delete(sampleType);
        InOrder deleteOrder = inOrder(dao);
        deleteOrder.verify(dao).delete(sampleType);
        deleteOrder.verify(dao).clearMap();
    }

    private TypeOfSample buildType(String id, String description, String localAbbrev) {
        TypeOfSample tos = mock(TypeOfSample.class);
        when(tos.getId()).thenReturn(id);
        when(tos.getDescription()).thenReturn(description);
        when(tos.getLocalizedName()).thenReturn(description);
        when(tos.getLocalAbbreviation()).thenReturn(localAbbrev);
        when(tos.getSysUserId()).thenReturn("1");
        return tos;
    }
}
