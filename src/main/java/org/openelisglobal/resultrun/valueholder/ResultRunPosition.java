package org.openelisglobal.resultrun.valueholder;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * A planned position of a workplan run (OGC-1200 FR-I2): a sample of the batch
 * in its place, or a blank, a control of a level or a duplicate of a sample
 * placed among them. A planned QC position is not a result: it is filled, and
 * points at what was recorded, when its blank, duplicate or control is recorded
 * on the run. A planned duplicate with no parent waits for the technician to
 * pick its sample.
 */
@Entity
@Access(AccessType.FIELD)
@Table(name = "result_run_position", schema = "clinlims")
public class ResultRunPosition extends BaseObject<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "result_run_position_generator")
    @SequenceGenerator(name = "result_run_position_generator", sequenceName = "result_run_position_seq", allocationSize = 1)
    @Column(name = "id")
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "position", nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private RunPositionKind kind;

    @Column(name = "test_id", nullable = false, precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String testId;

    @Column(name = "analysis_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String analysisId;

    @Column(name = "control_level", length = 10)
    private String controlLevel;

    @Column(name = "parent_analysis_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String parentAnalysisId;

    @Column(name = "qc_item_id")
    private Long qcItemId;

    @Column(name = "qc_result_id", length = 36)
    private String qcResultId;

    /**
     * The aliquot made for a planned duplicate (FR-I3), numbered
     * {@code {labNo}-{n}.{m}} from its parent's sample item.
     */
    @Column(name = "aliquot_sample_item_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String aliquotSampleItemId;

    public String getAliquotSampleItemId() {
        return aliquotSampleItemId;
    }

    public void setAliquotSampleItemId(String aliquotSampleItemId) {
        this.aliquotSampleItemId = aliquotSampleItemId;
    }

    /** Whether the blank, duplicate or control of this position is recorded. */
    public boolean isFilled() {
        return qcItemId != null || qcResultId != null;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public int getPosition() {
        return position;
    }

    public void setPosition(int position) {
        this.position = position;
    }

    public RunPositionKind getKind() {
        return kind;
    }

    public void setKind(RunPositionKind kind) {
        this.kind = kind;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getControlLevel() {
        return controlLevel;
    }

    public void setControlLevel(String controlLevel) {
        this.controlLevel = controlLevel;
    }

    public String getParentAnalysisId() {
        return parentAnalysisId;
    }

    public void setParentAnalysisId(String parentAnalysisId) {
        this.parentAnalysisId = parentAnalysisId;
    }

    public Long getQcItemId() {
        return qcItemId;
    }

    public void setQcItemId(Long qcItemId) {
        this.qcItemId = qcItemId;
    }

    public String getQcResultId() {
        return qcResultId;
    }

    public void setQcResultId(String qcResultId) {
        this.qcResultId = qcResultId;
    }
}
