package org.openelisglobal.patient.valueholder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.common.valueholder.ValueHolder;
import org.openelisglobal.common.valueholder.ValueHolderInterface;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit tests for Patient. Runs without Spring or a database. The date methods
 * call DateUtil, which needs a few site settings and the date format from
 * message_en.properties. setUp provides both, and tearDown restores the
 * originals so other tests are not affected.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class PatientEntityTest {

    private static final String IMPOSSIBLE_DATE = "13/45/1990";

    @Mock
    private AutowireCapableBeanFactory beanFactory;

    @Mock
    private DefaultConfigurationProperties configurationProperties;

    private AutowireCapableBeanFactory previousFactory;

    private Object previousMessages;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);

        when(configurationProperties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");
        when(configurationProperties.getPropertyValue(Property.DEFAULT_LANG_LOCALE)).thenReturn("en-US");

        when(configurationProperties.getPropertyValue(Property.AmbiguousDateHolder)).thenReturn("X");
        when(configurationProperties.getPropertyValue(Property.AmbiguousDateValue)).thenReturn("01");

        previousMessages = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:/languages/message");
        messages.setDefaultEncoding("UTF-8");
        messages.setUseCodeAsDefaultMessage(true);
        MessageUtil.setMessageSource(messages);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessages);
    }

    // FHIR

    @Test
    public void getFhirUuidAsString_withoutUuid_returnsEmptyString() {
        Patient patient = new Patient();

        assertEquals("", patient.getFhirUuidAsString());
    }

    @Test
    public void setFhirUuid_fillsUuidText() {
        Patient patient = new Patient();
        UUID fhirUuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

        patient.setFhirUuid(fhirUuid);

        assertEquals(fhirUuid.toString(), patient.getFhirUuidAsString());
    }

    // Person and person holder

    @Test
    public void newPatient_hasPersonHolderButNoPerson() {
        Patient patient = new Patient();

        assertNotNull("a new patient should already have a person holder", patient.getPersonHolder());
        assertNull("a new patient should not have a person yet", patient.getPerson());
    }

    @Test
    public void setPersonHolder_readsPersonFromNewHolder() {
        Patient patient = new Patient();
        Person person = new Person();
        ValueHolderInterface holder = new ValueHolder(person);

        patient.setPersonHolder(holder);

        assertSame("the person should be read from the new holder", person, patient.getPerson());
    }

    @Test
    public void setPerson_afterSetPersonHolder_storesPersonInThatHolder() {
        Patient patient = new Patient();
        ValueHolderInterface holder = new ValueHolder();
        patient.setPersonHolder(holder);
        Person person = new Person();

        patient.setPerson(person);

        assertSame("setPerson should store the person in the current holder", person, holder.getValue());
    }

    // Birth date (Timestamp) <-> birth date for display (String)

    @Test
    public void newPatient_hasNoBirthDate() {
        Patient patient = new Patient();

        assertNull("a new patient should have no birth date", patient.getBirthDate());
        assertNull("a new patient should have no birth date text", patient.getBirthDateForDisplay());
    }

    @Test
    public void setBirthDate_fillsDisplayInSiteFormat() {
        Patient patient = new Patient();
        Timestamp birthDate = Timestamp.valueOf("2011-11-14 11:11:11");

        patient.setBirthDate(birthDate);

        assertEquals("11/14/2011", patient.getBirthDateForDisplay());
    }

    @Test
    public void setBirthDate_null_setsDisplayToEmptyString() {
        Patient patient = new Patient();

        patient.setBirthDate(null);

        assertNull("the birth date should be null", patient.getBirthDate());
        assertEquals("", patient.getBirthDateForDisplay());
    }

    @Test
    public void setBirthDateForDisplay_validText_setsBirthDateAtMidnight() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("03/15/1990");

        assertEquals(Timestamp.valueOf("1990-03-15 00:00:00"), patient.getBirthDate());
        assertEquals("the display text should be kept as typed", "03/15/1990", patient.getBirthDateForDisplay());
    }

    @Test
    public void setBirthDateForDisplay_unknownDayAndMonth_keepsTextAndUsesFirstOfJanuary() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("XX/XX/1990");

        assertEquals("the display text should be kept as typed", "XX/XX/1990", patient.getBirthDateForDisplay());
        assertEquals(Timestamp.valueOf("1990-01-01 00:00:00"), patient.getBirthDate());
    }

    @Test
    public void setBirthDateForDisplay_unknownDayMonthAndYear_setsBirthDateToNull() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("XX/XX/XXXX");

        assertNull("a birth date without a year should not be saved", patient.getBirthDate());
    }

    @Test
    public void setBirthDateForDisplay_knownDayAndMonthButUnknownYear_setsBirthDateToNull() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("03/15/XXXX");

        assertNull("a birth date without a year should not be saved", patient.getBirthDate());
    }

    @Test
    public void setBirthDateForDisplay_yearLeftOut_setsBirthDateToNull() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("03/15");

        assertNull("a birth date without a year should not be saved", patient.getBirthDate());
    }

    @Test
    public void setBirthDateForDisplay_notADate_setsBirthDateToNull() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("abc");

        assertNull("text that is not a date should not become a birth date", patient.getBirthDate());
    }

    @Test
    public void setBirthDateForDisplay_emptyText_setsBirthDateToNull() {
        Patient patient = new Patient();

        patient.setBirthDateForDisplay("");

        assertNull("empty text should leave no birth date", patient.getBirthDate());
    }

    @Test
    public void birthDate_displayRoundTrip_returnsSameDate() {
        Patient patient = new Patient();
        Timestamp birthDate = Timestamp.valueOf("1990-03-15 00:00:00");
        patient.setBirthDate(birthDate);

        patient.setBirthDateForDisplay(patient.getBirthDateForDisplay());

        assertEquals(birthDate, patient.getBirthDate());
    }

    // Birth time (java.sql.Date) <-> birth time for display (String)

    @Test
    public void newPatient_hasNoBirthTime() {
        Patient patient = new Patient();

        assertNull("a new patient should have no birth time", patient.getBirthTime());
        assertNull("a new patient should have no birth time text", patient.getBirthTimeForDisplay());
    }

    @Test
    public void setBirthTime_fillsDisplayInSiteFormat() {
        Patient patient = new Patient();
        Date birthTime = Date.valueOf("2011-11-14");

        patient.setBirthTime(birthTime);

        assertEquals("11/14/2011", patient.getBirthTimeForDisplay());
    }

    @Test
    public void setBirthTime_null_setsDisplayToNull() {
        Patient patient = new Patient();

        patient.setBirthTime(null);

        assertNull("the display text should be null, not empty", patient.getBirthTimeForDisplay());
    }

    @Test
    public void setBirthTimeForDisplay_validText_setsBirthTime() {
        Patient patient = new Patient();

        patient.setBirthTimeForDisplay("11/14/2011");

        assertEquals(Date.valueOf("2011-11-14"), patient.getBirthTime());
        assertEquals("the display text should be kept as typed", "11/14/2011", patient.getBirthTimeForDisplay());
    }

    @Test
    public void setBirthTimeForDisplay_emptyOrNull_setsBirthTimeToNull() {
        Patient patient = new Patient();

        patient.setBirthTimeForDisplay("");
        assertNull("empty text should leave no birth time", patient.getBirthTime());

        patient.setBirthTimeForDisplay(null);
        assertNull("null text should leave no birth time", patient.getBirthTime());
    }

    @Test
    public void setBirthTimeForDisplay_impossibleDate_throws() {
        Patient patient = new Patient();

        assertThrows(LIMSRuntimeException.class, () -> patient.setBirthTimeForDisplay(IMPOSSIBLE_DATE));
    }

    @Test
    public void setBirthTimeForDisplay_notADate_throws() {
        Patient patient = new Patient();

        assertThrows(LIMSRuntimeException.class, () -> patient.setBirthTimeForDisplay("abc"));
    }

    // Death date (java.sql.Date) <-> death date for display (String)

    @Test
    public void newPatient_hasNoDeathDate() {
        Patient patient = new Patient();

        assertNull("a new patient should have no death date", patient.getDeathDate());
        assertNull("a new patient should have no death date text", patient.getDeathDateForDisplay());
    }

    @Test
    public void setDeathDate_fillsDisplayInSiteFormat() {
        Patient patient = new Patient();
        Date deathDate = Date.valueOf("2020-06-01");

        patient.setDeathDate(deathDate);

        assertEquals("06/01/2020", patient.getDeathDateForDisplay());
    }

    @Test
    public void setDeathDate_null_setsDisplayToNull() {
        Patient patient = new Patient();

        patient.setDeathDate(null);

        assertNull("the display text should be null, not empty", patient.getDeathDateForDisplay());
    }

    @Test
    public void setDeathDateForDisplay_validText_setsDeathDate() {
        Patient patient = new Patient();

        patient.setDeathDateForDisplay("06/01/2020");

        assertEquals(Date.valueOf("2020-06-01"), patient.getDeathDate());
        assertEquals("the display text should be kept as typed", "06/01/2020", patient.getDeathDateForDisplay());
    }

    @Test
    public void setDeathDateForDisplay_emptyOrNull_setsDeathDateToNull() {
        Patient patient = new Patient();

        patient.setDeathDateForDisplay("");
        assertNull("empty text should leave no death date", patient.getDeathDate());

        patient.setDeathDateForDisplay(null);
        assertNull("null text should leave no death date", patient.getDeathDate());
    }

    @Test
    public void setDeathDateForDisplay_impossibleDate_throws() {
        Patient patient = new Patient();

        assertThrows(LIMSRuntimeException.class, () -> patient.setDeathDateForDisplay(IMPOSSIBLE_DATE));
    }

    @Test
    public void setDeathDateForDisplay_notADate_throws() {
        Patient patient = new Patient();

        assertThrows(LIMSRuntimeException.class, () -> patient.setDeathDateForDisplay("abc"));
    }
}
