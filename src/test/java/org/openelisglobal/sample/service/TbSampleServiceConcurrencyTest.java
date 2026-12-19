package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.PersonAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentitytype.service.PatientIdentityTypeService;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.patientidentitytype.valueholder.PatientIdentityType;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.requester.service.SampleRequesterService;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.sample.form.SampleTbEntryForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampleorganization.service.SampleOrganizationService;
import org.openelisglobal.sampleorganization.valueholder.SampleOrganization;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * TbSampleServiceImpl is a singleton, so two TB orders saved at the same time
 * share one instance. Each save must keep its own patient, sample and sample
 * item ids from the first step to the last (#4860), its requester rows
 * included.
 */
@RunWith(MockitoJUnitRunner.class)
public class TbSampleServiceConcurrencyTest {

    @Mock
    private PatientService patientService;
    @Mock
    private SampleService sampleService;
    @Mock
    private SampleHumanService sampleHumanService;
    @Mock
    private SampleItemService sampleItemService;
    @Mock
    private AnalysisService analysisService;
    @Mock
    private SampleOrganizationService sampleOrganizationService;
    @Mock
    private ObservationHistoryService observationHistoryService;
    @Mock
    private ObservationHistoryTypeService observationHistoryTypeService;
    @Mock
    private PersonService personService;
    @Mock
    private PersonAddressService personAddressService;
    @Mock
    private AddressPartService addressPartService;
    @Mock
    private PatientIdentityService patientIdentityService;
    @Mock
    private TestService testService;
    @Mock
    private TestSectionService testSectionService;
    @Mock
    private TypeOfSampleService typeOfSampleService;
    @Mock
    private ProviderService providerService;
    @Mock
    private OrganizationService organizationService;
    @Mock
    private IStatusService statusService;
    @Mock
    private AutowireCapableBeanFactory beanFactory;
    @Mock
    private PatientIdentityTypeService identityTypeService;
    @Mock
    private DefaultConfigurationProperties configurationProperties;
    @Mock
    private MessageSource messageSource;
    @Mock
    private SampleRequesterService sampleRequesterService;

    @InjectMocks
    private TbSampleServiceImpl service;

    private AutowireCapableBeanFactory previousFactory;
    private Object previousMessageUtilInstance;
    private TableIdService previousTableIds;

    private final Sample sampleA = sample("101");
    private final Sample sampleB = sample("102");
    private final SampleItem itemA = sampleItem("item-A");
    private final SampleItem itemB = sampleItem("item-B");

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtilInstance = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        previousTableIds = TableIdService.getInstance();
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        PatientIdentityTypeMap.reset();
        TableIdService tableIds = new TableIdService();
        tableIds.ORGANIZATION_REQUESTER_TYPE_ID = 1;
        tableIds.PROVIDER_REQUESTER_TYPE_ID = 2;
        tableIds.REFERRING_ORG_TYPE_ID = "3";
        ReflectionTestUtils.setField(TableIdService.class, "INSTANCE", tableIds);

        PatientIdentityType subjectType = new PatientIdentityType();
        subjectType.setId("type-subject");
        subjectType.setIdentityType("SUBJECT");
        lenient().when(identityTypeService.getAllPatientIdenityTypes()).thenReturn(List.of(subjectType));
        lenient().when(beanFactory.getBean(PatientIdentityTypeService.class)).thenReturn(identityTypeService);
        lenient().when(beanFactory.getBean(IStatusService.class)).thenReturn(statusService);
        lenient().when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
        lenient().when(configurationProperties.getPropertyValue(any(ConfigurationProperties.Property.class)))
                .thenReturn("X");
        lenient().when(configurationProperties.getPropertyValue(anyString())).thenReturn("human");
        lenient().when(messageSource.getMessage(anyString(), any(), anyString(), any()))
                .thenAnswer(invocation -> format(invocation.getArgument(0), invocation.getArgument(2)));
        lenient().when(messageSource.getMessage(anyString(), any(), any()))
                .thenAnswer(invocation -> format(invocation.getArgument(0), invocation.getArgument(0)));
        MessageUtil.setMessageSource(messageSource);

        lenient().when(statusService.getStatusID(any(OrderStatus.class))).thenReturn("1");
        lenient().when(statusService.getStatusID(any(SampleStatus.class))).thenReturn("1");
        lenient().when(statusService.getStatusID(any(AnalysisStatus.class))).thenReturn("1");
        lenient().when(addressPartService.getAddresPartByName("phone")).thenReturn(addressPart("part-phone"));
        lenient().when(addressPartService.getAddresPartByName("street")).thenReturn(addressPart("part-street"));
        TypeOfSample sputum = new TypeOfSample();
        sputum.setId("sample-type-1");
        sputum.setDescription("Sputum");
        lenient().when(typeOfSampleService.get(any())).thenReturn(sputum);
        ObservationHistoryType observationType = new ObservationHistoryType();
        observationType.setId("oht-1");
        lenient().when(observationHistoryTypeService.getByName(any())).thenReturn(observationType);
        TestSection tbSection = new TestSection();
        tbSection.setId("sec-tb");
        lenient().when(testSectionService.getTestSectionByName("TB")).thenReturn(tbSection);
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId("test-1");
        test.setIsReportable("Y");
        lenient().when(testService.get(any())).thenReturn(test);
        Organization site = new Organization();
        site.setId("org-1");
        lenient().when(organizationService.get(any())).thenReturn(site);
        lenient().when(personService.insert(any(Person.class))).thenReturn("person-1");
        lenient().when(providerService.insert(any(Provider.class))).thenReturn("provider-1");
        lenient().when(patientIdentityService.insert(any())).thenReturn("pid-1");

        lenient().when(patientService.insert(any(Patient.class))).thenAnswer(
                invocation -> isA(((Patient) invocation.getArgument(0)).getExternalId()) ? "patient-A" : "patient-B");
        lenient().when(sampleService.insert(any(Sample.class))).thenAnswer(
                invocation -> isA(((Sample) invocation.getArgument(0)).getAccessionNumber()) ? "101" : "102");
        lenient().when(sampleService.get("101")).thenReturn(sampleA);
        lenient().when(sampleService.get("102")).thenReturn(sampleB);
        lenient().when(sampleHumanService.getProviderForSample(sampleA)).thenReturn(provider("201"));
        lenient().when(sampleHumanService.getProviderForSample(sampleB)).thenReturn(provider("202"));
        lenient().when(sampleItemService.insert(any(SampleItem.class))).thenAnswer(
                invocation -> ((SampleItem) invocation.getArgument(0)).getSample() == sampleA ? "item-A" : "item-B");
        lenient().when(sampleItemService.get("item-A")).thenReturn(itemA);
        lenient().when(sampleItemService.get("item-B")).thenReturn(itemB);
    }

    @After
    public void tearDown() {
        PatientIdentityTypeMap.reset();
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtilInstance);
        ReflectionTestUtils.setField(TableIdService.class, "INSTANCE", previousTableIds);
    }

    @Test
    public void persistTbData_linksEveryRowToItsOwnPatientSampleAndItem() {
        assertTrue(service.persistTbData(form("SUBJ-A", "LAB-A"), mock(HttpServletRequest.class)));

        ArgumentCaptor<SampleHuman> human = ArgumentCaptor.forClass(SampleHuman.class);
        verify(sampleHumanService).insert(human.capture());
        assertEquals("101", human.getValue().getSampleId());
        assertEquals("patient-A", human.getValue().getPatientId());

        ArgumentCaptor<SampleItem> item = ArgumentCaptor.forClass(SampleItem.class);
        verify(sampleItemService).insert(item.capture());
        assertEquals(sampleA, item.getValue().getSample());

        assertEquals(Set.of(itemA), analysisItems());

        ArgumentCaptor<SampleOrganization> organization = ArgumentCaptor.forClass(SampleOrganization.class);
        verify(sampleOrganizationService).insert(organization.capture());
        assertEquals(sampleA, organization.getValue().getSample());

        assertEquals(List.of("101/1/11", "101/2/201"), requesterRows());

        ArgumentCaptor<ObservationHistory> observations = ArgumentCaptor.forClass(ObservationHistory.class);
        verify(observationHistoryService, times(8)).insert(observations.capture());
        assertTrue("the request date is kept as order entry keeps it",
                observations.getAllValues().stream().anyMatch(row -> "2026-10-01".equals(row.getValue())));
        for (ObservationHistory observation : observations.getAllValues()) {
            assertEquals("101", observation.getSampleId());
            assertEquals("patient-A", observation.getPatientId());
        }
    }

    @Test
    public void persistTbData_secondSaveDuringTheFirst_keepsEachSaveOnItsOwnIds() throws Exception {
        CountDownLatch firstPaused = new CountDownLatch(1);
        CountDownLatch secondDone = new CountDownLatch(1);
        when(sampleHumanService.insert(any(SampleHuman.class))).thenAnswer(invocation -> {
            if ("101".equals(((SampleHuman) invocation.getArgument(0)).getSampleId())) {
                firstPaused.countDown();
                assertTrue("the second save did not finish", secondDone.await(10, TimeUnit.SECONDS));
                return "human-A";
            }
            return "human-B";
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor
                    .submit(() -> service.persistTbData(form("SUBJ-A", "LAB-A"), mock(HttpServletRequest.class)));
            Future<Boolean> second = executor.submit(() -> {
                assertTrue("the first save never reached its sample human", firstPaused.await(10, TimeUnit.SECONDS));
                try {
                    return service.persistTbData(form("SUBJ-B", "LAB-B"), mock(HttpServletRequest.class));
                } finally {
                    secondDone.countDown();
                }
            });
            assertTrue(second.get(20, TimeUnit.SECONDS));
            assertTrue(first.get(20, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        ArgumentCaptor<SampleItem> items = ArgumentCaptor.forClass(SampleItem.class);
        verify(sampleItemService, times(2)).insert(items.capture());
        Set<Sample> itemSamples = new HashSet<>();
        items.getAllValues().forEach(item -> itemSamples.add(item.getSample()));
        assertEquals("each save's sample item hangs off its own sample", Set.of(sampleA, sampleB), itemSamples);

        assertEquals("each save's analysis hangs off its own sample item", Set.of(itemA, itemB), analysisItems());

        ArgumentCaptor<SampleOrganization> organizations = ArgumentCaptor.forClass(SampleOrganization.class);
        verify(sampleOrganizationService, times(2)).insert(organizations.capture());
        Set<Sample> organizationSamples = new HashSet<>();
        organizations.getAllValues().forEach(row -> organizationSamples.add(row.getSample()));
        assertEquals("each save's referring site hangs off its own sample", Set.of(sampleA, sampleB),
                organizationSamples);

        List<String> requesters = requesterRows();
        assertEquals("each save links its own site and provider", 4, requesters.size());
        assertEquals(Set.of("101/1/11", "101/2/201", "102/1/11", "102/2/202"), new HashSet<>(requesters));

        ArgumentCaptor<ObservationHistory> observations = ArgumentCaptor.forClass(ObservationHistory.class);
        verify(observationHistoryService, times(16)).insert(observations.capture());
        List<String> pairs = new ArrayList<>();
        observations.getAllValues().forEach(row -> pairs.add(row.getSampleId() + "/" + row.getPatientId()));
        assertEquals(8, pairs.stream().filter("101/patient-A"::equals).count());
        assertEquals(8, pairs.stream().filter("102/patient-B"::equals).count());
    }

    private List<String> requesterRows() {
        ArgumentCaptor<SampleRequester> requesters = ArgumentCaptor.forClass(SampleRequester.class);
        verify(sampleRequesterService, atLeastOnce()).insert(requesters.capture());
        List<String> rows = new ArrayList<>();
        requesters.getAllValues().forEach(
                row -> rows.add(row.getSampleId() + "/" + row.getRequesterTypeId() + "/" + row.getRequesterId()));
        return rows;
    }

    private Set<SampleItem> analysisItems() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Analysis>> analyses = ArgumentCaptor.forClass(List.class);
        verify(analysisService, atLeastOnce()).insertAll(analyses.capture());
        Set<SampleItem> items = new HashSet<>();
        analyses.getAllValues().forEach(list -> list.forEach(analysis -> items.add(analysis.getSampleItem())));
        return items;
    }

    private static boolean isA(String value) {
        return value != null && value.endsWith("-A");
    }

    private static Object format(String key, Object fallback) {
        if ("date.format".equals(key) || "date.format.formatKey".equals(key)) {
            return "yyyy-MM-dd";
        }
        if ("dateTime.format".equals(key) || "timestamp.format.formatKey".equals(key)) {
            return "yyyy-MM-dd HH:mm";
        }
        if ("time.format".equals(key) || "time.format.formatKey".equals(key)) {
            return "HH:mm";
        }
        return fallback;
    }

    private static Sample sample(String id) {
        Sample sample = new Sample();
        sample.setId(id);
        return sample;
    }

    private static SampleItem sampleItem(String id) {
        SampleItem item = new SampleItem();
        item.setId(id);
        return item;
    }

    private static Provider provider(String personId) {
        Person person = new Person();
        person.setId(personId);
        Provider provider = new Provider();
        provider.setPerson(person);
        return provider;
    }

    private static AddressPart addressPart(String id) {
        AddressPart part = new AddressPart();
        part.setId(id);
        return part;
    }

    private static SampleTbEntryForm form(String subjectNumber, String labNo) {
        SampleTbEntryForm form = new SampleTbEntryForm();
        form.setTbSubjectNumber(subjectNumber);
        form.setLabNo(labNo);
        form.setPatientFirstName("Jane");
        form.setPatientLastName("Doe");
        form.setPatientBirthDate("1990-01-01");
        form.setPatientGender("F");
        form.setPatientPhone("555-1234");
        form.setPatientAddress("123 Health St");
        form.setProviderFirstName("Dr");
        form.setProviderLastName("Smith");
        form.setRequestDate("2026-10-01");
        form.setReceivedDate("2026-10-02");
        form.setTbSpecimenNature("sputum-nature");
        form.setNewSelectedTests(List.of("test-1"));
        form.setReferringSiteCode("11");
        form.setSysUserId("user-1");
        form.setTbOrderReason("1478");
        form.setTbDiagnosticReason("1480");
        form.setTbFollowupReason("1485");
        form.setTbAspect("1493");
        form.setTbFollowupPeriodLine1("period-1");
        form.setTbFollowupPeriodLine2("period-2");
        form.setSelectedTbMethod("1488");
        return form;
    }
}
