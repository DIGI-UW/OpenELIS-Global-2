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
    public void validate_shouldRefuseAValueLongerThanTheColumnAndTakeOneOfExactlyItsLength() {
        SiteInformationForm atLimit = validBaseForm();
        atLimit.setValue("a".repeat(SiteInformationFormValidator.MAX_VALUE_LENGTH));
        Errors fits = new BeanPropertyBindingResult(atLimit, "siteInformationForm");
        validator.validate(atLimit, fits);
        assertFalse(fits.hasErrors());

        SiteInformationForm tooLong = validBaseForm();
        tooLong.setValue("a".repeat(SiteInformationFormValidator.MAX_VALUE_LENGTH + 1));
        Errors refused = new BeanPropertyBindingResult(tooLong, "siteInformationForm");
        validator.validate(tooLong, refused);
        assertTrue(refused.hasFieldErrors("value"));
        assertTrue("error.SiteInformation.tooLong".equals(refused.getFieldError("value").getCode()));
    }

    @Test
    public void validate_numericOnlyTag_shouldAcceptThePhoneFormatPattern() {
        for (String pattern : new String[] { "xxxx-xxxx", "xxx-xxx-xxxx", "+xxx xx xxx xxxx" }) {
            SiteInformationForm phoneFormat = validBaseForm();
            phoneFormat.setTag("numericOnly");
            phoneFormat.setValue(pattern);
            Errors errors = new BeanPropertyBindingResult(phoneFormat, "siteInformationForm");
            validator.validate(phoneFormat, errors);
            assertFalse("Expected no errors for phone format: " + pattern, errors.hasErrors());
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
        for (String valid : new String[] { "https://example.com", "http://localhost:8080/fhir",
                "http://emr.hospital.local:8080/openmrs", "http://emr.lan/openmrs", "http://emr.internal/fhir",
                "http://openmrs:8080", "" }) {
            SiteInformationForm validForm = validBaseForm();
            validForm.setTag("url");
            validForm.setValue(valid);
            Errors errors = new BeanPropertyBindingResult(validForm, "siteInformationForm");
            validator.validate(validForm, errors);
            assertFalse("Expected no errors for url value: " + valid, errors.hasErrors());
        }

        for (String invalid : new String[] { "not-a-url", "example.com", "ftp://example.com", "http://emr..lan/x",
                "http://-emr.lan/x" }) {
            SiteInformationForm invalidForm = validBaseForm();
            invalidForm.setTag("url");
            invalidForm.setValue(invalid);
            Errors errors = new BeanPropertyBindingResult(invalidForm, "siteInformationForm");
            validator.validate(invalidForm, errors);
            assertTrue("Expected value error for url value: " + invalid, errors.hasFieldErrors("value"));
        }
    }

    @Test
    public void validate_intValueType_shouldAcceptAWholeNumberOrBlankAndRejectOthers() {
        for (String valid : new String[] { "7", "0", "120", "" }) {
            SiteInformationForm form = validBaseForm();
            form.setValueType("int");
            form.setValue(valid);
            Errors errors = new BeanPropertyBindingResult(form, "siteInformationForm");
            validator.validate(form, errors);
            assertFalse("Expected no errors for whole number: " + valid, errors.hasErrors());
        }
        for (String invalid : new String[] { "two", "1.5", "-3", "7 days" }) {
            SiteInformationForm form = validBaseForm();
            form.setValueType("int");
            form.setValue(invalid);
            Errors errors = new BeanPropertyBindingResult(form, "siteInformationForm");
            validator.validate(form, errors);
            assertTrue("Expected an error for: " + invalid, errors.hasFieldErrors("value"));
            org.junit.Assert.assertEquals("siteInfo.number.nonnumber", errors.getFieldError("value").getCode());
        }
    }
}
