package org.openelisglobal.analyzer.form;

/**
 * A required check as the status panel sends it (OGC-1015 FR-C1). dueBy is
 * CERTIFICATE or INTERVAL; an interval check names a positive number of DAYS or
 * MONTHS. The first due date is an ISO {@code yyyy-MM-dd} string or empty.
 */
public class RequiredCheckRequest {

    private String eventTypeId;

    private String dueBy;

    private Integer intervalValue;

    private String intervalUnit;

    private Boolean outOfServiceWhenOverdue;

    private Boolean verificationRequired;

    private String firstDueDate;

    public String getEventTypeId() {
        return eventTypeId;
    }

    public void setEventTypeId(String eventTypeId) {
        this.eventTypeId = eventTypeId;
    }

    public String getDueBy() {
        return dueBy;
    }

    public void setDueBy(String dueBy) {
        this.dueBy = dueBy;
    }

    public Integer getIntervalValue() {
        return intervalValue;
    }

    public void setIntervalValue(Integer intervalValue) {
        this.intervalValue = intervalValue;
    }

    public String getIntervalUnit() {
        return intervalUnit;
    }

    public void setIntervalUnit(String intervalUnit) {
        this.intervalUnit = intervalUnit;
    }

    public Boolean getOutOfServiceWhenOverdue() {
        return outOfServiceWhenOverdue;
    }

    public void setOutOfServiceWhenOverdue(Boolean outOfServiceWhenOverdue) {
        this.outOfServiceWhenOverdue = outOfServiceWhenOverdue;
    }

    public Boolean getVerificationRequired() {
        return verificationRequired;
    }

    public void setVerificationRequired(Boolean verificationRequired) {
        this.verificationRequired = verificationRequired;
    }

    public String getFirstDueDate() {
        return firstDueDate;
    }

    public void setFirstDueDate(String firstDueDate) {
        this.firstDueDate = firstDueDate;
    }
}
