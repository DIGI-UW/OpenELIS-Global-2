package org.openelisglobal.orderentry.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * Whether the patient agreed to messages from the lab about one test of an
 * order, by SMS and by email (OGC-1506 FR-F1). One row per order and test shown
 * in the order's patient messages block, ticked or not, so an order whose
 * patient agreed to nothing is recorded too. Every change is kept as an
 * {@link OrderPatientMessageEvent}.
 */
@Entity
@Table(name = "order_patient_message", uniqueConstraints = {
        @UniqueConstraint(name = "order_patient_message_uniq", columnNames = { "sample_id", "test_id" }) })
public class OrderPatientMessage extends BaseObject<Integer> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_patient_message_generator")
    @SequenceGenerator(name = "order_patient_message_generator", sequenceName = "order_patient_message_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "sample_id", nullable = false)
    private Integer sampleId;

    @Column(name = "test_id", nullable = false)
    private Integer testId;

    @Column(name = "sms", nullable = false)
    private boolean sms;

    @Column(name = "email", nullable = false)
    private boolean email;

    /**
     * OGC-1506 FR-F3: the patient also agreed to receive the test's result. Only
     * kept with a ticked box, for a test whose setting allows it.
     */
    @Column(name = "include_result", nullable = false)
    private boolean includeResult;

    @Column(name = "sys_user_id")
    private Integer recordedById;

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getSampleId() {
        return sampleId;
    }

    public void setSampleId(Integer sampleId) {
        this.sampleId = sampleId;
    }

    public Integer getTestId() {
        return testId;
    }

    public void setTestId(Integer testId) {
        this.testId = testId;
    }

    public boolean isSms() {
        return sms;
    }

    public void setSms(boolean sms) {
        this.sms = sms;
    }

    public boolean isEmail() {
        return email;
    }

    public void setEmail(boolean email) {
        this.email = email;
    }

    public boolean isIncludeResult() {
        return includeResult;
    }

    public void setIncludeResult(boolean includeResult) {
        this.includeResult = includeResult;
    }

    public Integer getRecordedById() {
        return recordedById;
    }

    public void setRecordedById(Integer recordedById) {
        this.recordedById = recordedById;
    }
}
