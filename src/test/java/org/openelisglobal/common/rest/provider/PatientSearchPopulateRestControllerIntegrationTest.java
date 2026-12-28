package org.openelisglobal.common.rest.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.rest.provider.bean.PatientInfoBean;

/**
 * OGC-1506 FR-F1: the patient's details say whether a mobile or work phone is
 * on file, the numbers patient messages fall back to when the primary phone is
 * blank, so Enter Order warns about a missing contact only when the sender
 * would find none.
 */
public class PatientSearchPopulateRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private PatientSearchPopulateRestController controller;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/patient-details-phones.xml");
        controller = new PatientSearchPopulateRestController();
        webApplicationContext.getAutowireCapableBeanFactory().autowireBean(controller);
    }

    private JsonNode detailsOf(String patientId) {
        return new ObjectMapper().valueToTree(controller.getPatientResults(patientId));
    }

    @Test
    public void patientDetails_sayAMobileNumberIsOnFile() {
        JsonNode details = detailsOf("1");

        assertEquals("1", details.get("patientPK").asText());
        assertTrue(details.get("otherPhone").asBoolean());
    }

    @Test
    public void patientDetails_sayAWorkPhoneIsOnFile() {
        assertTrue(detailsOf("2").get("otherPhone").asBoolean());
    }

    @Test
    public void patientDetails_leaveThePrimaryPhoneToItsOwnField() {
        JsonNode details = detailsOf("3");

        assertEquals("+256 700 000001", details.get("primaryPhone").asText());
        assertFalse(details.get("otherPhone").asBoolean());
    }

    @Test
    public void anEmptyAnswerHasNoOtherPhone() {
        assertFalse(new PatientInfoBean().isOtherPhone());
    }
}
