package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * One change of an instrument's service status with its reasons and what caused
 * it (OGC-1015 FR-D7). Rows are only added; the newest is the last recorded
 * status, and an instrument without rows has always been in service.
 */
@Entity
@Table(name = "analyzer_service_status_change", schema = "clinlims")
public class AnalyzerServiceStatusChange extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private static final String NUMBER_TYPE = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType";

    @Id
    @Column(name = "id", precision = 10, scale = 0)
    @GeneratedValue(generator = "analyzer_service_status_change_seq_gen")
    @GenericGenerator(name = "analyzer_service_status_change_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "analyzer_service_status_change_seq"))
    @Type(type = NUMBER_TYPE)
    private String id;

    @Column(name = "analyzer_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String analyzerId;

    @Column(name = "previous_status", length = 20)
    private String previousStatus;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "reasons", length = 4000)
    private String reasons;

    @Column(name = "cause", nullable = false, length = 500)
    private String cause;

    @Column(name = "changed_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String changedByUserId;

    @Column(name = "changed_at", nullable = false)
    private OffsetDateTime changedAt;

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

    public String getPreviousStatus() {
        return previousStatus;
    }

    public void setPreviousStatus(String previousStatus) {
        this.previousStatus = previousStatus;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReasons() {
        return reasons;
    }

    public void setReasons(String reasons) {
        this.reasons = reasons;
    }

    public String getCause() {
        return cause;
    }

    public void setCause(String cause) {
        this.cause = cause;
    }

    public String getChangedByUserId() {
        return changedByUserId;
    }

    public void setChangedByUserId(String changedByUserId) {
        this.changedByUserId = changedByUserId;
    }

    public OffsetDateTime getChangedAt() {
        return changedAt;
    }

    public void setChangedAt(OffsetDateTime changedAt) {
        this.changedAt = changedAt;
    }
}
