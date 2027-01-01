package org.openelisglobal.alert.valueholder;

public enum AlertType {
    /**
     * Freezer temperature threshold violations (critical high/low temperatures)
     */
    FREEZER_TEMPERATURE,

    /**
     * Relative humidity outside the profile's humidity band. A separate type from
     * FREEZER_TEMPERATURE because alerts deduplicate on type, so sharing one would
     * collapse a humidity breach and a temperature breach on the same unit into a
     * single row.
     */
    FREEZER_HUMIDITY,

    /** Fires on failed polls, not threshold evaluation; do not re-route it. */
    FREEZER_OFFLINE,

    /**
     * Equipment malfunction or failure alerts
     */
    EQUIPMENT_FAILURE,

    /**
     * Low inventory level alerts
     */
    INVENTORY_LOW,

    /**
     * Sample tracking and status alerts
     */
    SAMPLE_TRACKING,

    /**
     * Other or custom alert types
     */
    OTHER,

    /**
     * EQA sample approaching or past deadline
     */
    EQA_DEADLINE,

    /**
     * Any sample nearing expiration date
     */
    SAMPLE_EXPIRATION,

    /**
     * STAT order approaching target time
     */
    STAT_UPCOMING,

    /**
     * STAT order exceeded target time
     */
    STAT_OVERDUE,

    /**
     * Critical alert unacknowledged for more than 4 hours
     */
    CRITICAL_UNACKNOWLEDGED,

    /**
     * Order required-by deadline approaching or past
     */
    REQUIRED_BY_DEADLINE,

    /**
     * Reference lab returned a Critical/Abnormal result awaiting acceptance
     * (OGC-803)
     */
    REFERRAL_CRITICAL_RESULT,

    /**
     * Reference lab referral was rejected — lab-side acknowledgment (OGC-804)
     */
    REFERRAL_REJECTED,

    /**
     * A saved result outside its authored critical bounds (OGC-1022 R3); entity is
     * the ANALYSIS carrying the value
     */
    CRITICAL_RESULT,

    /**
     * Automatic EQA result submission exhausted its retries; entity is the EQA
     * CYCLE that could not be submitted
     */
    EQA_SUBMISSION_FAILED,

    /**
     * Microbiology critical communication requiring acknowledgment. The clinical
     * communication remains authoritative; this type projects it into the shared
     * alert workflow.
     */
    MICROBIOLOGY_CRITICAL,

    /**
     * An instrument's maintenance or calibration falls due: a warning 7 days before
     * the next due date, critical on it, resolved when a later event moves or ends
     * the due date (OGC-1015 FR-C4). One alert per instrument and event type: the
     * entity type is AnalyzerMaintenanceDue and alert_entity_ref is
     * {@code <analyzerId>/<eventTypeId>}.
     */
    EQUIPMENT_MAINTENANCE_DUE,

    /**
     * An instrument is out of service (OGC-1015 FR-C4, FR-D2): raised when it
     * enters Out of service, its message updated while the reasons change, resolved
     * when it leaves. One alert per instrument: the entity type is
     * AnalyzerServiceStatus and alert_entity_ref is the analyzer id.
     */
    INSTRUMENT_OUT_OF_SERVICE
}
