package org.openelisglobal.validation.constraintvalidator;

import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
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

    private static final Set<String> CHARACTER_SETTINGS = Set.of("firstNameCharset", "lastNameCharset",
            "userNameCharset");
    private static String FIRST_NAME_REGEX;
    private static String LAST_NAME_REGEX;
    private static String USER_NAME_REGEX;
    private static String FULL_NAME_REGEX;
    private NameType nameType;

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
        if (GenericValidator.isBlankOrNull(value)) {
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
     *
     * <p>
     * A setting that is missing, empty or cannot be read as a character class
     * (OGC-1786: a range written high to low such as {@code z-a} made every user
     * save fail) gives way to the built-in default for that name type, so the
     * characters named are always the ones checked: {@value #DEFAULT_NAME_CHARSET}
     * for a first, last or full name, and {@value #DEFAULT_USERNAME_CHARSET} for a
     * username. An empty person-name setting is how #5487 lets the wider default
     * apply, so empty is not an error there.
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
        return GenericValidator.isBlankOrNull(value) || value.matches(onlyThese(allowedCharacters(nameType)));
    }

    /** Whether this site setting is a list of the characters allowed in a name. */
    public static boolean isCharacterListSetting(String name) {
        return CHARACTER_SETTINGS.contains(name);
    }

    /**
     * Whether the value can be used as a list of allowed characters: not empty, and
     * readable as the inside of a regular-expression character class.
     */
    public static boolean isReadableCharacterList(String characters) {
        if (GenericValidator.isBlankOrNull(characters)) {
            return false;
        }
        try {
            Pattern.compile(onlyThese(characters));
            return true;
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    private static String onlyThese(String characters) {
        return "(?iu)^[" + characters + "]*$";
    }

    /**
     * The site's value for a charset setting, or the fallback when it is missing,
     * empty, or unreadable as a character class.
     */
    private static String charset(String setting, String fallback) {
        String configured = SpringContext.getBean(SiteInformationService.class).getMatch("name", setting)
                .map(SiteInformation::getValue).orElse(null);
        if (GenericValidator.isBlankOrNull(configured)) {
            return fallback;
        }
        if (isReadableCharacterList(configured)) {
            return configured;
        }
        LogEvent.logWarn(NameValidator.class.getSimpleName(), "allowedCharacters",
                "site setting " + setting + " is not a readable list of characters, using " + fallback);
        return fallback;
    }

    @Override
    public void refreshConfiguration() {
        String firstName = allowedCharacters(NameType.FIRST_NAME);
        String lastName = allowedCharacters(NameType.LAST_NAME);
        FIRST_NAME_REGEX = onlyThese(firstName);
        LAST_NAME_REGEX = onlyThese(lastName);
        FULL_NAME_REGEX = "(?iu)^[" + firstName + "]*([ ]*[" + lastName + "])?$";
        USER_NAME_REGEX = onlyThese(allowedCharacters(NameType.USERNAME));
    }
}
