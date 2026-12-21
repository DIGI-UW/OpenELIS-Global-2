package org.openelisglobal.patient.controller;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.patient.form.PatientEditByProjectForm;
import org.openelisglobal.patient.saving.IPatientEditUpdate;
import org.openelisglobal.patient.saving.IPatientEntry;
import org.openelisglobal.patient.saving.IPatientEntryAfterAnalyzer;
import org.openelisglobal.patient.saving.IPatientEntryAfterSampleEntry;
import org.openelisglobal.patient.saving.IPatientSecondEntry;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class PatientByProjectAccessionerDispatchTest {

    @Mock
    private AutowireCapableBeanFactory beanFactory;
    @Mock
    private IPatientEditUpdate patientEditUpdate;
    @Mock
    private IPatientSecondEntry patientSecondEntry;
    @Mock
    private IPatientEntry patientEntry;
    @Mock
    private IPatientEntryAfterSampleEntry patientEntryAfterSampleEntry;
    @Mock
    private IPatientEntryAfterAnalyzer patientEntryAfterAnalyzer;
    @Mock
    private HttpServletRequest request;

    private AutowireCapableBeanFactory previousFactory;
    private PatientEditByProjectController controller;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);

        lenient().when(beanFactory.getBean(IPatientEditUpdate.class)).thenReturn(patientEditUpdate);
        lenient().when(beanFactory.getBean(IPatientSecondEntry.class)).thenReturn(patientSecondEntry);
        lenient().when(beanFactory.getBean(IPatientEntry.class)).thenReturn(patientEntry);
        lenient().when(beanFactory.getBean(IPatientEntryAfterSampleEntry.class))
                .thenReturn(patientEntryAfterSampleEntry);
        lenient().when(beanFactory.getBean(IPatientEntryAfterAnalyzer.class)).thenReturn(patientEntryAfterAnalyzer);

        controller = new PatientEditByProjectController();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Test
    public void saveFirstMatchingAccessioner_stopsAfterFirstMatchInsteadOfRunningSubsequentAccessioners()
            throws Exception {
        PatientEditByProjectForm form = new PatientEditByProjectForm();
        when(patientEditUpdate.canAccession()).thenReturn(true);
        when(patientEditUpdate.save()).thenReturn(IActionConstants.FWD_SUCCESS_INSERT);

        String forward = controller.saveFirstMatchingAccessioner(request, form, "1");

        assertEquals(IActionConstants.FWD_SUCCESS_INSERT, forward);
        verify(patientEditUpdate).save();
        verify(beanFactory, never()).getBean(IPatientSecondEntry.class);
        verify(beanFactory, never()).getBean(IPatientEntry.class);
        verify(beanFactory, never()).getBean(IPatientEntryAfterSampleEntry.class);
        verify(beanFactory, never()).getBean(IPatientEntryAfterAnalyzer.class);
    }

    @Test
    public void saveFirstMatchingAccessioner_fallsThroughUntilMatchingAccessionerIsFound() throws Exception {
        PatientEditByProjectForm form = new PatientEditByProjectForm();
        when(patientEditUpdate.canAccession()).thenReturn(false);
        when(patientSecondEntry.canAccession()).thenReturn(false);
        when(patientEntry.canAccession()).thenReturn(false);
        when(patientEntryAfterSampleEntry.canAccession()).thenReturn(true);
        when(patientEntryAfterSampleEntry.save()).thenReturn(IActionConstants.FWD_SUCCESS_INSERT);

        String forward = controller.saveFirstMatchingAccessioner(request, form, "1");

        assertEquals(IActionConstants.FWD_SUCCESS_INSERT, forward);
        verify(patientEditUpdate, never()).save();
        verify(patientSecondEntry, never()).save();
        verify(patientEntry, never()).save();
        verify(patientEntryAfterSampleEntry).save();
        verify(beanFactory, never()).getBean(IPatientEntryAfterAnalyzer.class);
    }
}
