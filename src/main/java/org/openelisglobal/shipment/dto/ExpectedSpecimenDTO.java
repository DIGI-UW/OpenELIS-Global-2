package org.openelisglobal.shipment.dto;

/**
 * A box specimen resolved against its referral electronic order on the
 * receiving lab.
 */
public class ExpectedSpecimenDTO {

    /**
     * PENDING: the order exists here, not yet accepted. ENTERED: accepted and saved
     * as an order (its lab number is given), but its samples are not prepared yet,
     * so there is nothing to put in the box. LINKED: the sample is accepted and in
     * the box. UNRESOLVED: no matching electronic order here.
     */
    public enum Status {
        PENDING, ENTERED, LINKED, UNRESOLVED
    }

    private String specimenUuid;
    private String typeDisplay;
    private String externalOrderNumber;
    private Status status;
    private Integer boxSampleItemId;
    private String labNumber;

    public String getSpecimenUuid() {
        return specimenUuid;
    }

    public void setSpecimenUuid(String specimenUuid) {
        this.specimenUuid = specimenUuid;
    }

    public String getTypeDisplay() {
        return typeDisplay;
    }

    public void setTypeDisplay(String typeDisplay) {
        this.typeDisplay = typeDisplay;
    }

    public String getExternalOrderNumber() {
        return externalOrderNumber;
    }

    public void setExternalOrderNumber(String externalOrderNumber) {
        this.externalOrderNumber = externalOrderNumber;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Integer getBoxSampleItemId() {
        return boxSampleItemId;
    }

    public void setBoxSampleItemId(Integer boxSampleItemId) {
        this.boxSampleItemId = boxSampleItemId;
    }

    /** The lab number of the order entered here for this specimen, if any. */
    public String getLabNumber() {
        return labNumber;
    }

    public void setLabNumber(String labNumber) {
        this.labNumber = labNumber;
    }
}
