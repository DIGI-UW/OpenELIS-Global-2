package org.openelisglobal.clinicalfinding.valueholder;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.sql.Timestamp;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * OGC-1686: one coded clinical finding recorded on an order, with the code,
 * code system and display text it had when it was picked, so a later change to
 * the clinical findings list does not rewrite the order. {@code dictionaryId}
 * names the list entry it was picked from, and is empty for a finding an
 * incoming order sent that the list does not hold.
 */
@Entity
@Access(AccessType.FIELD)
@Table(name = "sample_clinical_finding", schema = "clinlims")
public class SampleClinicalFinding extends BaseObject<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sample_clinical_finding_generator")
    @SequenceGenerator(name = "sample_clinical_finding_generator", sequenceName = "sample_clinical_finding_seq", allocationSize = 1)
    @Column(name = "id")
    private Long id;

    @Column(name = "sample_id", nullable = false)
    private Integer sampleId;

    @Column(name = "dictionary_id")
    private Integer dictionaryId;

    @Column(name = "code", length = 80)
    private String code;

    @Column(name = "code_system", length = 255)
    private String codeSystem;

    @Column(name = "display_text", nullable = false, length = 255)
    private String displayText;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "created", nullable = false, updatable = false)
    private Timestamp created;

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public Integer getSampleId() {
        return sampleId;
    }

    public void setSampleId(Integer sampleId) {
        this.sampleId = sampleId;
    }

    public Integer getDictionaryId() {
        return dictionaryId;
    }

    public void setDictionaryId(Integer dictionaryId) {
        this.dictionaryId = dictionaryId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getCodeSystem() {
        return codeSystem;
    }

    public void setCodeSystem(String codeSystem) {
        this.codeSystem = codeSystem;
    }

    public String getDisplayText() {
        return displayText;
    }

    public void setDisplayText(String displayText) {
        this.displayText = displayText;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Timestamp getCreated() {
        return created;
    }

    public void setCreated(Timestamp created) {
        this.created = created;
    }
}
