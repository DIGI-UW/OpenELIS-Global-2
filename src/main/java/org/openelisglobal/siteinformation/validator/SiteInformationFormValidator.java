package org.openelisglobal.siteinformation.validator;

import org.apache.commons.validator.GenericValidator;
import org.apache.commons.validator.routines.RegexValidator;
import org.apache.commons.validator.routines.UrlValidator;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.siteinformation.form.SiteInformationForm;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Component
public class SiteInformationFormValidator implements Validator {

    /**
     * Lab networks name their servers with dotted names under private suffixes
     * (emr.hospital.local, fhir.lan), which the public TLD list rejects; any host
     * name of dot-separated labels (letters, digits and inner hyphens), with an
     * optional port, is accepted as the authority.
     */
    private static final UrlValidator URL_VALIDATOR = new UrlValidator(new String[] { "http", "https" },
            new RegexValidator(
                    "^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*(:\\d{1,5})?$"),
            UrlValidator.ALLOW_LOCAL_URLS);

    /** The length of site_information.value: a longer value cannot be stored. */
    public static final int MAX_VALUE_LENGTH = 200;

    @Override
    public boolean supports(Class<?> clazz) {
        return clazz != null && SiteInformationForm.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        if (target == null || !supports(target.getClass())) {
            errors.reject("error.formname.unrecognized", "The provided form name is unrecognized");
            return;
        }

        SiteInformationForm form = (SiteInformationForm) target;

        // check what encrypted means in this context (is it just masked from view
        // like in the current method
        // or should it be completely unaccessible client side)
        // encrypted doesn't need validation

        ValidationHelper.validateOptionField(form.getValueType(), "valueType", errors,
                new String[] { "boolean", "int", "logoUpload", "text", "freeText", "dictionary", "complex" });

        ValidationHelper.validateOptionField(form.getSiteInfoDomainName(), "siteInfoDomainName", errors,
                new String[] { "externalConnections", "non_conformityConfiguration", "WorkplanConfiguration",
                        "PrintedReportsConfiguration", "sampleEntryConfig", "ResultConfiguration",
                        "MenuStatementConfig", "PaitientConfiguration", "validationConfig", "SiteInformation" });

        ValidationHelper.validateOptionField(form.getTag(), "tag", errors,
                new String[] { "enable", "url", "numericOnly", "programConfiguration", "localization", "", null });

        validateValueConstraints(form, errors);
    }

    private void validateValueConstraints(SiteInformationForm form, Errors errors) {
        String value = form.getValue();
        if (GenericValidator.isBlankOrNull(value)) {
            return;
        }

        if (value.length() > MAX_VALUE_LENGTH) {
            errors.rejectValue("value", "error.SiteInformation.tooLong", new Object[] { MAX_VALUE_LENGTH },
                    "A setting holds at most " + MAX_VALUE_LENGTH + " characters");
        }

        if ("boolean".equals(form.getValueType())) {
            ValidationHelper.validateOptionFieldIgnoreCase(value, "value", errors, new String[] { "true", "false" });
        }

        if ("int".equals(form.getValueType()) && !value.matches("\\d{1,9}")) {
            errors.rejectValue("value", "siteInfo.number.nonnumber", "Field must be a whole number");
        }

        if ("url".equals(form.getTag()) && !URL_VALIDATOR.isValid(value)) {
            errors.rejectValue("value", "error.field.format.invalid", new Object[] { "value" },
                    "Field value is an invalid format");
        }
    }
}