package org.openelisglobal.notification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.notification.service.DefaultPayloadTemplates;
import org.openelisglobal.notification.service.NotificationPayloadTemplateService;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration tests for {@link NotificationPayloadTemplateService} and the
 * {@link DefaultPayloadTemplates} constants. These guard:
 * <ul>
 * <li>persistence of subject + message via {@code
 *     updatePayloadTemplateMessagesAndSubject}
 * <li>byte-for-byte parity between the Java factory defaults and the strings
 * Liquibase 036 / 037 seeded — drift here would silently break "Reset to
 * Default" against fresh databases.
 * </ul>
 */
public class NotificationPayloadTemplateServiceTest extends BaseWebContextSensitiveTest {

    private static final String SYS_USER = "1";

    @Autowired
    private NotificationPayloadTemplateService payloadTemplateService;

    @Test
    public void defaults_matchLiquibaseSeed_forReferralOut() {
        NotificationPayloadTemplate seeded = payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT);
        assertNotNull("Liquibase migration 036 must seed REFERRAL_OUT template", seeded);
        DefaultPayloadTemplates.Default factory = DefaultPayloadTemplates.forType(NotificationPayloadType.REFERRAL_OUT);
        assertNotNull("DefaultPayloadTemplates must expose REFERRAL_OUT", factory);
        assertEquals("REFERRAL_OUT factory subject must match Liquibase seed (drift breaks Reset to Default)",
                seeded.getSubjectTemplate(), factory.getSubject());
        assertEquals("REFERRAL_OUT factory message must match Liquibase seed (drift breaks Reset to Default)",
                seeded.getMessageTemplate(), factory.getMessage());
    }

    @Test
    public void defaults_matchLiquibaseSeed_forSubcontractDispatched() {
        NotificationPayloadTemplate seeded = payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.SUBCONTRACT_DISPATCHED);
        assertNotNull("Liquibase migration 037 must seed SUBCONTRACT_DISPATCHED template", seeded);
        DefaultPayloadTemplates.Default factory = DefaultPayloadTemplates
                .forType(NotificationPayloadType.SUBCONTRACT_DISPATCHED);
        assertNotNull("DefaultPayloadTemplates must expose SUBCONTRACT_DISPATCHED", factory);
        assertEquals("SUBCONTRACT_DISPATCHED factory subject must match Liquibase seed (drift breaks Reset to Default)",
                seeded.getSubjectTemplate(), factory.getSubject());
        assertEquals("SUBCONTRACT_DISPATCHED factory message must match Liquibase seed (drift breaks Reset to Default)",
                seeded.getMessageTemplate(), factory.getMessage());
    }

    /**
     * FR-D1 / FR-A14: a template naming the patient, or any field the slot does not
     * offer, is refused with the fields named and nothing is stored.
     */
    @Test
    public void aTemplateNamingThePatientOrAnUnknownFieldIsRefused() {
        NotificationPayloadTemplate seeded = payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT);
        String originalMessage = seeded.getMessageTemplate();
        NotificationPayloadTemplate update = new NotificationPayloadTemplate();
        update.setId(seeded.getId());
        update.setType(NotificationPayloadType.REFERRAL_OUT);
        update.setSubjectTemplate("Referred: [sampleAccessionNumber]");
        update.setMessageTemplate("Patient [patientFirstName] [patientLastName], lab [labName], see [wardName]");
        try {
            payloadTemplateService.updatePayloadTemplateMessagesAndSubject(update, SYS_USER);
            org.junit.Assert.fail("a patient name in the message must be refused");
        } catch (org.openelisglobal.notification.service.NotificationPayloadTemplateServiceImpl.DisallowedFieldException e) {
            assertEquals(java.util.List.of("patientFirstName", "patientLastName", "wardName"), e.getFields());
        }
        assertEquals("nothing stored", originalMessage, payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT).getMessageTemplate());
        for (NotificationPayloadType type : NotificationPayloadType.values()) {
            DefaultPayloadTemplates.Default factory = DefaultPayloadTemplates.forType(type);
            assertNotNull("every message type ships a default: " + type, factory);
            assertEquals("no identifying field in the default " + type, java.util.List.of(),
                    org.openelisglobal.notification.service.EventVariableRegistry.disallowedTokens(type,
                            factory.getSubject() + " " + factory.getMessage()));
        }
    }

    /** OGC-1503: the patient notice ships in every language the bundles carry. */
    @Test
    public void thePatientNoticeShipsInEveryLanguage() {
        DefaultPayloadTemplates.Default english = DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT);
        DefaultPayloadTemplates.Default bundledEnglish = DefaultPayloadTemplates
                .forType(NotificationPayloadType.TEST_RESULT, java.util.Locale.ENGLISH);
        assertEquals(english.getSubject(), bundledEnglish.getSubject());
        assertEquals(english.getMessage(), bundledEnglish.getMessage());

        DefaultPayloadTemplates.Default french = DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT,
                java.util.Locale.FRENCH);
        assertEquals("[labName] : vos résultats sont prêts", french.getSubject());
        assertEquals("[labName] : vos résultats sont prêts. Veuillez contacter votre clinicien ou le laboratoire.",
                french.getMessage());

        DefaultPayloadTemplates.Default spanish = DefaultPayloadTemplates.forType(NotificationPayloadType.TEST_RESULT,
                java.util.Locale.forLanguageTag("es"));
        assertEquals("[labName]: sus resultados están listos", spanish.getSubject());
        assertEquals("[labName]: sus resultados están listos. Comuníquese con su médico o con el laboratorio.",
                spanish.getMessage());
    }

    @Test
    public void updatePayloadTemplateMessagesAndSubject_persistsBothAndPreservesOtherFields() {
        NotificationPayloadTemplate seeded = payloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT);
        assertNotNull(seeded);
        Integer originalId = seeded.getId();
        String originalSubject = seeded.getSubjectTemplate();
        String originalMessage = seeded.getMessageTemplate();
        String originalExternalId = seeded.getTemplateExternalId();

        try {
            NotificationPayloadTemplate update = new NotificationPayloadTemplate();
            update.setId(originalId);
            update.setType(NotificationPayloadType.REFERRAL_OUT);
            update.setSubjectTemplate("CUSTOM SUBJECT [sampleAccessionNumber]");
            update.setMessageTemplate("CUSTOM BODY for [labName] referral [referralId]");

            payloadTemplateService.updatePayloadTemplateMessagesAndSubject(update, SYS_USER);

            NotificationPayloadTemplate reloaded = payloadTemplateService
                    .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.REFERRAL_OUT);
            assertEquals("subject must persist", "CUSTOM SUBJECT [sampleAccessionNumber]",
                    reloaded.getSubjectTemplate());
            assertEquals("message must persist", "CUSTOM BODY for [labName] referral [referralId]",
                    reloaded.getMessageTemplate());
            assertEquals("id must be unchanged (update, not insert)", originalId, reloaded.getId());
            assertEquals("templateExternalId must be untouched by message/subject save", originalExternalId,
                    reloaded.getTemplateExternalId());
        } finally {
            // BaseWebContextSensitiveTest uses Propagation.NOT_SUPPORTED — writes commit
            // and persist across tests. Restore the seeded values so the drift-guard
            // tests aren't poisoned by this method's mutations on subsequent runs.
            NotificationPayloadTemplate restore = new NotificationPayloadTemplate();
            restore.setId(originalId);
            restore.setType(NotificationPayloadType.REFERRAL_OUT);
            restore.setSubjectTemplate(originalSubject);
            restore.setMessageTemplate(originalMessage);
            payloadTemplateService.updatePayloadTemplateMessagesAndSubject(restore, SYS_USER);
        }
    }
}
