package org.openelisglobal.siteinformation.validator;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.siteinformation.form.SiteInformationForm;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.Errors;

public class SiteInformationFormValidatorTest {

    private SiteInformationFormValidator validator;

    @Before
    public void setUp() {
        validator = new SiteInformationFormValidator();
    }

    private SiteInformationForm validBaseForm() {
        SiteInformationForm form = new SiteInformationForm();
        form.setValueType("text");
        form.setSiteInfoDomainName("SiteInformation");
        form.setTag("");
        form.setValue("");
        return form;
    }

    @Test
    public void supports_shouldReturnTrueForSiteInformationFormAndFalseOtherwise() {
        assertTrue(validator.supports(SiteInformationForm.class));
        assertFalse(validator.supports(Object.class));
        assertFalse(validator.supports(null));
    }

    @Test
    public void validate_shouldRejectNullTargetWithoutThrowingNpe() {
        Errors errors = new BeanPropertyBindingResult(new SiteInformationForm(), "siteInformationForm");
        validator.validate(null, errors);
        assertTrue(errors.hasGlobalErrors());
    }

    @Test
    public void validate_shouldRejectInvalidOptionFields() {
        SiteInformationForm form = validBaseForm();
        form.setValueType("invalidType");
        form.setSiteInfoDomainName("InvalidDomain");
        form.setTag("invalidTag");

        Errors errors = new BeanPropertyBindingResult(form, "siteInformationForm");
        validator.validate(form, errors);

        assertTrue(errors.hasFieldErrors("valueType"));
        assertTrue(errors.hasFieldErrors("siteInfoDomainName"));
        assertTrue(errors.hasFieldErrors("tag"));
    }

    @Test
    public void validate_numericOnlyTag_shouldAcceptDigitsAndBlankAndRejectNonNumeric() {
        SiteInformationForm validDigits = validBaseForm();
        validDigits.setTag("numericOnly");
        validDigits.setValue("12345");
        Errors validDigitsErrors = new BeanPropertyBindingResult(validDigits, "siteInformationForm");
        validator.validate(validDigits, validDigitsErrors);
        assertFalse(validDigitsErrors.hasErrors());

        SiteInformationForm blankValue = validBaseForm();
        blankValue.setTag("numericOnly");
        blankValue.setValue("");
        Errors blankErrors = new BeanPropertyBindingResult(blankValue, "siteInformationForm");
        validator.validate(blankValue, blankErrors);
        assertFalse(blankErrors.hasErrors());

        for (String invalid : new String[] { "abc", "-123", "12.5", "12abc" }) {
            SiteInformationForm invalidForm = validBaseForm();
            invalidForm.setTag("numericOnly");
            invalidForm.setValue(invalid);
            Errors invalidErrors = new BeanPropertyBindingResult(invalidForm, "siteInformationForm");
            validator.validate(invalidForm, invalidErrors);
            assertTrue("Expected value error for: " + invalid, invalidErrors.hasFieldErrors("value"));
        }
    }

    @Test
    public void validate_booleanValueType_shouldAcceptCaseInsensitiveTrueFalseAndBlankAndRejectOthers() {
        for (String valid : new String[] { "true", "FALSE", "True", "" }) {
            SiteInformationForm validForm = validBaseForm();
            validForm.setValueType("boolean");
            validForm.setValue(valid);
            Errors errors = new BeanPropertyBindingResult(validForm, "siteInformationForm");
            validator.validate(validForm, errors);
            assertFalse("Expected no errors for boolean value: " + valid, errors.hasErrors());
        }

        for (String invalid : new String[] { "yes", "1", "hello" }) {
            SiteInformationForm invalidForm = validBaseForm();
            invalidForm.setValueType("boolean");
            invalidForm.setValue(invalid);
            Errors errors = new BeanPropertyBindingResult(invalidForm, "siteInformationForm");
            validator.validate(invalidForm, errors);
            assertTrue("Expected value error for boolean value: " + invalid, errors.hasFieldErrors("value"));
        }
    }

    @Test
    public void validate_urlTag_shouldAcceptHttpHttpsLocalhostAndBlankAndRejectMalformed() {
        for (String valid : new String[] { "https://example.com", "http://localhost:8080/fhir", "" }) {
            SiteInformationForm validForm = validBaseForm();
            validForm.setTag("url");
            validForm.setValue(valid);
            Errors errors = new BeanPropertyBindingResult(validForm, "siteInformationForm");
            validator.validate(validForm, errors);
            assertFalse("Expected no errors for url value: " + valid, errors.hasErrors());
        }

        for (String invalid : new String[] { "not-a-url", "example.com", "ftp://example.com" }) {
            SiteInformationForm invalidForm = validBaseForm();
            invalidForm.setTag("url");
            invalidForm.setValue(invalid);
            Errors errors = new BeanPropertyBindingResult(invalidForm, "siteInformationForm");
            validator.validate(invalidForm, errors);
            assertTrue("Expected value error for url value: " + invalid, errors.hasFieldErrors("value"));
        }
    }
}