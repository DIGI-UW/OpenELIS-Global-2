package org.openelisglobal.shipment.form;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.form.BaseForm;

/**
 * Form object for ShippingBox REST API requests and responses
 */
public class ShippingBoxForm extends BaseForm {

    private Integer id;

    @NotBlank(message = "Box ID is required")
    @Size(max = 255)
    private String boxId;

    @NotNull(message = "Destination facility is required")
    private Integer destinationFacilityId;

    @Size(max = 255)
    private String destinationFacilityName;

    @NotBlank(message = "Box state is required")
    @Size(max = 255)
    private String state;

    @Size(max = 255)
    private String temperatureRequirement;

    private Integer capacity;

    private Integer actualSampleCount;

    @Size(max = 2000)
    private String notes;

    /** JSON [{label, type}] manifest of an imported box; null otherwise. */
    private String importedContents;

    private Timestamp createdDate;

    private Integer createdBy;

    @Size(max = 255)
    private String createdByName;

    private Timestamp sentDate;

    private Timestamp receivedDate;

    @Size(max = 255)
    private String receivedByName;

    private Timestamp reconciledDate;

    private Boolean archived = false;

    private Timestamp archivedDate;

    private Integer sampleCount;

    private Boolean inbound;

    @Size(max = 255)
    private String originFacilityName;

    @Size(max = 2000)
    private String contents;

    /**
     * Set when this box carries EQA panel material for a provider cycle. Without it
     * nothing outside the EQA workbench can tell an EQA box from a referral box.
     */
    private Long eqaCycleId;

    private List<BoxSampleInfo> samples;

    // Nested class for sample information
    public static class BoxSampleInfo {
        private Integer id;
        private Integer sampleId;
        @Size(max = 255)
        private String accessionNumber;
        @Size(max = 255)
        private String receptionStatus;
        @Size(max = 2000)
        private String receptionNotes;
        private Timestamp addedDate;

        public Integer getId() {
            return id;
        }

        public void setId(Integer id) {
            this.id = id;
        }

        public Integer getSampleId() {
            return sampleId;
        }

        public void setSampleId(Integer sampleId) {
            this.sampleId = sampleId;
        }

        public String getAccessionNumber() {
            return accessionNumber;
        }

        public void setAccessionNumber(String accessionNumber) {
            this.accessionNumber = accessionNumber;
        }

        public String getReceptionStatus() {
            return receptionStatus;
        }

        public void setReceptionStatus(String receptionStatus) {
            this.receptionStatus = receptionStatus;
        }

        public String getReceptionNotes() {
            return receptionNotes;
        }

        public void setReceptionNotes(String receptionNotes) {
            this.receptionNotes = receptionNotes;
        }

        public Timestamp getAddedDate() {
            return addedDate;
        }

        public void setAddedDate(Timestamp addedDate) {
            this.addedDate = addedDate;
        }
    }

    // Getters and Setters

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getBoxId() {
        return boxId;
    }

    public void setBoxId(String boxId) {
        this.boxId = boxId;
    }

    public Integer getDestinationFacilityId() {
        return destinationFacilityId;
    }

    public void setDestinationFacilityId(Integer destinationFacilityId) {
        this.destinationFacilityId = destinationFacilityId;
    }

    public String getDestinationFacilityName() {
        return destinationFacilityName;
    }

    public void setDestinationFacilityName(String destinationFacilityName) {
        this.destinationFacilityName = destinationFacilityName;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getTemperatureRequirement() {
        return temperatureRequirement;
    }

    public void setTemperatureRequirement(String temperatureRequirement) {
        this.temperatureRequirement = temperatureRequirement;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Integer getActualSampleCount() {
        return actualSampleCount;
    }

    public void setActualSampleCount(Integer actualSampleCount) {
        this.actualSampleCount = actualSampleCount;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public String getImportedContents() {
        return importedContents;
    }

    public void setImportedContents(String importedContents) {
        this.importedContents = importedContents;
    }

    public Timestamp getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(Timestamp createdDate) {
        this.createdDate = createdDate;
    }

    public Integer getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Integer createdBy) {
        this.createdBy = createdBy;
    }

    public String getCreatedByName() {
        return createdByName;
    }

    public void setCreatedByName(String createdByName) {
        this.createdByName = createdByName;
    }

    public Timestamp getSentDate() {
        return sentDate;
    }

    public void setSentDate(Timestamp sentDate) {
        this.sentDate = sentDate;
    }

    public Timestamp getReceivedDate() {
        return receivedDate;
    }

    public void setReceivedDate(Timestamp receivedDate) {
        this.receivedDate = receivedDate;
    }

    public String getReceivedByName() {
        return receivedByName;
    }

    public void setReceivedByName(String receivedByName) {
        this.receivedByName = receivedByName;
    }

    public Timestamp getReconciledDate() {
        return reconciledDate;
    }

    public void setReconciledDate(Timestamp reconciledDate) {
        this.reconciledDate = reconciledDate;
    }

    public Boolean getArchived() {
        return archived;
    }

    public void setArchived(Boolean archived) {
        this.archived = archived;
    }

    public Timestamp getArchivedDate() {
        return archivedDate;
    }

    public void setArchivedDate(Timestamp archivedDate) {
        this.archivedDate = archivedDate;
    }

    public Integer getSampleCount() {
        return sampleCount;
    }

    public void setSampleCount(Integer sampleCount) {
        this.sampleCount = sampleCount;
    }

    public Boolean getInbound() {
        return inbound;
    }

    public void setInbound(Boolean inbound) {
        this.inbound = inbound;
    }

    public String getOriginFacilityName() {
        return originFacilityName;
    }

    public void setOriginFacilityName(String originFacilityName) {
        this.originFacilityName = originFacilityName;
    }

    public String getContents() {
        return contents;
    }

    public void setContents(String contents) {
        this.contents = contents;
    }

    public Long getEqaCycleId() {
        return eqaCycleId;
    }

    public void setEqaCycleId(Long eqaCycleId) {
        this.eqaCycleId = eqaCycleId;
    }

    public List<BoxSampleInfo> getSamples() {
        return samples;
    }

    public void setSamples(List<BoxSampleInfo> samples) {
        this.samples = samples;
    }
}
