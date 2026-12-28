package org.openelisglobal.validation.constraintvalidator;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.validation.annotations.ValidName;
import org.openelisglobal.validation.constraintvalidator.NameValidator.NameType;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class NameValidatorTest {

    private static final String DEFAULT_NAME_PATTERN = "(?iu)^[" + NameValidator.DEFAULT_NAME_CHARSET + "]*$";

    private AutowireCapableBeanFactory previousFactory;
    private SiteInformationService siteInformationService;
    private NameValidator validator;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        siteInformationService = mock(SiteInformationService.class);
        when(mockFactory.getBean(SiteInformationService.class)).thenReturn(siteInformationService);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);

        when(siteInformationService.getMatch("name", "firstNameCharset")).thenReturn(Optional.empty());
        when(siteInformationService.getMatch("name", "lastNameCharset")).thenReturn(Optional.empty());
        when(siteInformationService.getMatch("name", "userNameCharset")).thenReturn(Optional.empty());

        validator = new NameValidator();
        validator.refreshConfiguration();
    }

    @After
    public void tearDown() {
        // Reset static regexes to defaults before restoring SpringContext.factory
        when(siteInformationService.getMatch("name", "firstNameCharset")).thenReturn(Optional.empty());
        when(siteInformationService.getMatch("name", "lastNameCharset")).thenReturn(Optional.empty());
        when(siteInformationService.getMatch("name", "userNameCharset")).thenReturn(Optional.empty());
        validator.refreshConfiguration();
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    private void configureCharsets(String firstNameCharset, String lastNameCharset, String userNameCharset) {
        when(siteInformationService.getMatch("name", "firstNameCharset")).thenReturn(siteInfo(firstNameCharset));
        when(siteInformationService.getMatch("name", "lastNameCharset")).thenReturn(siteInfo(lastNameCharset));
        when(siteInformationService.getMatch("name", "userNameCharset")).thenReturn(siteInfo(userNameCharset));
        validator.refreshConfiguration();
    }

    private Optional<SiteInformation> siteInfo(String value) {
        if (value == null) {
            return Optional.empty();
        }
        SiteInformation info = new SiteInformation();
        info.setValue(value);
        return Optional.of(info);
    }

    private NameValidator validatorFor(NameType nameType) {
        ValidName annotation = mock(ValidName.class);
        when(annotation.nameType()).thenReturn(nameType);
        NameValidator v = new NameValidator();
        v.initialize(annotation);
        return v;
    }

    @Test
    public void fullName_allowsMultiCharacterLastNameWhenFirstNameCharsetHasNoSpace() {
        configureCharsets("a-z", "a-z", null);
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);

        assertTrue(fullNameValidator.isValid("John Smith", null));
        assertTrue(fullNameValidator.isValid("John", null));
        assertFalse(fullNameValidator.isValid("John Smith123", null));
    }

    @Test
    public void fullName_allowsDistinctLastNameCharactersSuchAsApostropheAndHyphen() {
        configureCharsets("a-z ", "a-z '-", null);
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);

        assertTrue(fullNameValidator.isValid("Jane O'Connor", null));
        assertTrue(fullNameValidator.isValid("Jane Smith-Jones", null));
        assertFalse(fullNameValidator.isValid("Jane Smith@Jones", null));
    }

    @Test
    public void firstAndLastName_validateAgainstConfiguredCharsets() {
        configureCharsets("a-z", "a-z'-", "0-9a-z._-");

        NameValidator firstValidator = validatorFor(NameType.FIRST_NAME);
        assertTrue(firstValidator.isValid("Alice", null));
        assertFalse(firstValidator.isValid("Alice-Mae", null));

        NameValidator lastValidator = validatorFor(NameType.LAST_NAME);
        assertTrue(lastValidator.isValid("O'Connor-Smith", null));
        assertTrue(lastValidator.isValid("UNKNOWN_", null));
        assertFalse(lastValidator.isValid("Smith!", null));

        NameValidator userValidator = validatorFor(NameType.USERNAME);
        assertTrue(userValidator.isValid("j.doe_01", null));
        assertFalse(userValidator.isValid("j doe", null));
    }

    @Test(timeout = 2000)
    public void fullName_refusesALongRunOfSpacesEndingInADisallowedCharacterWithoutBacktracking() {
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);

        assertFalse(fullNameValidator.isValid(" ".repeat(2000) + "<", null));
    }

    @Test
    public void blankAndNullValues_areAccepted() {
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);
        assertTrue(fullNameValidator.isValid(null, null));
        assertTrue(fullNameValidator.isValid("", null));
        assertTrue(fullNameValidator.isValid("   ", null));
    }

    @Test
    public void invalidCharsetSetting_fallsBackToDefaultRegex() {
        configureCharsets("z-a", "z-a", "z-a");
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);

        assertTrue(fullNameValidator.isValid("John Smith", null));
    }

    @Test
    public void unsetCharsets_acceptAccentedAndNonLatinFullNames() {
        NameValidator fullNameValidator = validatorFor(NameType.FULL_NAME);

        assertTrue(fullNameValidator.isValid("Mar\u00EDa Nguy\u1EC5n", null));
        assertFalse(fullNameValidator.isValid("Mar\u00EDa <b>", null));
    }

    private static boolean accepts(String value) {
        return value.matches(DEFAULT_NAME_PATTERN);
    }

    @Test
    public void acceptsAsciiName() {
        assertTrue(accepts("Ashmit Kumar Singh"));
    }

    @Test
    public void acceptsVietnameseName() {
        // Nguyễn
        assertTrue(accepts("Nguy\u1EC5n"));
    }

    @Test
    public void acceptsDevanagariName() {
        // अश्मित
        assertTrue(accepts("\u0905\u0936\u094D\u092E\u093F\u0924"));
    }

    @Test
    public void acceptsEmptyName() {
        assertTrue(accepts(""));
    }

    @Test
    public void rejectsLineBreak() {
        assertFalse(accepts("Nguy\n\u1EC5n"));
    }

    @Test
    public void rejectsTab() {
        assertFalse(accepts("Nguy\t\u1EC5n"));
    }

    @Test
    public void rejectsBidirectionalOverride() {
        assertFalse(accepts("Nguy\u202E\u1EC5n"));
    }

    @Test
    public void rejectsMarkup() {
        assertFalse(accepts("<b>Jane"));
    }

    @Test
    public void acceptsApostropheHyphenAndPeriod() {
        assertTrue(accepts("O'Brien-Smith Jr."));
    }

    @Test
    public void asciiOnlyDefaultWouldHaveRejectedVietnameseName() {
        assertFalse("Nguy\u1EC5n".matches("(?iu)^[0-9a-z .'_@-]*$"));
    }
}
