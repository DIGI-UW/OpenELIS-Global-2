package org.openelisglobal.analyzer.form;

import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * A maintenance event as the log form sends it (OGC-1015 FR-B3). Dates are ISO
 * {@code yyyy-MM-dd} strings so a bad one is refused with a message key.
 */
public class MaintenanceEventRequest {

    private String analyzerId;

    private String eventTypeId;

    private String performedDate;

    private String performedByUserId;

    @Size(max = 255)
    private String vendor;

    private String outcome;

    private BigDecimal downtimeHours;

    private BigDecimal cost;

    @Size(max = 500)
    private String partsReplaced;

    @Size(max = 2000)
    private String notes;

    private String nextDueDate;

    @Size(max = 100)
    private String certificateNumber;

    @Size(max = 255)
    private String certificateIssuer;

    private String correctsEventId;

    /**
     * The version of the event the editor opened, as the log gives it. A save made
     * from an older version is refused, so a second editor's save never silently
     * overwrites the first. Not used when an event is logged.
     */
    private String version;

    public String getAnalyzerId() {
        return analyzerId;
    }

    public void setAnalyzerId(String analyzerId) {
        this.analyzerId = analyzerId;
    }

    public String getEventTypeId() {
        return eventTypeId;
    }

    public void setEventTypeId(String eventTypeId) {
        this.eventTypeId = eventTypeId;
    }

    public String getPerformedDate() {
        return performedDate;
    }

    public void setPerformedDate(String performedDate) {
        this.performedDate = performedDate;
    }

    public String getPerformedByUserId() {
        return performedByUserId;
    }

    public void setPerformedByUserId(String performedByUserId) {
        this.performedByUserId = performedByUserId;
    }

    public String getVendor() {
        return vendor;
    }

    public void setVendor(String vendor) {
        this.vendor = vendor;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public BigDecimal getDowntimeHours() {
        return downtimeHours;
    }

    public void setDowntimeHours(BigDecimal downtimeHours) {
        this.downtimeHours = downtimeHours;
    }

    public BigDecimal getCost() {
        return cost;
    }

    public void setCost(BigDecimal cost) {
        this.cost = cost;
    }

    public String getPartsReplaced() {
        return partsReplaced;
    }

    public void setPartsReplaced(String partsReplaced) {
        this.partsReplaced = partsReplaced;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public String getNextDueDate() {
        return nextDueDate;
    }

    public void setNextDueDate(String nextDueDate) {
        this.nextDueDate = nextDueDate;
    }

    public String getCertificateNumber() {
        return certificateNumber;
    }

    public void setCertificateNumber(String certificateNumber) {
        this.certificateNumber = certificateNumber;
    }

    public String getCertificateIssuer() {
        return certificateIssuer;
    }

    public void setCertificateIssuer(String certificateIssuer) {
        this.certificateIssuer = certificateIssuer;
    }

    public String getCorrectsEventId() {
        return correctsEventId;
    }

    public void setCorrectsEventId(String correctsEventId) {
        this.correctsEventId = correctsEventId;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }
}
