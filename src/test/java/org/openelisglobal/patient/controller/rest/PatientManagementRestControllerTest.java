package org.openelisglobal.patient.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.util.PatientUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patient.valueholder.PatientContact;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.person.valueholder.Person;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

public class PatientManagementRestControllerTest extends BaseWebContextSensitiveTest {

    @Before
    public void setUp() throws Exception {
        super.setUp();
        PatientManagementRestController controller = webApplicationContext.getAutowireCapableBeanFactory()
                .createBean(PatientManagementRestController.class);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void writeEndpoints_withoutUserContext_return401() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(post("/rest/PatientManagement").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Authentication required"));

        mockMvc.perform(put("/rest/patient-id-documents/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"ID_CARD\",\"description\":\"test\"}")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));

        mockMvc.perform(delete("/rest/patient-id-documents/1")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    public void updatingAnIdDocumentThatDoesNotExist_returns404() throws Exception {
        mockMvc.perform(put("/rest/patient-id-documents/999999").contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"ID_CARD\",\"description\":\"test\"}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("not_found"));
    }

    @Test
    public void patientUtil_setSystemUserID_setsPassedUserId() {
        Patient patient = new Patient();
        patient.setPerson(new Person());
        PatientIdentity identity = new PatientIdentity();
        PatientContact contact = new PatientContact();
        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientIdentities(List.of(identity));
        info.setPatientContact(contact);

        PatientUtil.setSystemUserID(info, patient, "3");

        assertEquals("3", patient.getSysUserId());
        assertEquals("3", patient.getPerson().getSysUserId());
        assertEquals("3", identity.getSysUserId());
        assertEquals("3", contact.getSysUserId());
    }
}