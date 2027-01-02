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

    private static final String INSTRUCTION = "Please stay at home for 7 days and call 1800 200 for advice.";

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

    /**
     * OGC-1506 FR-F6: an alert rule's instruction to the patient goes inside the
     * result message, in the "instruction with result" text.
     */
    @Test
    public void anInstructionGoesInsideTheResultMessage() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", "Mary", "SARS-CoV-2 RDT", "Positive",
                "0800 100 200", Locale.ENGLISH).withInstruction(INSTRUCTION);

        assertEquals("Kisumu Lab: Mary, your SARS-CoV-2 RDT result is Positive. " + INSTRUCTION, message.text());
        assertEquals("Kisumu Lab: your SARS-CoV-2 RDT result", message.emailSubject());
        assertEquals("Dear Mary,\n\nYour SARS-CoV-2 RDT result from Kisumu Lab is Positive.\n\n" + INSTRUCTION
                + "\n\nQuestions: 0800 100 200", message.emailBody());
    }

    @Test
    public void anInstructionToAPatientWithNoFirstNameAndNoLabContact() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", null, "Glucose", "6.3", " ",
                Locale.ENGLISH).withInstruction("Stay at home.");

        assertEquals("Kisumu Lab: your Glucose result is 6.3. Stay at home.", message.text());
        assertEquals("Your Glucose result from Kisumu Lab is 6.3.\n\nStay at home.", message.emailBody());
    }

    @Test
    public void aCorrectionCarriesTheInstructionInTheCorrectedText() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", "Mary", "Glucose", "7.1", "0800 100 200",
                Locale.ENGLISH);
        PatientResultMessage correction = message.withInstruction("Stay at home.").asCorrection();

        assertEquals("Kisumu Lab: Mary, your Glucose result has been corrected. It is now 7.1. Stay at home.",
                correction.text());
        assertEquals("Kisumu Lab: your corrected Glucose result", correction.emailSubject());
        assertEquals(
                "Dear Mary,\n\nYour Glucose result from Kisumu Lab has been corrected. It is now 7.1."
                        + " This replaces the result sent to you before.\n\nStay at home.\n\nQuestions: 0800 100 200",
                correction.emailBody());
        assertEquals("the order of the two makes no difference", correction.emailBody(),
                message.asCorrection().withInstruction("Stay at home.").emailBody());
    }

    @Test
    public void aBlankInstructionLeavesTheResultMessageAsItWas() {
        PatientResultMessage message = new PatientResultMessage("Kisumu Lab", "Mary", "Glucose", "6.3", "0800 100 200",
                Locale.ENGLISH);

        assertEquals(message.emailBody(), message.withInstruction("  ").emailBody());
        assertEquals(message.text(), message.withInstruction(null).text());
    }

    @Test
    public void anInstructionIsInTheSitesLanguage() {
        assertEquals("Labo Kisumu : Marie, votre r\u00e9sultat Glucose est 6.3. Restez chez vous.",
                new PatientResultMessage("Labo Kisumu", "Marie", "Glucose", "6.3", null, Locale.FRENCH)
                        .withInstruction("Restez chez vous.").text());
        assertEquals(
                "Labo Kisumu : votre r\u00e9sultat Glucose a \u00e9t\u00e9 corrig\u00e9. Il est maintenant 7.1."
                        + " Restez chez vous.",
                new PatientResultMessage("Labo Kisumu", "", "Glucose", "7.1", null, Locale.FRENCH).asCorrection()
                        .withInstruction("Restez chez vous.").text());
        assertEquals(
                "Hola Mar\u00eda,\n\nSu resultado de Glucosa de Lab Kisumu es 6.3.\n\nQu\u00e9dese en casa."
                        + "\n\nPreguntas: 0800 100 200",
                new PatientResultMessage("Lab Kisumu", "Mar\u00eda", "Glucosa", "6.3", "0800 100 200",
                        Locale.forLanguageTag("es")).withInstruction("Qu\u00e9dese en casa.").emailBody());
    }
}
