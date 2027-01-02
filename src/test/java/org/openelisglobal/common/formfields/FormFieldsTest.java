package org.openelisglobal.common.formfields;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Verifies that {@link FormFields#useField(Field)} reads live values from
 * {@code ConfigurationProperties} for {@link Field#PatientRequired} and
 * {@link Field#SampleEntryReferralSiteNameRequired}, falls back cleanly when
 * uninitialized or blank, and leaves unrelated fields static (Issue #2282).
 */
@RunWith(MockitoJUnitRunner.class)
public class FormFieldsTest {

    @Mock
    private AutowireCapableBeanFactory beanFactory;
    @Mock
    private DefaultConfigurationProperties configurationProperties;

    private Object originalFactory;
    private Object originalInstance;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalInstance = ReflectionTestUtils.getField(FormFields.class, "instance");
        ReflectionTestUtils.setField(FormFields.class, "instance", null);
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        lenient().when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
        lenient().when(configurationProperties.getPropertyValueUpperCase(Property.FormFieldSet)).thenReturn("HAITI");
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(FormFields.class, "instance", originalInstance);
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void delegatesPatientRequiredAndReferralSiteNameRequiredToConfigurationProperties() {
        FormFields formFields = FormFields.getInstance();

        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn("false");
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("true");

        assertFalse(formFields.useField(Field.PatientRequired));
        assertTrue(formFields.useField(Field.SampleEntryReferralSiteNameRequired));

        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn("true");
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("false");

        assertTrue(formFields.useField(Field.PatientRequired));
        assertFalse(formFields.useField(Field.SampleEntryReferralSiteNameRequired));
    }

    @Test
    public void fallsBackToProfileDefaultWhenPropertyValueIsBlankOrNull() {
        FormFields formFields = FormFields.getInstance();

        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn(null);
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("   ");

        // Under HAITI profile: PatientRequired=true,
        // SampleEntryReferralSiteNameRequired=false
        assertTrue(formFields.useField(Field.PatientRequired));
        assertFalse(formFields.useField(Field.SampleEntryReferralSiteNameRequired));
    }

    @Test
    public void fallsBackToProfileDefaultWhenSpringContextIsUninitialized() {
        FormFields formFields = FormFields.getInstance();
        ReflectionTestUtils.setField(SpringContext.class, "factory", null);

        assertTrue(formFields.useField(Field.PatientRequired));
        assertFalse(formFields.useField(Field.SampleEntryReferralSiteNameRequired));
    }

    @Test
    public void leavesUnrelatedFieldsStatic() {
        FormFields formFields = FormFields.getInstance();

        assertTrue(formFields.useField(Field.CollectionDate));
        verify(configurationProperties, never()).getPropertyValue(Property.PATIENT_REQUIRED);
        verify(configurationProperties, never()).getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED);
    }
}
