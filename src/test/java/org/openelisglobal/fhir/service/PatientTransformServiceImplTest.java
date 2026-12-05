package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.hl7.fhir.r4.model.ContactPoint.ContactPointSystem;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.provider.query.PatientSearchResults;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class PatientTransformServiceImplTest {

    private static final String OE_SYSTEM = "https://openelis-global.org";

    private Object originalFactory;
    private PatientTransformServiceImpl service;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(org.mockito.ArgumentMatchers.any(ConfigurationProperties.Property.class)))
                .thenReturn("en");
        doReturn(configProps).when(factory).getBean(DefaultConfigurationProperties.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        FhirConfig fhirConfig = mock(FhirConfig.class);
        when(fhirConfig.getOeFhirSystem()).thenReturn(OE_SYSTEM);

        service = new PatientTransformServiceImpl();
        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void createOePatientManagementInfo_ignoresIdentifierWithNullSystemWithoutNpe() {
        Patient fhirPatient = new Patient();
        fhirPatient.addIdentifier(new Identifier().setValue("UNQUALIFIED-123"));
        fhirPatient.addIdentifier(new Identifier().setSystem(OE_SYSTEM + "/pat_nationalId").setValue("NAT-456"));
        fhirPatient.addIdentifier(new Identifier().setSystem(OE_SYSTEM + "/pat_subjectNumber").setValue("SUB-789"));
        fhirPatient.addIdentifier(new Identifier().setSystem(OE_SYSTEM + "/pat_stNumber").setValue("ST-101"));
        fhirPatient.addIdentifier(new Identifier().setSystem(OE_SYSTEM + "/pat_guid").setValue("GUID-202"));

        PatientManagementInfo info = service.createOePatientManagementInfo(fhirPatient);

        assertEquals("NAT-456", info.getNationalId());
        assertEquals("SUB-789", info.getSubjectNumber());
        assertEquals("ST-101", info.getSTnumber());
        assertEquals("GUID-202", info.getGuid());
    }

    @Test
    public void transformToOpenElisPatientSearchResults_extractsBothPhoneAndEmailAcrossTelecomEntries() {
        Patient fhirPatient = new Patient();
        fhirPatient.addTelecom().setSystem(ContactPointSystem.FAX).setValue("555-0000");
        fhirPatient.addTelecom().setSystem(ContactPointSystem.PHONE).setValue("555-1234");
        fhirPatient.addTelecom().setSystem(ContactPointSystem.EMAIL).setValue("patient@example.org");
        fhirPatient.addTelecom().setSystem(ContactPointSystem.PHONE).setValue("555-9999");

        PatientSearchResults results = service.transformToOpenElisPatientSearchResults(fhirPatient);

        assertEquals("555-1234", results.getContactPhone());
        assertEquals("patient@example.org", results.getContactEmail());
    }
}
