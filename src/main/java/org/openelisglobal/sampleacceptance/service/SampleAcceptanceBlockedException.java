package org.openelisglobal.sampleacceptance.service;

import org.openelisglobal.common.exception.LIMSRuntimeException;

/** A specimen workflow cannot proceed in the current clinical state. */
public class SampleAcceptanceBlockedException extends LIMSRuntimeException {

    private static final long serialVersionUID = 1L;

    public SampleAcceptanceBlockedException(String message) {
        super(message);
    }
}
