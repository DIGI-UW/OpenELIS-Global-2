package org.openelisglobal.notification.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.delivery.service.DeliveryOutboxService;
import org.openelisglobal.delivery.service.DeliveryRequest;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.notification.valueholder.AnalysisNotificationConfig;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationMethod;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationNature;
import org.openelisglobal.notification.valueholder.NotificationConfigOption.NotificationPersonType;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate;
import org.openelisglobal.notification.valueholder.NotificationPayloadTemplate.NotificationPayloadType;
import org.openelisglobal.notification.valueholder.NotificationRecipientType;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.security.DaemonContextExecutor;
import org.openelisglobal.testresultsview.service.ClientResultsViewInfoService;
import org.openelisglobal.testresultsview.valueholder.ClientResultsViewBean;

@RunWith(MockitoJUnitRunner.class)
public class TestNotificationServiceImplUnitTest {

    @Mock
    private ClientResultsViewInfoService clientResultsViewInfoService;
    @Mock
    private NotificationPayloadTemplateService notificationPayloadTemplateService;
    @Mock
    private SampleHumanService sampleHumanService;
    @Mock
    private DictionaryService dictionaryService;
    @Mock
    private TestNotificationConfigService testNotificationConfigService;
    @Mock
    private AnalysisNotificationConfigService analysisNotificationConfigService;
    @Mock
    private UserContextHolder userContextHolder;
    @Mock
    private DaemonContextExecutor daemonContextExecutor;
    @Mock
    private DeliveryOutboxService deliveryOutboxService;
    @Mock
    private ConfigurationProperties configurationProperties;

    @InjectMocks
    private TestNotificationServiceImpl service;

    private Sample sample;
    private Result result;

    @Before
    public void setUp() {
        sample = new Sample();
        sample.setAccessionNumber("ACC-1001");

        SampleItem sampleItem = new SampleItem();
        sampleItem.setSample(sample);

        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setDescription("HIV Viral Load");

        Analysis analysis = new Analysis();
        analysis.setId("101");
        analysis.setSampleItem(sampleItem);
        analysis.setTest(test);

        result = new Result();
        result.setAnalysis(analysis);
        result.setResultType("N");
        result.setValue("42");

        AnalysisNotificationConfig config = new AnalysisNotificationConfig();
        config.setAnalysis(analysis);
        config.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PATIENT).setActive(true);
        config.getOptionFor(NotificationNature.RESULT_VALIDATION, NotificationMethod.EMAIL,
                NotificationPersonType.PROVIDER).setActive(true);

        NotificationPayloadTemplate template = new NotificationPayloadTemplate();
        template.setSubjectTemplate("Results for [testName]");
        template.setMessageTemplate("Result: [testResult]");

        when(analysisNotificationConfigService.getAnalysisNotificationConfigForAnalysisId("101"))
                .thenReturn(Optional.of(config));
        when(clientResultsViewInfoService.save(any(ClientResultsViewBean.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(deliveryOutboxService.isChannelSetUp(NotificationChannel.EMAIL)).thenReturn(true);
        when(configurationProperties.getPropertyValue(Property.SiteName)).thenReturn("Central Lab");
        when(deliveryOutboxService.isChannelSetUp(NotificationChannel.SMS)).thenReturn(true);
        when(notificationPayloadTemplateService
                .getSystemDefaultPayloadTemplateForType(NotificationPayloadType.TEST_RESULT)).thenReturn(template);
    }

    @Test
    public void missingProvider_doesNotAbortQueueingPatientEmailNotification() {
        Person patientPerson = new Person();
        patientPerson.setId("1");
        patientPerson.setFirstName("Mary");
        patientPerson.setLastName("Kila");
        patientPerson.setEmail("mary.kila@example.org");
        Patient patient = new Patient();
        patient.setPerson(patientPerson);

        when(sampleHumanService.getPatientForSample(sample)).thenReturn(patient);
        when(sampleHumanService.getProviderForSample(sample)).thenReturn(null);

        service.createAndSendNotificationsToConfiguredSources(NotificationNature.RESULT_VALIDATION, result);

        ArgumentCaptor<DeliveryRequest> captor = ArgumentCaptor.forClass(DeliveryRequest.class);
        verify(deliveryOutboxService).enqueue(captor.capture());
        DeliveryRequest request = captor.getValue();
        assertEquals(NotificationRecipientType.PATIENT, request.getRecipientType());
        assertEquals("mary.kila@example.org", request.getRecipientEmail());
    }

    @Test
    public void missingPatient_doesNotAbortQueueingProviderEmailNotification() {
        Person providerPerson = new Person();
        providerPerson.setId("2");
        providerPerson.setFirstName("Alex");
        providerPerson.setLastName("Smith");
        providerPerson.setEmail("alex.smith@example.org");
        Provider provider = new Provider();
        provider.setPerson(providerPerson);

        when(sampleHumanService.getPatientForSample(sample)).thenReturn(null);
        when(sampleHumanService.getProviderForSample(sample)).thenReturn(provider);

        service.createAndSendNotificationsToConfiguredSources(NotificationNature.RESULT_VALIDATION, result);

        ArgumentCaptor<DeliveryRequest> captor = ArgumentCaptor.forClass(DeliveryRequest.class);
        verify(deliveryOutboxService).enqueue(captor.capture());
        DeliveryRequest request = captor.getValue();
        assertEquals(NotificationRecipientType.ORDERING_PROVIDER, request.getRecipientType());
        assertEquals("alex.smith@example.org", request.getRecipientEmail());
    }
}
