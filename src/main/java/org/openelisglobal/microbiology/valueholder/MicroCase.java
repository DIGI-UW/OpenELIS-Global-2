package org.openelisglobal.microbiology.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.sql.Timestamp;
import java.util.UUID;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "micro_case", schema = "clinlims")
public class MicroCase extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", length = 36)
    private String id = UUID.randomUUID().toString();

    @Column(name = "sample_item_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String sampleItemId;

    @Column(name = "stage", nullable = false, length = 40)
    private String stage = MicroCaseStage.RECEIVED.name();

    @Formula("coalesce((select case when o.order_priority = 'STAT' then 'STAT' end from clinlims.sample o"
            + " where o.id = coalesce(sample_id, (select si.samp_id from clinlims.sample_item si"
            + " where si.id = sample_item_id))), 'ROUTINE')")
    private String priority = "ROUTINE";

    @Column(name = "culture_method_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String cultureMethodId;

    @Column(name = "created_at", nullable = false)
    private Timestamp createdAt = new Timestamp(System.currentTimeMillis());

    @Column(name = "created_by", length = 20)
    private String createdBy;

    @Column(name = "closed_at")
    private Timestamp closedAt;

    @Column(name = "closed_by", length = 20)
    private String closedBy;

    @Column(name = "final_release_state", nullable = false, length = 40)
    private String finalReleaseState = MicroCaseFinalReleaseState.NOT_READY.name();

    @Column(name = "sample_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String sampleId;

    @Column(name = "sample_type_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String sampleTypeId;

    @Column(name = "lab_unit_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String labUnitId;

    @Column(name = "program_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String programId;

    @Column(name = "site_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String siteId;

    @Column(name = "culture_purpose", nullable = false, length = 32)
    private String culturePurpose;

    public String getCulturePurpose() {
        return culturePurpose == null ? MicroCulturePurpose.defaultFor(siteId != null) : culturePurpose;
    }

    public void setCulturePurpose(String culturePurpose) {
        this.culturePurpose = culturePurpose;
    }

    @jakarta.persistence.PrePersist
    public void initializePurpose() {
        if (culturePurpose == null)
            culturePurpose = MicroCulturePurpose.defaultFor(siteId != null);
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20)
    private MicroCaseStatus status = MicroCaseStatus.ACTIVE;

    public MicroCaseStatus getStatus() {
        return status;
    }

    public void setStatus(MicroCaseStatus status) {
        this.status = status;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getSampleItemId() {
        return sampleItemId;
    }

    public void setSampleItemId(String sampleItemId) {
        this.sampleItemId = sampleItemId;
    }

    public String getStage() {
        return stage;
    }

    public void setStage(String stage) {
        this.stage = stage;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getCultureMethodId() {
        return cultureMethodId;
    }

    public void setCultureMethodId(String cultureMethodId) {
        this.cultureMethodId = cultureMethodId;
    }

    public Timestamp getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Timestamp createdAt) {
        this.createdAt = createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public Timestamp getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(Timestamp closedAt) {
        this.closedAt = closedAt;
    }

    public String getClosedBy() {
        return closedBy;
    }

    public void setClosedBy(String closedBy) {
        this.closedBy = closedBy;
    }

    public String getFinalReleaseState() {
        return finalReleaseState;
    }

    public void setFinalReleaseState(String finalReleaseState) {
        this.finalReleaseState = finalReleaseState;
    }

    public String getSampleId() {
        return sampleId;
    }

    public void setSampleId(String sampleId) {
        this.sampleId = sampleId;
    }

    public String getSampleTypeId() {
        return sampleTypeId;
    }

    public void setSampleTypeId(String sampleTypeId) {
        this.sampleTypeId = sampleTypeId;
    }

    public String getLabUnitId() {
        return labUnitId;
    }

    public void setLabUnitId(String labUnitId) {
        this.labUnitId = labUnitId;
    }

    public String getSiteId() {
        return siteId;
    }

    public void setSiteId(String siteId) {
        this.siteId = siteId;
    }

    public String getProgramId() {
        return programId;
    }

    public void setProgramId(String programId) {
        this.programId = programId;
    }
}
