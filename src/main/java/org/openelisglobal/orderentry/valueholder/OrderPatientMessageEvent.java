package org.openelisglobal.orderentry.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * One tick or untick of a patient box on an order (OGC-1506 FR-F1): which test,
 * which channel, who did it and, as the row's last update, when. Rows are only
 * ever added; the order history shows them.
 */
@Entity
@Table(name = "order_patient_message_event")
public class OrderPatientMessageEvent extends BaseObject<Integer> {

    private static final long serialVersionUID = 1L;

    /**
     * The box ticked or unticked: a patient channel, or RESULT for "Include the
     * result" (OGC-1506 FR-F3).
     */
    public enum Channel {
        SMS, EMAIL, RESULT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_patient_message_event_generator")
    @SequenceGenerator(name = "order_patient_message_event_generator", sequenceName = "order_patient_message_event_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "sample_id", nullable = false)
    private Integer sampleId;

    @Column(name = "test_id", nullable = false)
    private Integer testId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 10)
    private Channel channel;

    @Column(name = "ticked", nullable = false)
    private boolean ticked;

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

    public Channel getChannel() {
        return channel;
    }

    public void setChannel(Channel channel) {
        this.channel = channel;
    }

    public boolean isTicked() {
        return ticked;
    }

    public void setTicked(boolean ticked) {
        this.ticked = ticked;
    }

    public Integer getRecordedById() {
        return recordedById;
    }

    public void setRecordedById(Integer recordedById) {
        this.recordedById = recordedById;
    }
}
