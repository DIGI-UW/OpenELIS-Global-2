package org.openelisglobal.validation.constraintvalidator;

import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.openelisglobal.common.util.ConfigurationListener;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.validation.annotations.ValidName;
import org.springframework.stereotype.Component;

@Component
public class NameValidator implements ConstraintValidator<ValidName, String>, ConfigurationListener {
    public enum NameType {
        USERNAME, FIRST_NAME, LAST_NAME, FULL_NAME
    }

    /**
     * What a name may hold when the site sets no charset: every Unicode letter,
     * combining mark, number, punctuation, space separator and every symbol except
     * the math symbols. That covers Latin, Devanagari, Thai, Han, Arabic and Hebrew
     * names without a new setting per script. Math symbols ({@code < > = + | ~})
     * stay out so a name cannot carry markup such as {@code <b>}, and so do
     * control, format, surrogate, private-use and unassigned characters, which
     * keeps line breaks, tabs and the bidirectional overrides used to disguise text
     * out of a name. The value is a character class, because that is what a site's
     * setting holds, and both the Java regex here and the browser's RegExp under
     * the u flag read these properties.
     */
    public static final String DEFAULT_NAME_CHARSET = "\\p{L}\\p{M}\\p{N}\\p{P}\\p{Sc}\\p{Sk}\\p{So}\\p{Zs}";

    /**
     * A username is an account name, not a person's name, so it stays as it was.
     */
    private static final String DEFAULT_USERNAME_CHARSET = "0-9a-z .'_@-";

    private static String FIRST_NAME_REGEX;
    private static String LAST_NAME_REGEX;
    private static String USER_NAME_REGEX;
    private static String FULL_NAME_REGEX;
    private NameType nameType;

    private String escapeRegexChars(String regex) {
        // TODO Auto-generated method stub
        return regex;
    }

    @PostConstruct
    public void initSpring() {
        refreshConfiguration();
    }

    @Override
    public void initialize(ValidName constraint) {
        nameType = constraint.nameType();
    }

    private String getRegex(NameType nameType) {
        switch (nameType) {
        case FIRST_NAME:
            return FIRST_NAME_REGEX;
        case LAST_NAME:
            return LAST_NAME_REGEX;
        case FULL_NAME:
            return FULL_NAME_REGEX;
        case USERNAME:
            return USER_NAME_REGEX;
        default:
            return null;
        }
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (org.apache.commons.validator.GenericValidator.isBlankOrNull(value)) {
            return true;
        }
        switch (nameType) {
        case LAST_NAME:
            return "UNKNOWN_".equals(value) || value.matches(getRegex(nameType));
        case FIRST_NAME:
        case FULL_NAME:
        case USERNAME:
            return value.matches(getRegex(nameType));
        }
        return false;
    }

    /**
     * The characters the site allows in a name of this type, as configured (a
     * regular-expression character class such as {@code a-z ._@-}), for messages
     * that tell the user what to type.
     */
    public static String allowedCharacters(NameType nameType) {
        switch (nameType) {
        case FIRST_NAME:
            return charset("firstNameCharset", DEFAULT_NAME_CHARSET);
        case LAST_NAME:
            return charset("lastNameCharset", DEFAULT_NAME_CHARSET);
        case USERNAME:
            return charset("userNameCharset", DEFAULT_USERNAME_CHARSET);
        default:
            return DEFAULT_NAME_CHARSET;
        }
    }

    /** Whether the value uses only the characters the site allows for that name. */
    public static boolean usesAllowedCharacters(NameType nameType, String value) {
        return org.apache.commons.validator.GenericValidator.isBlankOrNull(value)
                || value.matches("(?iu)^[" + allowedCharacters(nameType) + "]*$");
    }

    /** The site's value for a charset setting, or the default when it is unset. */
    private static String charset(String setting, String fallback) {
        return SpringContext.getBean(SiteInformationService.class).getMatch("name", setting)
                .map(SiteInformation::getValue)
                .filter(value -> !org.apache.commons.validator.GenericValidator.isBlankOrNull(value)).orElse(fallback);
    }

    @Override
    public void refreshConfiguration() {
        FIRST_NAME_REGEX = "(?iu)^[" + escapeRegexChars(charset("firstNameCharset", DEFAULT_NAME_CHARSET)) + "]*$";
        LAST_NAME_REGEX = "(?iu)^[" + escapeRegexChars(charset("lastNameCharset", DEFAULT_NAME_CHARSET)) + "]*$";
        FULL_NAME_REGEX = "(?iu)^[" + escapeRegexChars(charset("firstNameCharset", DEFAULT_NAME_CHARSET)) + "]*([ ]*["
                + escapeRegexChars(charset("lastNameCharset", DEFAULT_NAME_CHARSET)) + "])?$";
        USER_NAME_REGEX = "(?iu)^[" + escapeRegexChars(charset("userNameCharset", DEFAULT_USERNAME_CHARSET)) + "]*$";
    }
}
