package org.openelisglobal.orderentry.form;

import jakarta.validation.constraints.Pattern;
import org.openelisglobal.common.validator.ValidationHelper;

/**
 * One row of an order's patient messages block (OGC-1506 FR-F1): a test of the
 * order, whether the patient agreed to an SMS, an email or both about it, and
 * whether those messages may carry its result (FR-F3). The test name is filled
 * in when the order is read; a save ignores it.
 */
public class PatientMessageChoice {

    @Pattern(regexp = ValidationHelper.ID_REGEX)
    private String testId;

    private String testName;

    private boolean sms;

    private boolean email;

    private boolean includeResult;

    public PatientMessageChoice() {
    }

    public PatientMessageChoice(String testId, String testName, boolean sms, boolean email) {
        this(testId, testName, sms, email, false);
    }

    public PatientMessageChoice(String testId, String testName, boolean sms, boolean email, boolean includeResult) {
        this.testId = testId;
        this.testName = testName;
        this.sms = sms;
        this.email = email;
        this.includeResult = includeResult;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    public boolean isSms() {
        return sms;
    }

    public void setSms(boolean sms) {
        this.sms = sms;
    }

    public boolean isEmail() {
        return email;
    }

    public void setEmail(boolean email) {
        this.email = email;
    }

    /**
     * OGC-1506 FR-F3: the patient also agreed to receive the test's result by the
     * ticked channels. A save keeps it only with a ticked box, for a test whose
     * Patient messages setting is not "Ready notice only".
     */
    public boolean isIncludeResult() {
        return includeResult;
    }

    public void setIncludeResult(boolean includeResult) {
        this.includeResult = includeResult;
    }
}
