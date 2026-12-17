package org.openelisglobal.esig.valueholder;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * OGC-1754: one result a validation e-signature released. A signature keeps a
 * single record id, its first result; Release all clear signs once for every
 * clear row, and each row it released is recorded here so the signature can be
 * found from any of them and counted in the Electronic Signature Log.
 */
@Entity
@Access(AccessType.FIELD)
@Table(name = "electronic_signature_result", schema = "clinlims")
public class ElectronicSignatureResult extends BaseObject<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "electronic_signature_result_generator")
    @SequenceGenerator(name = "electronic_signature_result_generator", sequenceName = "electronic_signature_result_seq", allocationSize = 1)
    @Column(name = "id")
    private Long id;

    @Column(name = "electronic_signature_id", nullable = false)
    private Long electronicSignatureId;

    @Column(name = "analysis_id", nullable = false)
    private Integer analysisId;

    public ElectronicSignatureResult() {
    }

    public ElectronicSignatureResult(Long electronicSignatureId, Integer analysisId) {
        this.electronicSignatureId = electronicSignatureId;
        this.analysisId = analysisId;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public Long getElectronicSignatureId() {
        return electronicSignatureId;
    }

    public void setElectronicSignatureId(Long electronicSignatureId) {
        this.electronicSignatureId = electronicSignatureId;
    }

    public Integer getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(Integer analysisId) {
        this.analysisId = analysisId;
    }
}
