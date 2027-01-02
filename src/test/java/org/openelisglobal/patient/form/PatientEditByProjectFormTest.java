package org.openelisglobal.patient.form;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PatientEditByProjectFormTest {

    @Test
    public void warningDefaultsToFalse() {
        PatientEditByProjectForm form = new PatientEditByProjectForm();
        assertEquals(Boolean.FALSE, form.getWarning());
    }

    @Test
    public void warningCanBeSet() {
        PatientEditByProjectForm form = new PatientEditByProjectForm();
        form.setWarning(true);
        assertTrue(form.getWarning());
        form.setWarning(false);
        assertFalse(form.getWarning());
    }
}
