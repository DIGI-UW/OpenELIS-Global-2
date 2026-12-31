package org.openelisglobal.testmethod.service;

/** A change to a test's analyzer methods that its analyzers do not allow. */
public class TestMethodLinkRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** No analyzer of the method's model covers the test. */
        ANALYZER_NOT_MAPPED,
        /** An analyzer in use covers the test with the method. */
        ANALYZER_MAPPING_REQUIRED
    }

    private final Reason reason;

    public TestMethodLinkRefusedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
