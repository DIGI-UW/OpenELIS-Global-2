package org.openelisglobal.analyzer.service;

/**
 * Whether an instrument is fit for use (OGC-1015 FR-D1), apart from its
 * connection state. Out of service takes precedence over Restricted.
 */
public enum InstrumentServiceStatus {
    IN_SERVICE, RESTRICTED, OUT_OF_SERVICE
}
