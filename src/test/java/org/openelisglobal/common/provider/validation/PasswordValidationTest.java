package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Same cases as frontend/src/components/common/passwordRules.test.js, so the
 * password forms and the server agree.
 */
public class PasswordValidationTest {

    @Test
    public void eachRuleAcceptsAndRefusesTheSamePasswordsAsTheForms() {
        check("Password1", false, true);
        check("Abcdef1%", false, true);
        check("abcde1!", true, false);
        check("Abcdef1*", true, false);
        check("new_PASS1!", true, true);
        check("abcdefg!", true, false);
        check("abcdefg1", false, false);
        check("Abc-def1!", false, false);
        check("ab1!", false, false);
    }

    private void check(String password, boolean haiti, boolean minn) {
        assertEquals("HAITI " + password, haiti, new HaitiPasswordValidation().passwordValid(password));
        assertEquals("CDI " + password, haiti, new CDIPasswordValidation().passwordValid(password));
        assertEquals("MINN " + password, minn, new MinnPasswordValidation().passwordValid(password));
    }
}
