package org.openelisglobal.qaevent.service;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.qaevent.dao.NceCategoryDAO;
import org.openelisglobal.qaevent.dao.NceTypeDAO;
import org.openelisglobal.qaevent.valueholder.NceCategory;
import org.openelisglobal.qaevent.valueholder.NceType;
import org.springframework.test.util.ReflectionTestUtils;

public class NceHistoricalCatalogLabelsTest {
    @Test
    public void inactiveCategoryLabelsRemainVisibleButCannotBeSelectedForNewEvents() {
        NceCategory row = new NceCategory();
        row.setId(1);
        row.setName("Historical category");
        row.setActive(false);
        NceCategoryDAO dao = mock(NceCategoryDAO.class);
        when(dao.getAllNceCategory()).thenReturn(List.of(row));
        NceCategoryServiceImpl service = new NceCategoryServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        assertEquals("Historical category", service.getSelectableCategoriesAsIdValuePairs(1).get(0).getValue());
        assertTrue(service.getActiveCategoriesAsIdValuePairs().isEmpty());
    }

    @Test
    public void anEventIsOfferedTheActiveCategoriesAndItsOwnRetiredOneOnly() {
        NceCategoryDAO dao = mock(NceCategoryDAO.class);
        when(dao.getAllNceCategory())
                .thenReturn(List.of(category(1, true), category(2, false), category(3, false), category(4, null)));
        NceCategoryServiceImpl service = new NceCategoryServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        assertEquals(List.of("1", "2", "4"), ids(service.getSelectableCategoriesAsIdValuePairs(2)));
        assertEquals(List.of("1", "4"), ids(service.getSelectableCategoriesAsIdValuePairs(null)));
    }

    @Test
    public void inactiveTypeLabelsRemainVisibleButCannotBeSelectedForNewEvents() {
        NceType row = new NceType();
        row.setId(1);
        row.setName("Historical type");
        row.setActive(false);
        NceTypeDAO dao = mock(NceTypeDAO.class);
        when(dao.getAllNceType()).thenReturn(List.of(row));
        NceTypeServiceImpl service = new NceTypeServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        assertEquals("Historical type", service.getSelectableTypesAsIdValuePairs(1).get(0).getValue());
        assertTrue(service.getActiveTypesAsIdValuePairs().isEmpty());
    }

    @Test
    public void anEventIsOfferedTheActiveTypesAndItsOwnRetiredOneOnly() {
        NceTypeDAO dao = mock(NceTypeDAO.class);
        when(dao.getAllNceType()).thenReturn(List.of(type(1, true), type(2, false), type(3, false), type(4, null)));
        NceTypeServiceImpl service = new NceTypeServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", dao);
        assertEquals(List.of("1", "3", "4"), ids(service.getSelectableTypesAsIdValuePairs(3)));
        assertEquals(List.of("1", "4"), ids(service.getSelectableTypesAsIdValuePairs(null)));
    }

    private static NceCategory category(int id, Boolean active) {
        NceCategory row = new NceCategory();
        row.setId(id);
        row.setName("Category " + id);
        row.setActive(active);
        return row;
    }

    private static NceType type(int id, Boolean active) {
        NceType row = new NceType();
        row.setId(id);
        row.setName("Type " + id);
        row.setActive(active);
        return row;
    }

    private static List<String> ids(List<IdValuePair> pairs) {
        return pairs.stream().map(IdValuePair::getId).toList();
    }
}
