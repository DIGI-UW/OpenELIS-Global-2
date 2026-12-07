package org.openelisglobal.test.service;

/**
 * A test that can no longer be ordered, because it or its lab unit was switched
 * off (OGC-1415). The message names the test and the reason, for the user.
 */
public class TestNotOrderableException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public TestNotOrderableException(String reason) {
        super(reason);
    }
}
