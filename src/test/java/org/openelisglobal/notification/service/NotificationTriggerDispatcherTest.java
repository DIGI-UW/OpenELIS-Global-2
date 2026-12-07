package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.delivery.service.DeliveryOutboxService;
import org.openelisglobal.delivery.service.DeliveryRequest;
import org.openelisglobal.notification.service.recipient.NotificationRecipientResolver;
import org.openelisglobal.notification.service.recipient.Recipient;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.notification.valueholder.NotificationTriggerConfig;
import org.openelisglobal.sample.valueholder.Sample;

@RunWith(MockitoJUnitRunner.class)
public class NotificationTriggerDispatcherTest {

    @Mock
    private NotificationTriggerConfigService configService;

    @Mock
    private NotificationRecipientResolver recipientResolver;

    @Mock
    private SampleWorkflowResolver sampleWorkflowResolver;

    @Mock
    private DeliveryOutboxService outbox;

    @InjectMocks
    private NotificationTriggerDispatcher dispatcher;

    @Test
    public void fire_stripsIdentifyingTokensFromRenderedSubjectAndMessage() {
        String eventCode = "REFERRAL_OUT";
        StringBuilder identifyingPlaceholders = new StringBuilder();
        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("accession", "ACC-2026-0042");
        variables.put("testName", "Malaria RDT");
        for (String identifyingToken : EventVariableRegistry.IDENTIFYING_TOKENS) {
            identifyingPlaceholders.append(" [").append(identifyingToken).append("]");
            variables.put(identifyingToken, "PHI_SECRET_" + identifyingToken);
        }

        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate("Sample [accession] ([testName])" + identifyingPlaceholders);
        template.setMessageTemplate("Order [accession] for [testName] details:" + identifyingPlaceholders);
        template.setTemplateExternalId("HX_EXTERNAL_TEMPLATE");

        NotificationTriggerConfig config = new NotificationTriggerConfig();
        config.setEventCode(eventCode);
        config.setEnabled(true);
        config.setChannels(Set.of(NotificationChannel.EMAIL));
        config.setRecipientTypes(Set.of(NotificationRecipientType.ORDERING_PROVIDER));
        config.setPayloadTemplate(template);

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-2026-0042");
        NotificationContext context = new NotificationContext(eventCode, null, sample, null, "101", variables);

        when(configService.getByEventCode(eventCode)).thenReturn(Optional.of(config));
        when(sampleWorkflowResolver.resolveWorkflow(sample)).thenReturn("clinical");
        when(recipientResolver.resolve(NotificationRecipientType.ORDERING_PROVIDER, context))
                .thenReturn(new Recipient("Dr. Clinic", "clinic@example.org", "+15550101"));

        dispatcher.fire(context);

        ArgumentCaptor<DeliveryRequest> captor = ArgumentCaptor.forClass(DeliveryRequest.class);
        verify(outbox).enqueue(captor.capture());
        DeliveryRequest request = captor.getValue();

        assertTrue(request.getSubject().startsWith("Sample ACC-2026-0042 (Malaria RDT)"));
        assertTrue(request.getMessage().startsWith("Order ACC-2026-0042 for Malaria RDT details:"));
        assertNotNull(request.getTemplateVariables());
        assertEquals("ACC-2026-0042", request.getTemplateVariables().get("accession"));
        assertEquals("Malaria RDT", request.getTemplateVariables().get("testName"));

        for (String identifyingToken : EventVariableRegistry.IDENTIFYING_TOKENS) {
            String phiValue = "PHI_SECRET_" + identifyingToken;
            assertFalse("Subject leaked " + identifyingToken, request.getSubject().contains(phiValue));
            assertFalse("Message leaked " + identifyingToken, request.getMessage().contains(phiValue));
            assertFalse("Subject kept the placeholder for " + identifyingToken,
                    request.getSubject().contains("[" + identifyingToken + "]"));
            assertFalse("Message kept the placeholder for " + identifyingToken,
                    request.getMessage().contains("[" + identifyingToken + "]"));
            assertFalse("Template variables kept key " + identifyingToken,
                    request.getTemplateVariables().containsKey(identifyingToken));
            assertFalse("Template variables leaked value for " + identifyingToken,
                    request.getTemplateVariables().containsValue(phiValue));
        }
    }

    @Test
    public void withoutIdentifyingTokens_removesAllIdentifyingKeysAndPreservesOthers() {
        Map<String, String> input = new LinkedHashMap<>();
        input.put("accession", "ACC-100");
        input.put("testName", "HIV Viral Load");
        input.put("labName", "Central Reference Lab");
        for (String identifyingToken : EventVariableRegistry.IDENTIFYING_TOKENS) {
            input.put(identifyingToken, "SENSITIVE_" + identifyingToken);
        }

        Map<String, String> filtered = NotificationTriggerDispatcher.withoutIdentifyingTokens(input);

        assertEquals(3, filtered.size());
        assertEquals("ACC-100", filtered.get("accession"));
        assertEquals("HIV Viral Load", filtered.get("testName"));
        assertEquals("Central Reference Lab", filtered.get("labName"));
        for (String identifyingToken : EventVariableRegistry.IDENTIFYING_TOKENS) {
            assertFalse("Identifying key should be stripped: " + identifyingToken,
                    filtered.containsKey(identifyingToken));
        }

        Map<String, String> emptyFromNull = NotificationTriggerDispatcher.withoutIdentifyingTokens(null);
        assertNotNull(emptyFromNull);
        assertTrue(emptyFromNull.isEmpty());
    }

    @Test
    public void fire_handlesNullTemplateWithoutNpe() {
        String eventCode = "REFERRAL_OUT";
        NotificationTriggerConfig config = new NotificationTriggerConfig();
        config.setEventCode(eventCode);
        config.setEnabled(true);
        config.setChannels(Set.of(NotificationChannel.EMAIL));
        config.setRecipientTypes(Set.of(NotificationRecipientType.ORDERING_PROVIDER));
        config.setPayloadTemplate(null);

        Sample sample = new Sample();
        sample.setAccessionNumber("ACC-2026-0099");
        NotificationContext context = new NotificationContext(eventCode, null, sample, null, "101",
                Map.of("accession", "ACC-2026-0099"));

        when(configService.getByEventCode(eventCode)).thenReturn(Optional.of(config));
        when(sampleWorkflowResolver.resolveWorkflow(sample)).thenReturn("clinical");
        when(recipientResolver.resolve(any(), any()))
                .thenReturn(new Recipient("Dr. Clinic", "clinic@example.org", null));

        dispatcher.fire(context);

        ArgumentCaptor<DeliveryRequest> captor = ArgumentCaptor.forClass(DeliveryRequest.class);
        verify(outbox).enqueue(captor.capture());
        DeliveryRequest request = captor.getValue();

        assertEquals("", request.getSubject());
        assertEquals("", request.getMessage());
        assertNull(request.getTemplateVariables());
    }
}
