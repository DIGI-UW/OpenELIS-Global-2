package org.openelisglobal.unitofmeasure.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.unitofmeasure.dao.UnitOfMeasureDAO;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;

@RunWith(MockitoJUnitRunner.class)
public class UnitOfMeasureServiceImplTest {

    @Mock
    private UnitOfMeasureDAO unitOfMeasureDAO;

    private UnitOfMeasureServiceImpl service;

    @Before
    public void setUp() {
        service = new UnitOfMeasureServiceImpl();
        service.unitOfMeasureDAO = unitOfMeasureDAO;
    }

    @Test
    public void refreshNames_populatesUnitOfMeasureNameMapInsteadOfEmptyStrings() {
        UnitOfMeasure mgDl = buildUom("1", "mg/dL");
        UnitOfMeasure multiLine = buildUom("2", "cells/\nuL");
        when(unitOfMeasureDAO.getAll()).thenReturn(Arrays.asList(mgDl, multiLine));

        service.refreshNames();

        assertEquals("mg/dL", service.getUserLocalizedUnitOfMeasureName("1"));
        assertEquals("cells/ uL", service.getUserLocalizedUnitOfMeasureName("2"));
        assertEquals("", service.getUserLocalizedUnitOfMeasureName("999"));
    }

    @Test
    public void insert_refreshesUnitOfMeasureNameMap() {
        UnitOfMeasure initial = buildUom("1", "mg/dL");
        UnitOfMeasure added = buildUom("2", "mmol/L");
        when(unitOfMeasureDAO.getAll()).thenReturn(Collections.singletonList(initial))
                .thenReturn(Arrays.asList(initial, added));
        when(unitOfMeasureDAO.duplicateUnitOfMeasureExists(added)).thenReturn(false);
        when(unitOfMeasureDAO.insert(added)).thenReturn("2");

        service.refreshNames();
        assertEquals("", service.getUserLocalizedUnitOfMeasureName("2"));

        service.insert(added);

        assertEquals("mmol/L", service.getUserLocalizedUnitOfMeasureName("2"));
    }

    private UnitOfMeasure buildUom(String id, String name) {
        UnitOfMeasure uom = new UnitOfMeasure();
        uom.setId(id);
        uom.setUnitOfMeasureName(name);
        uom.setSysUserId("1");
        return uom;
    }
}
