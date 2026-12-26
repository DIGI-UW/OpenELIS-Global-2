package org.openelisglobal.patient.validator;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.provider.query.PatientSearchResults;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.common.validator.BaseErrors;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.Errors;

public class ValidatePatientInfoTest {

    private Object originalFactory;
    private Object originalMessageUtil;
    private SearchResultsService searchResultsService;
    private DefaultConfigurationProperties configProperties;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        searchResultsService = mock(SearchResultsService.class);
        configProperties = mock(DefaultConfigurationProperties.class);
        when(factory.getBean(SearchResultsService.class)).thenReturn(searchResultsService);
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProperties);
        when(configProperties.getPropertyValue(Property.AmbiguousDateHolder)).thenReturn("X");
        when(configProperties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");
        when(configProperties.isPropertyValueEqual(Property.ALLOW_DUPLICATE_SUBJECT_NUMBERS, "false")).thenReturn(true);
        when(configProperties.isPropertyValueEqual(Property.ALLOW_DUPLICATE_NATIONAL_IDS, "false")).thenReturn(true);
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
    public void validatePatientInfo_rejectsDuplicateNationalIdWhenExistingPatientHasNullNationalId() {
        PatientSearchResults other = searchResult("2", null, null, "NAT-100", "Doe", "Jane");
        PatientSearchResults existing = searchResult("1", null, null, null, "Smith", "John");
        when(searchResultsService.getSearchResults(null, null, null, null, "NAT-100", null, null, null, null, null))
                .thenReturn(List.of(other));
        when(searchResultsService.getSearchResults(null, null, null, null, null, null, "1", null, null, null))
                .thenReturn(List.of(existing));

        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientPK("1");
        info.setNationalId("NAT-100");

        Errors errors = new BaseErrors();
        ValidatePatientInfo.validatePatientInfo(errors, info);

        assertTrue(hasError(errors, "error.duplicate.nationalId"));
    }

    @Test
    public void validatePatientInfo_rejectsDuplicateStNumberWhenExistingPatientHasNullStNumber() {
        PatientSearchResults other = searchResult("2", "ST-100", null, null, "Doe", "Jane");
        PatientSearchResults existing = searchResult("1", null, null, null, "Smith", "John");
        when(searchResultsService.getSearchResults(null, null, "ST-100", null, null, null, null, null, null, null))
                .thenReturn(List.of(other));
        when(searchResultsService.getSearchResults(null, null, null, null, null, null, "1", null, null, null))
                .thenReturn(List.of(existing));

        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientPK("1");
        info.setSTnumber("ST-100");

        Errors errors = new BaseErrors();
        ValidatePatientInfo.validatePatientInfo(errors, info);

        assertTrue(hasError(errors, "error.duplicate.STNumber"));
    }

    @Test
    public void validatePatientInfo_rejectsDuplicateSubjectNumberWhenExistingPatientHasNullSubjectNumber() {
        PatientSearchResults other = searchResult("2", null, "SUB-100", null, "Doe", "Jane");
        PatientSearchResults existing = searchResult("1", null, null, null, "Smith", "John");
        when(searchResultsService.getSearchResults(null, null, null, "SUB-100", null, null, null, null, null, null))
                .thenReturn(List.of(other));
        when(searchResultsService.getSearchResults(null, null, null, null, null, null, "1", null, null, null))
                .thenReturn(List.of(existing));

        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientPK("1");
        info.setSubjectNumber("SUB-100");

        Errors errors = new BaseErrors();
        ValidatePatientInfo.validatePatientInfo(errors, info);

        assertTrue(hasError(errors, "error.duplicate.subjectNumber"));
    }

    @Test
    public void validatePatientInfo_handlesEmptyExistingPatientLookupWithoutIndexOutOfBounds() {
        PatientSearchResults other = searchResult("2", null, null, "NAT-200", "Doe", "Jane");
        when(searchResultsService.getSearchResults(null, null, null, null, "NAT-200", null, null, null, null, null))
                .thenReturn(List.of(other));
        when(searchResultsService.getSearchResults(null, null, null, null, null, null, "999", null, null, null))
                .thenReturn(Collections.emptyList());

        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientPK("999");
        info.setNationalId("NAT-200");

        Errors errors = new BaseErrors();
        ValidatePatientInfo.validatePatientInfo(errors, info);

        assertTrue(hasError(errors, "error.duplicate.nationalId"));
    }

    @Test
    public void validatePatientInfo_allowsUnchangedNationalIdOnExistingPatient() {
        PatientSearchResults other = searchResult("2", null, null, "NAT-100", "Doe", "Jane");
        PatientSearchResults existing = searchResult("1", null, null, "NAT-100", "Smith", "John");
        when(searchResultsService.getSearchResults(null, null, null, null, "NAT-100", null, null, null, null, null))
                .thenReturn(List.of(other));
        when(searchResultsService.getSearchResults(null, null, null, null, null, null, "1", null, null, null))
                .thenReturn(List.of(existing));

        PatientManagementInfo info = new PatientManagementInfo();
        info.setPatientPK("1");
        info.setNationalId("NAT-100");

        Errors errors = new BaseErrors();
        ValidatePatientInfo.validatePatientInfo(errors, info);

        assertFalse(hasError(errors, "error.duplicate.nationalId"));
    }

    private PatientSearchResults searchResult(String patientId, String stNumber, String subjectNumber,
            String nationalId, String lastName, String firstName) {
        PatientSearchResults result = new PatientSearchResults();
        result.setPatientID(patientId);
        result.setStNumber(stNumber);
        result.setSubjectNumber(subjectNumber);
        result.setNationalId(nationalId);
        result.setLastName(lastName);
        result.setFirstName(firstName);
        return result;
    }

    private boolean hasError(Errors errors, String code) {
        return errors.getAllErrors().stream().anyMatch(error -> code.equals(error.getCode()));
    }
}
