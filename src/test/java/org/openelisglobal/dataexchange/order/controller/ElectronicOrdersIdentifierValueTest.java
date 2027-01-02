package org.openelisglobal.dataexchange.order.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IRead;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import java.util.Date;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.ElectronicOrderRequests;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderDisplayItem;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

public class ElectronicOrdersIdentifierValueTest {

    private static final String OE_FHIR_SYSTEM = "https://openelis-global.org";
    private static final String PATIENT_UUID = "11111111-2222-3333-4444-555555555555";
    private static final String ORDER_NUMBER = "ORD-100";

    private Object originalFactory;
    private Object originalMessageUtil;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProperties = mock(DefaultConfigurationProperties.class);
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProperties);
        when(configProperties.getPropertyValue(Property.AmbiguousDateHolder)).thenReturn("X");
        when(configProperties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:languages/message");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setUseCodeAsDefaultMessage(true);
        MessageUtil.setMessageSource(messageSource);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    public void restController_readsPassportAndSubjectNumberFromIdentifierValue() {
        org.hl7.fhir.r4.model.Patient fhirPatient = fhirPatient("P-98765", "SUB-4321");
        RestElectronicOrdersController controller = wireController(new RestElectronicOrdersController(), fhirPatient,
                "DB-SUB-1");

        ElectronicOrderDisplayItem item = ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem",
                electronicOrder(), true);

        assertNull(item.getWarnings());
        assertEquals("P-98765", item.getPassportNumber());
        assertEquals("SUB-4321", item.getSubjectNumber());
    }

    @Test
    public void restController_preservesExistingSubjectNumberWhenFhirIdentifierValueIsBlank() {
        org.hl7.fhir.r4.model.Patient fhirPatient = fhirPatient(null, "   ");
        RestElectronicOrdersController controller = wireController(new RestElectronicOrdersController(), fhirPatient,
                "DB-SUB-1");

        ElectronicOrderDisplayItem item = ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem",
                electronicOrder(), true);

        assertNull(item.getWarnings());
        assertEquals("DB-SUB-1", item.getSubjectNumber());
    }

    @Test
    public void mvcController_readsPassportAndSubjectNumberFromIdentifierValue() {
        org.hl7.fhir.r4.model.Patient fhirPatient = fhirPatient("P-11111", "SUB-2222");
        ElectronicOrdersController controller = wireController(new ElectronicOrdersController(), fhirPatient,
                "DB-SUB-2");

        ElectronicOrderDisplayItem item = ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem",
                electronicOrder(), true);

        assertNull(item.getWarnings());
        assertEquals("P-11111", item.getPassportNumber());
        assertEquals("SUB-2222", item.getSubjectNumber());
    }

    @Test
    public void mvcController_preservesExistingSubjectNumberWhenFhirIdentifierValueIsBlank() {
        org.hl7.fhir.r4.model.Patient fhirPatient = fhirPatient("", null);
        ElectronicOrdersController controller = wireController(new ElectronicOrdersController(), fhirPatient,
                "DB-SUB-2");

        ElectronicOrderDisplayItem item = ReflectionTestUtils.invokeMethod(controller, "convertToDisplayItem",
                electronicOrder(), true);

        assertNull(item.getWarnings());
        assertEquals("DB-SUB-2", item.getSubjectNumber());
    }

    @SuppressWarnings("unchecked")
    private <T> T wireController(T controller, org.hl7.fhir.r4.model.Patient fhirPatient, String dbSubjectNumber) {
        StatusOfSampleService statusService = mock(StatusOfSampleService.class);
        StatusOfSample entered = mock(StatusOfSample.class);
        when(entered.getDefaultLocalizedName()).thenReturn("Entered");
        when(statusService.get(any())).thenReturn(entered);

        PatientService patientService = mock(PatientService.class);
        when(patientService.getSubjectNumber(any(Patient.class))).thenReturn(dbSubjectNumber);

        IGenericClient fhirClient = mock(IGenericClient.class);
        IRead read = mock(IRead.class);
        IReadTyped<org.hl7.fhir.r4.model.Patient> readTyped = mock(IReadTyped.class);
        IReadExecutable<org.hl7.fhir.r4.model.Patient> readExec = mock(IReadExecutable.class);
        when(fhirClient.read()).thenReturn(read);
        when(read.resource(org.hl7.fhir.r4.model.Patient.class)).thenReturn(readTyped);
        when(readTyped.withId(PATIENT_UUID)).thenReturn(readExec);
        when(readExec.execute()).thenReturn(fhirPatient);

        FhirUtil fhirUtil = mock(FhirUtil.class);
        when(fhirUtil.getFhirParser()).thenReturn(FhirContext.forR4Cached().newJsonParser());
        when(fhirUtil.getFhirClient(any())).thenReturn(fhirClient);

        FhirConfig fhirConfig = mock(FhirConfig.class);
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");
        when(fhirConfig.getOeFhirSystem()).thenReturn(OE_FHIR_SYSTEM);

        ServiceRequest sr = new ServiceRequest();
        sr.setId("sr-1");
        sr.addIdentifier(new Identifier().setSystem("http://example-emr.org/lab-order").setValue(ORDER_NUMBER));
        sr.setSubject(new Reference("Patient/" + PATIENT_UUID));
        Bundle srBundle = new Bundle();
        srBundle.addEntry().setResource(sr);

        ElectronicOrderRequests orderRequests = new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                return srBundle;
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                return new Bundle();
            }
        };

        ReflectionTestUtils.setField(controller, "statusOfSampleService", statusService);
        ReflectionTestUtils.setField(controller, "patientService", patientService);
        ReflectionTestUtils.setField(controller, "testService", mock(TestService.class));
        ReflectionTestUtils.setField(controller, "organizationService", mock(OrganizationService.class));
        ReflectionTestUtils.setField(controller, "sampleService", mock(SampleService.class));
        ReflectionTestUtils.setField(controller, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(controller, "fhirConfig", fhirConfig);
        ReflectionTestUtils.setField(controller, "orderRequests", orderRequests);
        return controller;
    }

    private org.hl7.fhir.r4.model.Patient fhirPatient(String passport, String subjectNumber) {
        org.hl7.fhir.r4.model.Patient patient = new org.hl7.fhir.r4.model.Patient();
        patient.setId(PATIENT_UUID);
        Identifier passportId = new Identifier().setSystem("passport").setValue(passport);
        Identifier subjectId = new Identifier().setSystem(OE_FHIR_SYSTEM + "/pat_subjectNumber")
                .setValue(subjectNumber);
        patient.addIdentifier(passportId);
        patient.addIdentifier(subjectId);
        return patient;
    }

    private ElectronicOrder electronicOrder() {
        ElectronicOrder order = new ElectronicOrder();
        order.setId("1");
        order.setExternalId(ORDER_NUMBER);
        order.setStatusId("1");
        order.setType(ElectronicOrderType.FHIR);
        Patient patient = new Patient();
        Person person = new Person();
        person.setFirstName("Jane");
        person.setLastName("Doe");
        patient.setPerson(person);
        order.setPatient(patient);
        Task task = new Task();
        task.setId("task-1");
        task.setAuthoredOn(new Date());
        task.addBasedOn(new Reference("ServiceRequest/sr-1"));
        order.setData(FhirContext.forR4Cached().newJsonParser().encodeResourceToString(task));
        return order;
    }
}
