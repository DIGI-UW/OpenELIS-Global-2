package org.openelisglobal.microbiology.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "micro_ast_run_antibiotic", schema = "clinlims")
public class MicroAstRunAntibiotic extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", length = 36)
    private String id = UUID.randomUUID().toString();

    @Column(name = "ast_run_id", nullable = false, length = 36)
    private String astRunId;

    @Column(name = "antibiotic_id", nullable = false, length = 36)
    private String antibioticId;

    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;

    @Column(name = "report_behavior", nullable = false, length = 30)
    private String reportBehavior = "ALWAYS";

    @Column(name = "report_rule_id", length = 36)
    private String reportRuleId;

    @Column(name = "reported", nullable = false)
    private boolean reported = true;

    @Column(name = "report_manual", nullable = false)
    private boolean reportManual = false;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getAstRunId() {
        return astRunId;
    }

    public void setAstRunId(String astRunId) {
        this.astRunId = astRunId;
    }

    public String getAntibioticId() {
        return antibioticId;
    }

    public void setAntibioticId(String antibioticId) {
        this.antibioticId = antibioticId;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }

    public void setDisplayOrder(Integer displayOrder) {
        this.displayOrder = displayOrder;
    }

    public String getReportBehavior() {
        return reportBehavior;
    }

    public void setReportBehavior(String reportBehavior) {
        this.reportBehavior = reportBehavior;
    }

    public String getReportRuleId() {
        return reportRuleId;
    }

    public void setReportRuleId(String reportRuleId) {
        this.reportRuleId = reportRuleId;
    }

    public boolean isReported() {
        return reported;
    }

    public void setReported(boolean reported) {
        this.reported = reported;
    }

    public boolean isReportManual() {
        return reportManual;
    }

    public void setReportManual(boolean reportManual) {
        this.reportManual = reportManual;
    }

    @Column(name = "disk_content", length = 40)
    private String diskContent;

    public String getDiskContent() {
        return diskContent;
    }

    public void setDiskContent(String diskContent) {
        this.diskContent = diskContent;
    }

    @Column(name = "not_tested_reason", length = 40)
    private String notTestedReason;

    @Column(name = "not_tested_note")
    private String notTestedNote;

    @Column(name = "not_tested_by", length = 20)
    private String notTestedBy;

    @Column(name = "not_tested_at")
    private java.sql.Timestamp notTestedAt;

    public String getNotTestedReason() {
        return notTestedReason;
    }

    public void setNotTestedReason(String notTestedReason) {
        this.notTestedReason = notTestedReason;
    }

    public String getNotTestedNote() {
        return notTestedNote;
    }

    public void setNotTestedNote(String notTestedNote) {
        this.notTestedNote = notTestedNote;
    }

    public String getNotTestedBy() {
        return notTestedBy;
    }

    public void setNotTestedBy(String notTestedBy) {
        this.notTestedBy = notTestedBy;
    }

    public java.sql.Timestamp getNotTestedAt() {
        return notTestedAt;
    }

    public void setNotTestedAt(java.sql.Timestamp notTestedAt) {
        this.notTestedAt = notTestedAt;
    }
}
