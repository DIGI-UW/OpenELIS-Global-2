package org.openelisglobal.method.service;

import org.openelisglobal.common.exception.LIMSRuntimeException;

/** The MANUAL method cannot be changed or deleted by a user. */
public class MethodReadOnlyException extends LIMSRuntimeException {

    private static final long serialVersionUID = 1L;

    public MethodReadOnlyException(String source) {
        super("A " + source + " method is read-only");
    }
}
