package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * One maintenance event of an instrument (OGC-1015 FR-B1 to FR-B8): a service,
 * a calibration, a repair, or a certificate a vendor issued. Archived, never
 * deleted; once verified by a second person it is locked, and a correction is a
 * new event naming the one it corrects.
 */
@Entity
@Table(name = "analyzer_maintenance_event", schema = "clinlims")
public class AnalyzerMaintenanceEvent extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private static final String NUMBER_TYPE = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType";

    @Id
    @Column(name = "id", precision = 10, scale = 0)
    @GeneratedValue(generator = "analyzer_maintenance_event_seq_gen")
    @GenericGenerator(name = "analyzer_maintenance_event_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "analyzer_maintenance_event_seq"))
    @Type(type = NUMBER_TYPE)
    private String id;

    @Column(name = "analyzer_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String analyzerId;

    @Column(name = "event_type_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String eventTypeId;

    @Column(name = "performed_date", nullable = false)
    private LocalDate performedDate;

    @Column(name = "performed_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String performedByUserId;

    @Column(name = "vendor", length = 255)
    private String vendor;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private MaintenanceOutcome outcome;

    @Column(name = "downtime_hours", precision = 8, scale = 2)
    private BigDecimal downtimeHours;

    @Column(name = "cost", precision = 12, scale = 2)
    private BigDecimal cost;

    @Column(name = "parts_replaced", length = 500)
    private String partsReplaced;

    @Column(name = "notes", length = 2000)
    private String notes;

    @Column(name = "next_due_date")
    private LocalDate nextDueDate;

    @Column(name = "certificate_number", length = 100)
    private String certificateNumber;

    @Column(name = "certificate_issuer", length = 255)
    private String certificateIssuer;

    @Column(name = "certificate_file_name", length = 255)
    private String certificateFileName;

    /**
     * When the certificate was last attached. Each upload changes it, so a
     * certificate replaced by a file of the same name still changes the event's
     * version and is kept in its audit trail.
     */
    @Column(name = "certificate_uploaded_at")
    private OffsetDateTime certificateUploadedAt;

    @Column(name = "corrects_event_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String correctsEventId;

    @Column(name = "logged_by_user_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String loggedByUserId;

    @Column(name = "logged_at", nullable = false)
    private OffsetDateTime loggedAt;

    @Column(name = "verified_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String verifiedByUserId;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "archived", nullable = false)
    private boolean archived;

    @Column(name = "archived_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String archivedByUserId;

    @Column(name = "archived_at")
    private OffsetDateTime archivedAt;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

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

    public LocalDate getPerformedDate() {
        return performedDate;
    }

    public void setPerformedDate(LocalDate performedDate) {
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

    public MaintenanceOutcome getOutcome() {
        return outcome;
    }

    public void setOutcome(MaintenanceOutcome outcome) {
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

    public LocalDate getNextDueDate() {
        return nextDueDate;
    }

    public void setNextDueDate(LocalDate nextDueDate) {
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

    public String getCertificateFileName() {
        return certificateFileName;
    }

    public void setCertificateFileName(String certificateFileName) {
        this.certificateFileName = certificateFileName;
    }

    public OffsetDateTime getCertificateUploadedAt() {
        return certificateUploadedAt;
    }

    public void setCertificateUploadedAt(OffsetDateTime certificateUploadedAt) {
        this.certificateUploadedAt = certificateUploadedAt;
    }

    public String getCorrectsEventId() {
        return correctsEventId;
    }

    public void setCorrectsEventId(String correctsEventId) {
        this.correctsEventId = correctsEventId;
    }

    public String getLoggedByUserId() {
        return loggedByUserId;
    }

    public void setLoggedByUserId(String loggedByUserId) {
        this.loggedByUserId = loggedByUserId;
    }

    public OffsetDateTime getLoggedAt() {
        return loggedAt;
    }

    public void setLoggedAt(OffsetDateTime loggedAt) {
        this.loggedAt = loggedAt;
    }

    public String getVerifiedByUserId() {
        return verifiedByUserId;
    }

    public void setVerifiedByUserId(String verifiedByUserId) {
        this.verifiedByUserId = verifiedByUserId;
    }

    public OffsetDateTime getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(OffsetDateTime verifiedAt) {
        this.verifiedAt = verifiedAt;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }

    public String getArchivedByUserId() {
        return archivedByUserId;
    }

    public void setArchivedByUserId(String archivedByUserId) {
        this.archivedByUserId = archivedByUserId;
    }

    public OffsetDateTime getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(OffsetDateTime archivedAt) {
        this.archivedAt = archivedAt;
    }

    public boolean isVerified() {
        return verifiedByUserId != null;
    }
}
