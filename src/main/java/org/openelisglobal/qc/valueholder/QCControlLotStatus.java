package org.openelisglobal.qc.valueholder;

/**
 * Lifecycle status of a QCControlLot batch.
 */
public enum QCControlLotStatus {
    /** Initial bootstrapping phase before statistics are established. */
    ESTABLISHMENT,

    /** Active for evaluating patient test runs against Westgard rules. */
    ACTIVE,

    /** Retired or past its expiration date. */
    EXPIRED
}