package org.openelisglobal.orderentry.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * Marks an order made with the patient messages block (OGC-1506 FR-F1), even
 * when no test was on it yet, so a test added later follows the patient's boxes
 * rather than the test's earlier message settings. The id is the order's sample
 * id.
 */
@Entity
@Table(name = "order_patient_message_asked")
public class OrderPatientMessageAsked extends BaseObject<Integer> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "sample_id")
    private Integer id;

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

    public Integer getRecordedById() {
        return recordedById;
    }

    public void setRecordedById(Integer recordedById) {
        this.recordedById = recordedById;
    }
}
