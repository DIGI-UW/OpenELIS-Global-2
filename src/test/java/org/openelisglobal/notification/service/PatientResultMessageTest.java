package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;

import java.util.Locale;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;

/**
 * OGC-1506 FR-F3: the message that carries one result to the patient, in the
 * site's language, greeting the patient by first name only.
 */
public class PatientResultMessageTest extends BaseWebContextSensitiveTest {

    @Test
    public void theTextGreetsThePatientAndEndsWithTheLabContact() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", "Mary", "Glucose", "6.3 mmol/L",
                "0800 100 200", Locale.ENGLISH);

        assertEquals("Kisumu Lab: Mary, your Glucose result is 6.3 mmol/L."
                + " Please contact your clinician or the lab (0800 100 200).", message.text());
    }

    @Test
    public void aPatientWithNoFirstNameIsNotGreetedAndNoContactLeavesItsLineOut() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", " ", "Glucose", "6.3", null,
                Locale.ENGLISH);

        assertEquals("Kisumu Lab: your Glucose result is 6.3.", message.text());
        assertEquals("Your Glucose result from Kisumu Lab is 6.3.", message.emailBody());
        assertEquals("Kisumu Lab: your Glucose result", message.emailSubject());
    }

    @Test
    public void theTextIsInTheSitesLanguage() {
        PatientResultMessage message = new PatientResultMessage("Labo Kisumu", "Marie", "Glucose", "6.3", null,
                Locale.FRENCH);

        assertEquals("Labo Kisumu : Marie, votre r\u00e9sultat Glucose est 6.3.", message.text());
    }

    @Test
    public void aCorrectionSaysTheResultWasCorrected() {
        PatientResultMessage correction = new PatientResultMessage("Kisumu Lab", "Mary", "Glucose", "7.1 mmol/L",
                "0800 100 200", Locale.ENGLISH).asCorrection();

        assertEquals("Kisumu Lab: Mary, your Glucose result has been corrected. It is now 7.1 mmol/L."
                + " Please contact your clinician or the lab (0800 100 200).", correction.text());
        assertEquals("Kisumu Lab: your corrected Glucose result", correction.emailSubject());
        assertEquals("Dear Mary,\n\nYour Glucose result from Kisumu Lab has been corrected. It is now 7.1 mmol/L."
                + " This replaces the result sent to you before.\n\nPlease contact your clinician or the lab:"
                + " 0800 100 200.", correction.emailBody());
    }

    @Test
    public void aCorrectionWithNoFirstNameIsInTheSitesLanguage() {
        PatientResultMessage correction = new PatientResultMessage("Labo Kisumu", "", "Glucose", "7.1", null,
                Locale.FRENCH).asCorrection();

        assertEquals("Labo Kisumu : votre r\u00e9sultat Glucose a \u00e9t\u00e9 corrig\u00e9. Il est maintenant 7.1.",
                correction.text());
        assertEquals("Labo Kisumu : votre r\u00e9sultat Glucose corrig\u00e9", correction.emailSubject());
    }
}
