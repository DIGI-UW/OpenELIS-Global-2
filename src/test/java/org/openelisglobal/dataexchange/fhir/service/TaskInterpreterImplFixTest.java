package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.order.action.MessagePatient;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class TaskInterpreterImplFixTest {

    private Object originalFactory;
    private TaskInterpreterImpl interpreter;
    private PanelService panelService;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(ConfigurationProperties.Property.class))).thenReturn("en");
        when(configProps.getPropertyValue(ConfigurationProperties.Property.AmbiguousDateHolder)).thenReturn("X");
        doReturn(configProps).when(factory).getBean(DefaultConfigurationProperties.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        interpreter = new TaskInterpreterImpl();
        panelService = mock(PanelService.class);
        FhirConfig fhirConfig = mock(FhirConfig.class);
        when(fhirConfig.getOeFhirSystem()).thenReturn("https://openelis-global.org");

        ReflectionTestUtils.setField(interpreter, "panelService", panelService);
        ReflectionTestUtils.setField(interpreter, "fhirConfig", fhirConfig);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void createPanelFromFHIR_continuesSearchingSubsequentLoincCodingsWhenFirstReturnsNull() throws Exception {
        Panel expectedPanel = new Panel();
        expectedPanel.setId("42");
        expectedPanel.setPanelName("CBC");

        when(panelService.getPanelByLoincCode("1111-1")).thenReturn(null);
        when(panelService.getPanelByLoincCode("2222-2")).thenReturn(expectedPanel);

        ServiceRequest sr = new ServiceRequest();
        sr.setId("sr-1");
        sr.setCode(new CodeableConcept().addCoding(new Coding().setSystem("http://loinc.org").setCode("1111-1"))
                .addCoding(new Coding().setSystem("http://loinc.org").setCode("2222-2")));

        Panel resolved = interpreter.createPanelFromFHIR(sr);

        assertSame(expectedPanel, resolved);
    }

    @Test
    public void createPatientFromFHIR_readsIdentifierValueForGovmuAndPassportIdentifiers() throws Exception {
        Patient govmuPatient = new Patient();
        govmuPatient.setId("pat-1");
        govmuPatient.addIdentifier(new Identifier().setSystem("http://govmu.org").setValue("MU-987654"));
        ReflectionTestUtils.setField(interpreter, "patient", govmuPatient);

        MessagePatient mpGovmu = interpreter.createPatientFromFHIR();
        assertEquals("MU-987654", mpGovmu.getNationalId());

        Patient passportPatient = new Patient();
        passportPatient.setId("pat-2");
        passportPatient.addIdentifier(new Identifier().setSystem("passport").setValue("P-123456"));
        ReflectionTestUtils.setField(interpreter, "patient", passportPatient);

        MessagePatient mpPassport = interpreter.createPatientFromFHIR();
        assertEquals("P-123456", mpPassport.getNationalId());
    }
}
