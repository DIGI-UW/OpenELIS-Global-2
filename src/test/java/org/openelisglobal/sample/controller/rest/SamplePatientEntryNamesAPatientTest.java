package org.openelisglobal.sample.controller.rest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openelisglobal.patient.action.IPatientUpdate.PatientUpdateStatus;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;

/**
 * A patient on the order wins over a no-patient tick (OGC-1239): which orders
 * name a patient.
 */
public class SamplePatientEntryNamesAPatientTest {

    private static PatientManagementInfo patient(PatientUpdateStatus status, String pk, String lastName,
            String nationalId) {
        PatientManagementInfo patient = new PatientManagementInfo();
        patient.setPatientUpdateStatus(status);
        patient.setPatientPK(pk);
        patient.setLastName(lastName);
        patient.setNationalId(nationalId);
        return patient;
    }

    @Test
    public void aPatientPickedFromTheSearchIsNamed() {
        assertTrue(
                SamplePatientEntryRestController.namesAPatient(patient(PatientUpdateStatus.NO_ACTION, "42", "", "")));
    }

    @Test
    public void aNewPatientWithANameOrANationalIdIsNamed() {
        assertTrue(SamplePatientEntryRestController.namesAPatient(patient(PatientUpdateStatus.ADD, "", "Tester", "")));
        assertTrue(SamplePatientEntryRestController.namesAPatient(patient(PatientUpdateStatus.ADD, "", "", "NID-7")));
    }

    @Test
    public void anEmptyPatientBlockNamesNobody() {
        assertFalse(SamplePatientEntryRestController.namesAPatient(null));
        assertFalse(SamplePatientEntryRestController.namesAPatient(patient(PatientUpdateStatus.ADD, "", " ", "")));
        assertFalse(SamplePatientEntryRestController
                .namesAPatient(patient(PatientUpdateStatus.NO_ACTION, "", "Tester", "NID-7")));
    }
}
