package org.openelisglobal.common.rest.provider;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.common.rest.provider.bean.PatientInfoBean;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;

@RunWith(MockitoJUnitRunner.class)
public class PatientSearchPopulateRestControllerTest {

    @Mock
    private PatientService patientService;
    @Mock
    private AddressPartService addressPartService;

    private PatientSearchPopulateRestController controller;

    @Before
    public void setUp() {
        controller = new PatientSearchPopulateRestController();
        controller.patientService = patientService;
        controller.addressPartService = addressPartService;
    }

    @Test
    public void getPatientResults_returnsEmptyBeanWhenPatientIdDoesNotExist() {
        doAnswer(invocation -> {
            Patient patient = invocation.getArgument(0);
            patient.setId(null);
            return null;
        }).when(patientService).getData(any(Patient.class));

        PatientInfoBean result = controller.getPatientResults("999999");

        assertNotNull(result);
        assertNull(result.getPatientPK());
        verify(addressPartService, never()).getAll();
    }

    @Test
    public void getPatientResults_returnsEmptyBeanWhenPatientIdIsBlank() {
        PatientInfoBean result = controller.getPatientResults("");

        assertNotNull(result);
        assertNull(result.getPatientPK());
        verify(patientService, never()).getData(any(Patient.class));
        verify(addressPartService, never()).getAll();
    }
}
