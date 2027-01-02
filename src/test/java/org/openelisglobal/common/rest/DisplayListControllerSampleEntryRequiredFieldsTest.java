package org.openelisglobal.common.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Verifies that {@code /rest/configuration-properties} publishes
 * {@code PatientRequired} and {@code SampleEntryReferralSiteNameRequired} from
 * {@code ConfigurationProperties} under their existing JSON keys (Issue #2282).
 */
@RunWith(MockitoJUnitRunner.class)
public class DisplayListControllerSampleEntryRequiredFieldsTest {

    @Mock
    private AutowireCapableBeanFactory beanFactory;
    @Mock
    private DefaultConfigurationProperties configurationProperties;
    @Mock
    private SiteInformationService siteInformationService;
    @Mock
    private ResultEntryAcknowledgementService acknowledgementService;
    @Mock
    private LocalizationService localizationService;

    private Object originalFactory;
    private Object originalMessageUtil;
    private DisplayListController controller;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        MessageUtil.setMessageSource(new AbstractMessageSource() {
            @Override
            protected MessageFormat resolveCode(String code, Locale locale) {
                if ("date.format.formatKey".equals(code)) {
                    return new MessageFormat("MM/dd/yyyy", locale);
                }
                if ("time.format.formatKey".equals(code)) {
                    return new MessageFormat("HH:mm", locale);
                }
                return new MessageFormat(code, locale);
            }
        });
        lenient().when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
        lenient().when(beanFactory.getBean(SiteInformationService.class)).thenReturn(siteInformationService);
        lenient().when(configurationProperties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");
        lenient().when(acknowledgementService.getCustomCriticalMessage()).thenReturn("");

        controller = new DisplayListController();
        ReflectionTestUtils.setField(controller, "useSAML", Boolean.FALSE);
        ReflectionTestUtils.setField(controller, "useSamlLoginPage", Boolean.FALSE);
        ReflectionTestUtils.setField(controller, "useOAUTH", Boolean.FALSE);
        ReflectionTestUtils.setField(controller, "useFormLogin", Boolean.TRUE);
        ReflectionTestUtils.setField(controller, "siteInformationService", siteInformationService);
        ReflectionTestUtils.setField(controller, "acknowledgementService", acknowledgementService);
        ReflectionTestUtils.setField(controller, "localizationService", localizationService);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void publishesBothRequiredFieldsWhenTrue() {
        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn("true");
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("true");

        Map<String, Object> configs = ReflectionTestUtils.invokeMethod(controller, "getConfigurationProperties");

        assertEquals("true", configs.get("PatientRequired"));
        assertEquals("true", configs.get("SampleEntryReferralSiteNameRequired"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void publishesBothRequiredFieldsWhenToggledFalse() {
        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn("false");
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("false");

        Map<String, Object> configs = ReflectionTestUtils.invokeMethod(controller, "getConfigurationProperties");

        assertEquals("false", configs.get("PatientRequired"));
        assertEquals("false", configs.get("SampleEntryReferralSiteNameRequired"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void publishesIndependentValuesForEachField() {
        when(configurationProperties.getPropertyValue(Property.PATIENT_REQUIRED)).thenReturn("true");
        when(configurationProperties.getPropertyValue(Property.SAMPLE_ENTRY_REFERRAL_SITE_NAME_REQUIRED))
                .thenReturn("false");

        Map<String, Object> configs = ReflectionTestUtils.invokeMethod(controller, "getConfigurationProperties");

        assertEquals("true", configs.get("PatientRequired"));
        assertEquals("false", configs.get("SampleEntryReferralSiteNameRequired"));
    }
}
