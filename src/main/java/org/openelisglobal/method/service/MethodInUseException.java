package org.openelisglobal.method.service;

import org.openelisglobal.common.exception.LIMSRuntimeException;

/** A method that a test, a result or a culture refers to cannot be deleted. */
public class MethodInUseException extends LIMSRuntimeException {

    private static final long serialVersionUID = 1L;

    private final int usageCount;

    public MethodInUseException(int usageCount) {
        super("The method is used " + usageCount + " time(s)");
        this.usageCount = usageCount;
    }

    public int getUsageCount() {
        return usageCount;
    }
}
