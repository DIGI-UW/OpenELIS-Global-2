package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * A check an instrument must have (OGC-1015 FR-C1, FR-C2): an event type, due
 * by certificate validity or by an interval after the last satisfying event,
 * whether being overdue takes the instrument out of service, and whether a
 * second person must verify the event before it counts. Deactivated, never
 * deleted; one active check per instrument and event type.
 */
@Entity
@Table(name = "analyzer_required_check", schema = "clinlims")
public class AnalyzerRequiredCheck extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private static final String NUMBER_TYPE = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType";

    /** How a check's next due date is found. */
    public enum DueBy {
        /** The Valid until date of the last satisfying event. */
        CERTIFICATE,
        /** The last satisfying event's date plus the interval. */
        INTERVAL
    }

    public enum IntervalUnit {
        DAYS, MONTHS
    }

    @Id
    @Column(name = "id", precision = 10, scale = 0)
    @GeneratedValue(generator = "analyzer_required_check_seq_gen")
    @GenericGenerator(name = "analyzer_required_check_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "analyzer_required_check_seq"))
    @Type(type = NUMBER_TYPE)
    private String id;

    @Column(name = "analyzer_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String analyzerId;

    @Column(name = "event_type_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String eventTypeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "due_by", nullable = false, length = 20)
    private DueBy dueBy;

    @Column(name = "interval_value")
    private Integer intervalValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "interval_unit", length = 10)
    private IntervalUnit intervalUnit;

    @Column(name = "out_of_service_when_overdue", nullable = false)
    private boolean outOfServiceWhenOverdue;

    @Column(name = "verification_required", nullable = false)
    private boolean verificationRequired;

    @Column(name = "first_due_date")
    private LocalDate firstDueDate;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "added_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String addedByUserId;

    @Column(name = "added_at", nullable = false)
    private OffsetDateTime addedAt;

    @Column(name = "deactivated_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String deactivatedByUserId;

    @Column(name = "deactivated_at")
    private OffsetDateTime deactivatedAt;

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

    public DueBy getDueBy() {
        return dueBy;
    }

    public void setDueBy(DueBy dueBy) {
        this.dueBy = dueBy;
    }

    public Integer getIntervalValue() {
        return intervalValue;
    }

    public void setIntervalValue(Integer intervalValue) {
        this.intervalValue = intervalValue;
    }

    public IntervalUnit getIntervalUnit() {
        return intervalUnit;
    }

    public void setIntervalUnit(IntervalUnit intervalUnit) {
        this.intervalUnit = intervalUnit;
    }

    public boolean isOutOfServiceWhenOverdue() {
        return outOfServiceWhenOverdue;
    }

    public void setOutOfServiceWhenOverdue(boolean outOfServiceWhenOverdue) {
        this.outOfServiceWhenOverdue = outOfServiceWhenOverdue;
    }

    public boolean isVerificationRequired() {
        return verificationRequired;
    }

    public void setVerificationRequired(boolean verificationRequired) {
        this.verificationRequired = verificationRequired;
    }

    public LocalDate getFirstDueDate() {
        return firstDueDate;
    }

    public void setFirstDueDate(LocalDate firstDueDate) {
        this.firstDueDate = firstDueDate;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getAddedByUserId() {
        return addedByUserId;
    }

    public void setAddedByUserId(String addedByUserId) {
        this.addedByUserId = addedByUserId;
    }

    public OffsetDateTime getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(OffsetDateTime addedAt) {
        this.addedAt = addedAt;
    }

    public String getDeactivatedByUserId() {
        return deactivatedByUserId;
    }

    public void setDeactivatedByUserId(String deactivatedByUserId) {
        this.deactivatedByUserId = deactivatedByUserId;
    }

    public OffsetDateTime getDeactivatedAt() {
        return deactivatedAt;
    }

    public void setDeactivatedAt(OffsetDateTime deactivatedAt) {
        this.deactivatedAt = deactivatedAt;
    }
}
