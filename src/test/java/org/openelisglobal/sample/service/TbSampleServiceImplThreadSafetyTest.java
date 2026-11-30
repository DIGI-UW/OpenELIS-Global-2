package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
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
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.service.PatientIdentityTypeService;
import org.openelisglobal.patientidentitytype.util.PatientIdentityTypeMap;
import org.openelisglobal.patientidentitytype.valueholder.PatientIdentityType;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class TbSampleServiceImplThreadSafetyTest {

    private static final Set<String> FORBIDDEN_STATE_FIELDS = Set.of("sampleId", "patientId", "sampleItemId");

    @Mock
    private TestSectionService testSectionService;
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
    private PatientService patientService;
    @Mock
    private ProviderService providerService;
    @Mock
    private SampleService sampleService;
    @Mock
    private SampleHumanService sampleHumanService;
    @Mock
    private SampleItemService sampleItemService;
    @Mock
    private TypeOfSampleService typeOfSampleService;
    @Mock
    private AnalysisService analysisService;
    @Mock
    private TestService testService;
    @Mock
    private OrganizationService organizationService;
    @Mock
    private SampleOrganizationService sampleOrganizationService;

    @Mock
    private IStatusService statusService;
    @Mock
    private AutowireCapableBeanFactory beanFactory;
    @Mock
    private DefaultConfigurationProperties configurationProperties;
    @Mock
    private PatientIdentityTypeService patientIdentityTypeService;
    @Mock
    private MessageSource messageSource;

    @InjectMocks
    private TbSampleServiceImpl tbSampleService;

    private AutowireCapableBeanFactory previousFactory;
    private Object previousMessageUtilInstance;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtilInstance = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        PatientIdentityTypeMap.reset();

        Mockito.lenient().when(beanFactory.getBean(IStatusService.class)).thenReturn(statusService);
        Mockito.lenient().when(beanFactory.getBean(DefaultConfigurationProperties.class))
                .thenReturn(configurationProperties);
        Mockito.lenient().when(beanFactory.getBean(PatientIdentityTypeService.class))
                .thenReturn(patientIdentityTypeService);

        Mockito.lenient().when(statusService.getStatusID(OrderStatus.Entered)).thenReturn("1");
        Mockito.lenient().when(statusService.getStatusID(SampleStatus.Entered)).thenReturn("1");
        Mockito.lenient().when(statusService.getStatusID(AnalysisStatus.NotStarted)).thenReturn("1");
        Mockito.lenient().when(configurationProperties.getPropertyValue(any(ConfigurationProperties.Property.class)))
                .thenReturn("X");
        Mockito.lenient().when(configurationProperties.getPropertyValue(anyString())).thenReturn("human");

        PatientIdentityType subjectType = new PatientIdentityType();
        subjectType.setId("subject-type-1");
        subjectType.setIdentityType("SUBJECT");
        Mockito.lenient().when(patientIdentityTypeService.getAllPatientIdenityTypes()).thenReturn(List.of(subjectType));

        Mockito.lenient().when(messageSource.getMessage(anyString(), any(), anyString(), any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if ("date.format".equals(key) || "date.format.formatKey".equals(key)) {
                return "yyyy-MM-dd";
            }
            if ("dateTime.format".equals(key) || "timestamp.format.formatKey".equals(key)) {
                return "yyyy-MM-dd HH:mm";
            }
            if ("time.format".equals(key) || "time.format.formatKey".equals(key)) {
                return "HH:mm";
            }
            return inv.getArgument(2);
        });
        Mockito.lenient().when(messageSource.getMessage(anyString(), any(), any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if ("date.format".equals(key) || "date.format.formatKey".equals(key)) {
                return "yyyy-MM-dd";
            }
            if ("dateTime.format".equals(key) || "timestamp.format.formatKey".equals(key)) {
                return "yyyy-MM-dd HH:mm";
            }
            return key;
        });
        MessageUtil.setMessageSource(messageSource);
    }

    @After
    public void tearDown() {
        PatientIdentityTypeMap.reset();
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtilInstance);
    }

    @Test
    public void testTbSampleServiceImplHasNoPerRequestStateFields() {
        List<Field> stateFields = Arrays.stream(TbSampleServiceImpl.class.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers()))
                .filter(f -> FORBIDDEN_STATE_FIELDS.contains(f.getName())).collect(Collectors.toList());

        assertTrue("TbSampleServiceImpl singleton bean must not retain per-request state fields: " + stateFields,
                stateFields.isEmpty());
    }

    @Test
    public void testTbSampleServiceImplOnlyContainsInjectedDependencies() {
        List<Field> nonInjectedInstanceFields = Arrays.stream(TbSampleServiceImpl.class.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers())).filter(f -> !f.isAnnotationPresent(Autowired.class))
                .collect(Collectors.toList());

        assertTrue("All non-static fields in singleton TbSampleServiceImpl should be Spring @Autowired dependencies: "
                + nonInjectedInstanceFields, nonInjectedInstanceFields.isEmpty());
    }

    @Test
    public void testPersistTbDataIsolatesIdsAcrossConcurrentRequests() throws Exception {
        AddressPart phonePart = new AddressPart();
        phonePart.setId("addr-phone");
        AddressPart streetPart = new AddressPart();
        streetPart.setId("addr-street");
        when(addressPartService.getAddresPartByName("phone")).thenReturn(phonePart);
        when(addressPartService.getAddresPartByName("street")).thenReturn(streetPart);
        when(personAddressService.getAddressPartsByPersonId(anyString())).thenReturn(List.of());
        when(personService.insert(any(Person.class))).thenReturn("person-1");
        when(providerService.insert(any(Provider.class))).thenReturn("provider-1");
        when(patientService.getByExternalId(anyString())).thenReturn(null);
        when(patientIdentityService.getPatitentIdentityForPatientAndType(anyString(), anyString())).thenReturn(null);
        when(patientIdentityService.insert(any(PatientIdentity.class))).thenReturn("pi-1");
        when(sampleItemService.getSampleItemsBySampleId(anyString())).thenReturn(List.of());

        org.openelisglobal.test.valueholder.Test testEntity = new org.openelisglobal.test.valueholder.Test();
        testEntity.setId("TEST-1");
        testEntity.setIsReportable("N");
        when(testService.get("TEST-1")).thenReturn(testEntity);

        TestSection tbSection = new TestSection();
        tbSection.setId("sec-tb");
        when(testSectionService.getTestSectionByName("TB")).thenReturn(tbSection);

        Organization org1 = new Organization();
        org1.setId("ORG-1");
        Organization org2 = new Organization();
        org2.setId("ORG-2");
        when(organizationService.get("ORG-1")).thenReturn(org1);
        when(organizationService.get("ORG-2")).thenReturn(org2);

        when(observationHistoryTypeService.getByName(anyString())).thenAnswer(inv -> {
            ObservationHistoryType oht = new ObservationHistoryType();
            oht.setId("type-" + inv.getArgument(0));
            return oht;
        });

        when(patientService.insert(any(Patient.class)))
                .thenAnswer(inv -> "SUB-1".equals(((Patient) inv.getArgument(0)).getExternalId()) ? "P-1" : "P-2");
        when(sampleService.insert(any(Sample.class)))
                .thenAnswer(inv -> "LAB-1".equals(((Sample) inv.getArgument(0)).getAccessionNumber()) ? "S-1" : "S-2");
        when(sampleService.get(anyString())).thenAnswer(inv -> {
            Sample s = new Sample();
            s.setId(inv.getArgument(0));
            return s;
        });

        CountDownLatch req1InsideSampleItem = new CountDownLatch(1);
        CountDownLatch req2Finished = new CountDownLatch(1);

        when(typeOfSampleService.get(anyString())).thenAnswer(inv -> {
            String specId = inv.getArgument(0);
            if ("SPEC-1".equals(specId) && req1InsideSampleItem.getCount() > 0) {
                req1InsideSampleItem.countDown();
                assertTrue("Timed out waiting for second concurrent request to finish",
                        req2Finished.await(5, TimeUnit.SECONDS));
            }
            TypeOfSample tos = new TypeOfSample();
            tos.setId(specId);
            tos.setDescription("Specimen " + specId);
            return tos;
        });
        when(sampleItemService.insert(any(SampleItem.class))).thenAnswer(
                inv -> "S-1".equals(((SampleItem) inv.getArgument(0)).getSample().getId()) ? "SI-1" : "SI-2");
        when(sampleItemService.get(anyString())).thenAnswer(inv -> {
            SampleItem item = new SampleItem();
            item.setId(inv.getArgument(0));
            return item;
        });

        Map<String, SampleHuman> humansByUser = new ConcurrentHashMap<>();
        when(sampleHumanService.insert(any(SampleHuman.class))).thenAnswer(inv -> {
            SampleHuman sh = inv.getArgument(0);
            humansByUser.put(sh.getSysUserId(), sh);
            return "sh-" + sh.getSysUserId();
        });

        Map<String, String> analysisSampleItemByUser = new ConcurrentHashMap<>();
        when(analysisService.insertAll(anyList())).thenAnswer(inv -> {
            List<Analysis> items = inv.getArgument(0);
            Analysis first = items.get(0);
            analysisSampleItemByUser.put(first.getSysUserId(), first.getSampleItem().getId());
            return List.of("a-" + first.getSysUserId());
        });

        Map<String, SampleOrganization> orgByUser = new ConcurrentHashMap<>();
        when(sampleOrganizationService.insert(any(SampleOrganization.class))).thenAnswer(inv -> {
            SampleOrganization so = inv.getArgument(0);
            orgByUser.put(so.getSysUserId(), so);
            return "so-" + so.getSysUserId();
        });

        when(observationHistoryService.getObservationHistoriesBySampleId(anyString())).thenReturn(List.of());
        Map<String, List<ObservationHistory>> obsByUser = new ConcurrentHashMap<>();
        when(observationHistoryService.insert(any(ObservationHistory.class))).thenAnswer(inv -> {
            ObservationHistory obs = inv.getArgument(0);
            obsByUser.computeIfAbsent(obs.getSysUserId(), k -> Collections.synchronizedList(new ArrayList<>()))
                    .add(obs);
            return "obs-" + obs.getSysUserId();
        });

        SampleTbEntryForm form1 = createForm("1", "SUB-1", "LAB-1", "SPEC-1", "ORG-1");
        SampleTbEntryForm form2 = createForm("2", "SUB-2", "LAB-2", "SPEC-2", "ORG-2");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> req1 = pool.submit(() -> tbSampleService.persistTbData(form1, null));
            assertTrue("First request did not reach sample item persistence in time",
                    req1InsideSampleItem.await(5, TimeUnit.SECONDS));

            Future<Boolean> req2 = pool.submit(() -> {
                try {
                    return tbSampleService.persistTbData(form2, null);
                } finally {
                    req2Finished.countDown();
                }
            });

            assertTrue(req2.get(5, TimeUnit.SECONDS));
            assertTrue(req1.get(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertRequestIds(humansByUser.get("1"), analysisSampleItemByUser.get("1"), orgByUser.get("1"),
                obsByUser.get("1"), "P-1", "S-1", "SI-1");
        assertRequestIds(humansByUser.get("2"), analysisSampleItemByUser.get("2"), orgByUser.get("2"),
                obsByUser.get("2"), "P-2", "S-2", "SI-2");
    }

    private static SampleTbEntryForm createForm(String userId, String subjectNumber, String labNo, String specId,
            String orgId) {
        SampleTbEntryForm form = new SampleTbEntryForm();
        form.setSysUserId(userId);
        form.setTbSubjectNumber(subjectNumber);
        form.setLabNo(labNo);
        form.setPatientFirstName("First" + userId);
        form.setPatientLastName("Last" + userId);
        form.setPatientBirthDate("2000-01-01");
        form.setPatientGender("M");
        form.setRequestDate("2026-10-25");
        form.setReceivedDate("2026-10-26");
        form.setTbSpecimenNature(specId);
        form.setReferringSiteCode(orgId);
        form.setNewSelectedTests(List.of("TEST-1"));
        form.setTbOrderReason("REASON-" + userId);
        return form;
    }

    private static void assertRequestIds(SampleHuman sampleHuman, String analysisSampleItemId,
            SampleOrganization sampleOrganization, List<ObservationHistory> observations, String expectedPatientId,
            String expectedSampleId, String expectedSampleItemId) {
        assertNotNull(sampleHuman);
        assertEquals(expectedPatientId, sampleHuman.getPatientId());
        assertEquals(expectedSampleId, sampleHuman.getSampleId());
        assertEquals(expectedSampleItemId, analysisSampleItemId);
        assertNotNull(sampleOrganization);
        assertEquals(expectedSampleId, sampleOrganization.getSample().getId());
        assertNotNull(observations);
        assertEquals(7, observations.size());
        for (ObservationHistory obs : observations) {
            assertEquals(expectedSampleId, obs.getSampleId());
            assertEquals(expectedPatientId, obs.getPatientId());
        }
    }
}
