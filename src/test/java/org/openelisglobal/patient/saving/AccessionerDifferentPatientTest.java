package org.openelisglobal.patient.saving;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.services.StatusSet;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

public class AccessionerDifferentPatientTest {

    private AutowireCapableBeanFactory previousFactory;
    private Accessioner accessioner;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(ConfigurationProperties.Property.class))).thenReturn("en");
        ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:languages/message");
        messageSource.setDefaultEncoding("UTF-8");
        MessageUtil.setMessageSource(messageSource);
        when(factory.getBean(any(Class.class)))
                .thenAnswer(inv -> mock((Class<?>) inv.getArgument(0), RETURNS_DEEP_STUBS));
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        accessioner = new Accessioner() {
            @Override
            public boolean canAccession() {
                return true;
            }

            @Override
            protected String getActionLabel() {
                return "test";
            }

            @Override
            protected void populateSampleData() {
            }
        };
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Test
    public void setADifferentPatient_sameIdDistinctStringInstances_returnsFalse() {
        StatusSet statusSet = new StatusSet();
        statusSet.setPatientId(new String("42"));
        Patient patient = new Patient();
        patient.setId(new String("42"));

        accessioner.statusSet = statusSet;
        accessioner.patientInDB = patient;
        accessioner.setADifferentPatient(false);

        assertFalse(accessioner.isADifferentPatient());
    }

    @Test
    public void setADifferentPatient_differentIds_returnsTrue() {
        StatusSet statusSet = new StatusSet();
        statusSet.setPatientId("42");
        Patient patient = new Patient();
        patient.setId("99");

        accessioner.statusSet = statusSet;
        accessioner.patientInDB = patient;
        accessioner.setADifferentPatient(false);

        assertTrue(accessioner.isADifferentPatient());
    }

    @Test
    public void setADifferentPatient_nullPatientInDb_returnsTrue() {
        StatusSet statusSet = new StatusSet();
        statusSet.setPatientId("42");

        accessioner.statusSet = statusSet;
        accessioner.patientInDB = null;
        accessioner.setADifferentPatient(false);

        assertTrue(accessioner.isADifferentPatient());
    }

    @Test
    public void setADifferentPatient_forceTrueWithMatchingIds_returnsTrue() {
        StatusSet statusSet = new StatusSet();
        statusSet.setPatientId(new String("42"));
        Patient patient = new Patient();
        patient.setId(new String("42"));

        accessioner.statusSet = statusSet;
        accessioner.patientInDB = patient;
        accessioner.setADifferentPatient(true);

        assertTrue(accessioner.isADifferentPatient());
    }
}
