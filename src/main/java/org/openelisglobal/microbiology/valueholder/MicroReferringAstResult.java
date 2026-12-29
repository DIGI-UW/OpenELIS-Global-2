package org.openelisglobal.microbiology.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "micro_referring_ast_result", schema = "clinlims")
public class MicroReferringAstResult extends BaseObject<String> {
    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", length = 36)
    private String id = UUID.randomUUID().toString();

    @Column(name = "isolate_id", nullable = false, length = 36)
    private String isolateId;

    @Column(name = "antibiotic_id", nullable = false, length = 36)
    private String antibioticId;

    @Column(name = "method", length = 10)
    private String method;

    @Column(name = "raw_value", precision = 12, scale = 4)
    private BigDecimal rawValue;

    @Column(name = "interpretation", nullable = false, length = 40)
    private String interpretation;

    @Column(name = "standard", length = 100)
    private String standard;

    @Column(name = "entered_by", nullable = false, length = 36)
    private String enteredBy;

    @Column(name = "entered_at", nullable = false)
    private Timestamp enteredAt;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getIsolateId() {
        return isolateId;
    }

    public void setIsolateId(String value) {
        isolateId = value;
    }

    public String getAntibioticId() {
        return antibioticId;
    }

    public void setAntibioticId(String value) {
        antibioticId = value;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String value) {
        method = value;
    }

    public BigDecimal getRawValue() {
        return rawValue;
    }

    public void setRawValue(BigDecimal value) {
        rawValue = value;
    }

    public String getInterpretation() {
        return interpretation;
    }

    public void setInterpretation(String value) {
        interpretation = value;
    }

    public String getStandard() {
        return standard;
    }

    public void setStandard(String value) {
        standard = value;
    }

    public String getEnteredBy() {
        return enteredBy;
    }

    public void setEnteredBy(String value) {
        enteredBy = value;
    }

    public Timestamp getEnteredAt() {
        return enteredAt;
    }

    public void setEnteredAt(Timestamp value) {
        enteredAt = value;
    }
}
