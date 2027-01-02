package org.openelisglobal.compliance.service;

import org.openelisglobal.common.exception.LIMSRuntimeException;

/**
 * A standard that existing orders use cannot be deleted; it has to be archived.
 */
public class ComplianceStandardInUseException extends LIMSRuntimeException {

    private static final long serialVersionUID = 1L;

    public ComplianceStandardInUseException(String message) {
        super(message);
    }
}
