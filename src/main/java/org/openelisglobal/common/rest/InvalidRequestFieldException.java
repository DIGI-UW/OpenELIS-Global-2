package org.openelisglobal.common.rest;

/**
 * Thrown by {@link BaseRestController} field helpers when client-supplied
 * request input cannot be parsed as the expected type.
 */
public class InvalidRequestFieldException extends IllegalArgumentException {

    public InvalidRequestFieldException(String message) {
        super(message);
    }

    public InvalidRequestFieldException(String message, Throwable cause) {
        super(message, cause);
    }
}
