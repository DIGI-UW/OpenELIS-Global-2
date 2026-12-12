package org.openelisglobal.patient.form;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PatientEntryByProjectFormTest {

    @Test
    public void trimsSubjectNumbers() {
        PatientEntryByProjectForm form = new PatientEntryByProjectForm();
        form.setSubjectNumber("  AB123 ");
        form.setSiteSubjectNumber("\tXY9\n");
        assertEquals("AB123", form.getSubjectNumber());
        assertEquals("XY9", form.getSiteSubjectNumber());
    }

    @Test
    public void trimsNames() {
        PatientEntryByProjectForm form = new PatientEntryByProjectForm();
        form.setFirstName(" Asha ");
        form.setLastName("Rao  ");
        assertEquals("Asha", form.getFirstName());
        assertEquals("Rao", form.getLastName());
    }

    @Test
    public void keepsNullAsNull() {
        PatientEntryByProjectForm form = new PatientEntryByProjectForm();
        form.setSubjectNumber(null);
        assertNull(form.getSubjectNumber());
    }

    @Test
    public void editFormInheritsTrimming() {
        PatientEditByProjectForm form = new PatientEditByProjectForm();
        form.setFirstName(" Asha ");
        assertEquals("Asha", form.getFirstName());
    }
}
